"""50MP / 200MP 超分算法优化专项单元测试：
- 手持平移+微旋仿射配准 PSNR 增益
- 模糊帧锐度门控自动剔除
- 亮度通道自适应细节精修（零色度偏移、平坦区零增噪、边缘锐度提升）
- 50MP (2×) 与 200MP (4×) 并行 ESPCN + 单次落盘端到端接口验证
"""
from __future__ import annotations

import io

import cv2
import numpy as np
from PIL import Image

from app.services import learned_sr, multiframe


def _make_textured_bgr(w: int = 320, h: int = 240) -> np.ndarray:
    rng = np.random.default_rng(2026)
    small = rng.integers(30, 225, (24, 32, 3), dtype=np.uint8)
    bgr = cv2.resize(small, (w, h), interpolation=cv2.INTER_CUBIC)
    for _ in range(18):
        x0 = int(rng.integers(16, w - 64))
        y0 = int(rng.integers(16, h - 64))
        col = tuple(int(c) for c in rng.integers(20, 240, 3))
        cv2.rectangle(bgr, (x0, y0), (x0 + 40, y0 + 32), col, -1)
        cv2.line(bgr, (x0, y0), (x0 + 48, y0 + 36), (245, 245, 245), 2, cv2.LINE_AA)
    return bgr


def test_affine_fusion_compensates_rotation_and_boosts_psnr():
    """手持平移 + 微旋场景下，两级 ECC 仿射融合应显著提升 PSNR（>+4 dB）。"""
    clean = _make_textured_bgr(320, 240)
    h, w = clean.shape[:2]
    rng = np.random.default_rng(7)

    frames: list[Image.Image] = []
    for dx, dy, ang in [(0.0, 0.0, 0.0), (2.2, -1.6, 0.65), (-1.8, 2.4, -0.75), (1.4, 1.1, 0.40)]:
        M = cv2.getRotationMatrix2D((w / 2, h / 2), ang, 1.0)
        M[0, 2] += dx
        M[1, 2] += dy
        warped = cv2.warpAffine(clean, M, (w, h), flags=cv2.INTER_LANCZOS4, borderMode=cv2.BORDER_REFLECT101)
        noisy = np.clip(warped.astype(np.float32) + rng.normal(0, 7.0, warped.shape), 0, 255).astype(np.uint8)
        frames.append(Image.fromarray(cv2.cvtColor(noisy, cv2.COLOR_BGR2RGB)))

    res = multiframe.fuse_to_bgr(frames, w, h, robust=True)
    fused = res["bgr"]

    sl = (slice(16, -16), slice(16, -16))
    single_bgr = cv2.cvtColor(np.asarray(frames[0]), cv2.COLOR_RGB2BGR)
    psnr_single = 10.0 * np.log10(255.0**2 / float(np.mean((single_bgr[sl].astype(np.float32) - clean[sl].astype(np.float32)) ** 2)))
    psnr_fused = 10.0 * np.log10(255.0**2 / float(np.mean((fused[sl].astype(np.float32) - clean[sl].astype(np.float32)) ** 2)))

    assert res["used_frames"] == 4
    assert psnr_fused - psnr_single > 4.0, f"仿射融合 PSNR 增益不足: {psnr_single:.2f} -> {psnr_fused:.2f}"


def test_sharpness_gate_drops_severely_blurred_frame():
    """连拍中混入严重糊帧时，锐度门控应自动剔除并保持融合清晰度。"""
    clean = _make_textured_bgr(320, 240)
    h, w = clean.shape[:2]
    crisp_pil = Image.fromarray(cv2.cvtColor(clean, cv2.COLOR_BGR2RGB))
    blurry = cv2.GaussianBlur(clean, (15, 15), 4.5)
    blurry_pil = Image.fromarray(cv2.cvtColor(blurry, cv2.COLOR_BGR2RGB))

    res = multiframe.fuse_to_bgr([crisp_pil, blurry_pil, crisp_pil, crisp_pil], w, h, robust=True)
    assert res["dropped_frames"] >= 1
    assert res["used_frames"] == 3


def test_luma_detail_refinement_preserves_chroma_and_flat_regions():
    """亮度通道细节精修只动 Y 通道（Cr/Cb 完全不变）且提升真实边缘锐度。"""
    bgr = _make_textured_bgr(256, 192)
    # 右上角放一块纯平天空测试防增噪
    bgr[0:60, 180:256] = (210, 160, 120)

    before_ycrcb = cv2.cvtColor(bgr, cv2.COLOR_BGR2YCrCb)
    after = multiframe.refine_luma_detail_bgr(bgr, strength=0.58)
    after_ycrcb = cv2.cvtColor(after, cv2.COLOR_BGR2YCrCb)

    # 1. 色度通道几乎零变化（仅受 RGB<->YCrCb 整数舍入 ≤ 2）
    cr_diff = float(np.mean(np.abs(before_ycrcb[:, :, 1].astype(np.float32) - after_ycrcb[:, :, 1].astype(np.float32))))
    cb_diff = float(np.mean(np.abs(before_ycrcb[:, :, 2].astype(np.float32) - after_ycrcb[:, :, 2].astype(np.float32))))
    assert cr_diff < 1.5 and cb_diff < 1.5

    # 2. 纯平区域亮度零噪点放大（按单通道计算标准差，避免 B/G/R 三通道差值混入）
    flat_luma_std = float(np.std(after_ycrcb[8:52, 188:248, 0].astype(np.float32)))
    assert flat_luma_std < 0.5

    # 3. 有纹理区域的拉普拉斯锐度应明确提升
    s_before = float(cv2.Laplacian(before_ycrcb[80:, :160, 0], cv2.CV_32F).var())
    s_after = float(cv2.Laplacian(after_ycrcb[80:, :160, 0], cv2.CV_32F).var())
    assert s_after > s_before * 1.15


def test_superres_50mp_and_200mp_endpoints_with_espcn(client, auth_headers):
    """50MP (2×) 与 200MP (4×) 端到端走并行 ESPCN + Y 细节精修 + 单次快速落盘。"""
    clean = _make_textured_bgr(160, 120)
    urls = []
    for i in range(3):
        buf = io.BytesIO()
        Image.fromarray(cv2.cvtColor(clean, cv2.COLOR_BGR2RGB)).save(buf, "JPEG", quality=92)
        up = client.post(
            "/api/upload",
            headers=auth_headers,
            files={"file": (f"burst_{i}.jpg", buf.getvalue(), "image/jpeg")},
        )
        assert up.status_code == 200
        urls.append(up.json()["url"])

    model = "espcn" if learned_sr.available("espcn") else "none"

    r50 = client.post(
        "/api/ai/superres",
        headers=auth_headers,
        json={"image_urls": urls, "model": model, "target_mp": 50},
    )
    assert r50.status_code == 200, r50.text
    b50 = r50.json()
    assert b50["width"] == 320 and b50["height"] == 240

    r200 = client.post(
        "/api/ai/superres",
        headers=auth_headers,
        json={"image_urls": urls, "model": model, "target_mp": 200},
    )
    assert r200.status_code == 200, r200.text
    b200 = r200.json()
    assert b200["width"] == 640 and b200["height"] == 480


def test_single_frame_exact_target_mp_superres(client, auth_headers):
    """单帧即梦成片走 exact_target_mp + skip_polish，可精准放大到目标 MP 而不报错。"""
    clean = _make_textured_bgr(320, 240)
    buf = io.BytesIO()
    Image.fromarray(cv2.cvtColor(clean, cv2.COLOR_BGR2RGB)).save(buf, "JPEG", quality=92)
    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("jimeng_single.jpg", buf.getvalue(), "image/jpeg")},
    )
    assert up.status_code == 200
    url = up.json()["url"]

    resp = client.post(
        "/api/ai/superres",
        headers=auth_headers,
        json={
            "image_urls": [url],
            "model": "none",
            "target_mp": 8,
            "exact_target_mp": True,
            "skip_polish": True,
        },
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["frames"] == 1
    assert 7.8 <= body["megapixels"] <= 8.2, body
