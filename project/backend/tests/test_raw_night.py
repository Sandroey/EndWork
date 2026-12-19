"""端云协同 16-bit 线性 RAW 夜景 & HDR 增强服务与接口测试（含 v1/v2 彩噪、色斑、偏色与细节对照）。"""
from __future__ import annotations

import cv2
import numpy as np

from app.services.raw_night import _decode_linear_radiance, enhance_linear_night_or_hdr


def _encode_linear_bgr_16bit_png(lin_bgr: np.ndarray, max_val: float = 2.0) -> bytes:
    u16 = np.clip(lin_bgr / max_val * 65535.0 + 0.5, 0, 65535).astype(np.uint16)
    ok, enc = cv2.imencode(".png", u16)
    assert ok
    return enc.tobytes()


def _make_16bit_dark_room_with_bright_screen_png(w: int = 160, h: int = 120) -> bytes:
    """构造 16-bit 线性大光比图（暗室暗墙 0.015 + 中央高亮电脑白屏 1.50，约 10 档光比）。"""
    lin = np.full((h, w, 3), 0.014, dtype=np.float32)
    lin[::6, :, :] *= 1.35
    lin[35:85, 40:120, :] = 1.55
    lin[48:52, 50:110, :] = 0.45
    lin[62:66, 50:100, :] = 0.45
    return _encode_linear_bgr_16bit_png(lin, max_val=2.0)


def _make_noisy_night_benchmark_png(w: int = 256, h: int = 192) -> bytes:
    """构造固定可复现的夜景评测图：
    - 左上：平坦深暗灰墙 + 高频红绿蓝彩点 + 低频紫/绿大色斑
    - 右上：中性灰阶条（检验白平衡与零偏色）
    - 左下：暗部细纹理布料（检验纹理保留不过度涂抹）
    - 中下：混光暖肤色色块（检验色相保持）
    - 右下：高亮屏幕与深色文字（检验高光不死白且不偏色）
    """
    rng = np.random.default_rng(20261218)
    lin = np.full((h, w, 3), 0.016, dtype=np.float32)

    # 1) 左上平坦深暗墙 (0:96, 0:128)：叠加高频彩噪 + 低频 16px 尺度紫/绿斑块
    hf_noise = rng.normal(0.0, 0.0055, size=(96, 128, 3)).astype(np.float32)
    yy, xx = np.mgrid[0:96, 0:128]
    blotch = (np.sin(xx / 10.0) * np.cos(yy / 9.0)).astype(np.float32)
    lin[0:96, 0:128, 0] += blotch * 0.0045  # B 通道低频斑
    lin[0:96, 0:128, 2] += blotch * 0.0042  # R 通道低频斑（合成为紫/绿交替色斑）
    lin[0:96, 0:128, 1] -= blotch * 0.0030
    lin[0:96, 0:128, :] = np.maximum(lin[0:96, 0:128, :] + hf_noise, 0.001)

    # 2) 右上中性灰阶块 (10:86, 140:246)
    for idx, val in enumerate([0.02, 0.06, 0.16, 0.38]):
        x0 = 140 + idx * 26
        lin[10:86, x0:x0 + 24, :] = val

    # 3) 左下暗部纹理布料 (108:180, 10:110)：精细条纹 + 轻噪点
    tex = np.full((72, 100, 3), 0.032, dtype=np.float32)
    tex[:, ::4, :] = 0.062
    tex[::6, :, :] *= 1.18
    tex += rng.normal(0.0, 0.002, size=tex.shape).astype(np.float32)
    lin[108:180, 10:110, :] = np.maximum(tex, 0.002)

    # 4) 中下暖肤色块 (110:176, 120:172)（BGR 顺序：R > G > B）
    lin[110:176, 120:172, 0] = 0.055  # B
    lin[110:176, 120:172, 1] = 0.095  # G
    lin[110:176, 120:172, 2] = 0.165  # R

    # 5) 右下亮屏 + 深色文字 (108:180, 182:246)
    lin[108:180, 182:246, :] = 1.55
    lin[124:128, 190:238, :] = 0.40
    lin[142:146, 190:234, :] = 0.40
    lin[160:164, 190:230, :] = 0.40

    return _encode_linear_bgr_16bit_png(lin, max_val=2.0)


def _chroma_noise_metrics(bgr_u8: np.ndarray) -> tuple[float, float]:
    """返回 (高频色度标准差, 低频4x下采样色斑标准差)（Lab a/b 通道合并）。"""
    lab = cv2.cvtColor(bgr_u8, cv2.COLOR_BGR2LAB).astype(np.float32)
    a = lab[:, :, 1] - 128.0
    b = lab[:, :, 2] - 128.0
    hf_std = float(np.sqrt(np.var(a) + np.var(b)))

    small = cv2.resize(bgr_u8, (max(4, bgr_u8.shape[1] // 4), max(4, bgr_u8.shape[0] // 4)), interpolation=cv2.INTER_AREA)
    lab_s = cv2.cvtColor(small, cv2.COLOR_BGR2LAB).astype(np.float32)
    a_s = lab_s[:, :, 1] - 128.0
    b_s = lab_s[:, :, 2] - 128.0
    lf_std = float(np.sqrt(np.var(a_s) + np.var(b_s)))
    return hf_std, lf_std


def test_color_protocol_16bit_png_roundtrip_preserves_channels_and_gray():
    """验证 16-bit PNG 编解码协议：中性灰无偏色，红/绿/蓝纯色通道无交换或截断。"""
    lin = np.zeros((32, 64, 3), dtype=np.float32)
    lin[:, 0:16, :] = 0.25          # 中性灰
    lin[:, 16:32, 2] = 0.50         # 纯红 (BGR idx=2)
    lin[:, 32:48, 1] = 0.50         # 纯绿 (BGR idx=1)
    lin[:, 48:64, 0] = 0.50         # 纯蓝 (BGR idx=0)

    png_bytes = _encode_linear_bgr_16bit_png(lin, max_val=2.0)
    dec, bits = _decode_linear_radiance(png_bytes, max_val=2.0)
    assert bits == 16
    assert np.allclose(dec[:, 0:16, :], 0.25, atol=1e-4)
    assert np.allclose(dec[:, 16:32, 2], 0.50, atol=1e-4)
    assert np.allclose(dec[:, 16:32, 0:2], 0.0, atol=1e-4)
    assert np.allclose(dec[:, 32:48, 1], 0.50, atol=1e-4)
    assert np.allclose(dec[:, 48:64, 0], 0.50, atol=1e-4)


def test_raw_night_16bit_lifts_dark_room_and_keeps_bright_screen_readable():
    png_bytes = _make_16bit_dark_room_with_bright_screen_png()
    for ver in ("v1", "v2"):
        res = enhance_linear_night_or_hdr(
            png_bytes, mode="night", max_val=2.0, frames_merged=4, boost=1.0, algo_version=ver
        )
        assert res.bit_depth == 16
        assert res.algo_version == ver
        assert res.width == 160 and res.height == 120
        assert len(res.ev_stops) == 4
        assert res.dynamic_range_stops >= 5.0

        dark_wall_mean = float(res.bgr[5:25, 5:25].mean())
        assert dark_wall_mean > 60.0, f"{ver} 暗墙应明显提亮，实际={dark_wall_mean:.1f}"

        screen_bg = float(res.bgr[40:44, 55:105].mean())
        screen_text = float(res.bgr[48:52, 55:105].mean())
        assert screen_bg - screen_text > 25.0, f"{ver} 亮屏文字应清晰可读，bg={screen_bg:.1f}, text={screen_text:.1f}"


def test_raw_night_v2_reduces_chroma_speckles_and_blotches_without_losing_detail():
    """同一份带彩噪与低频色斑的线性素材：v2 应在可比亮度下显著压制暗部彩噪与低频斑块，且保灰平衡/肤色/纹理。"""
    png_bytes = _make_noisy_night_benchmark_png()
    res_v1 = enhance_linear_night_or_hdr(
        png_bytes, mode="night", max_val=2.0, frames_merged=3, boost=1.0, algo_version="v1", return_stages=True
    )
    res_v2 = enhance_linear_night_or_hdr(
        png_bytes, mode="night", max_val=2.0, frames_merged=3, boost=1.0, algo_version="v2", return_stages=True
    )

    assert set(res_v2.debug_stages.keys()) >= {"denoised_0ev", "mapped", "final"}

    # 1) 暗墙区可比亮度检查（不能靠把暗部压黑作弊）
    wall_v1 = res_v1.bgr[8:88, 8:120]
    wall_v2 = res_v2.bgr[8:88, 8:120]
    luma_v1 = float(cv2.cvtColor(wall_v1, cv2.COLOR_BGR2GRAY).mean())
    luma_v2 = float(cv2.cvtColor(wall_v2, cv2.COLOR_BGR2GRAY).mean())
    assert luma_v2 >= luma_v1 * 0.78 and luma_v2 > 55.0, f"v2 暗墙不能靠压黑胜出: v1={luma_v1:.1f}, v2={luma_v2:.1f}"

    # 2) 平坦暗区高频彩噪与低频色斑均应显著下降（远超 15% 首轮实验目标）
    hf_v1, lf_v1 = _chroma_noise_metrics(wall_v1)
    hf_v2, lf_v2 = _chroma_noise_metrics(wall_v2)
    assert hf_v2 < hf_v1 * 0.75, f"v2 高频彩噪应显著下降: v1={hf_v1:.2f}, v2={hf_v2:.2f}"
    assert lf_v2 < lf_v1 * 0.75, f"v2 低频色斑应显著下降: v1={lf_v1:.2f}, v2={lf_v2:.2f}"

    # 3) 中性灰阶无偏色
    gray_patch = res_v2.bgr[20:76, 170:212]
    b_m, g_m, r_m = [float(gray_patch[:, :, c].mean()) for c in range(3)]
    max_cast = max(abs(r_m - g_m), abs(g_m - b_m), abs(r_m - b_m))
    assert max_cast < 5.0, f"中性灰块不应偏色: B={b_m:.1f}, G={g_m:.1f}, R={r_m:.1f}"

    # 4) 暖肤色块色相保持（R > G > B）
    skin_patch = res_v2.bgr[118:168, 128:164]
    sb, sg, sr = [float(skin_patch[:, :, c].mean()) for c in range(3)]
    assert sr > sg > sb, f"暖肤色应保持 R>G>B: B={sb:.1f}, G={sg:.1f}, R={sr:.1f}"

    # 5) 暗部纹理布料保留清晰反差（标准差未塌陷）
    tex_v2 = cv2.cvtColor(res_v2.bgr[114:174, 16:104], cv2.COLOR_BGR2GRAY).astype(np.float32)
    assert float(tex_v2.std()) > 12.0, f"暗部纹理反差应保留，std={tex_v2.std():.2f}"

    # 6) 亮屏文字清晰可读
    scr_bg = float(res_v2.bgr[112:120, 192:236].mean())
    scr_txt = float(res_v2.bgr[124:128, 192:236].mean())
    assert scr_bg - scr_txt > 25.0, f"亮屏文字应清晰: bg={scr_bg:.1f}, txt={scr_txt:.1f}"


def test_raw_night_v3_keeps_colored_lights_and_reduces_flat_wall_blotches():
    linear, _ = _decode_linear_radiance(_make_noisy_night_benchmark_png())
    # 在暗墙旁放置亮度接近的蓝色灯带，检查色彩边界是否被降噪抹平。
    linear[24:68, 134:137] = (0.52, 0.018, 0.013)
    source = _encode_linear_bgr_16bit_png(linear)
    v2, v3 = [enhance_linear_night_or_hdr(source, algo_version=v, frames_merged=4) for v in ("v2", "v3")]
    assert v3.algo_version == "v3"
    wall2, wall3 = [result.bgr[8:88, 8:120] for result in (v2, v3)]
    hf2, lf2 = _chroma_noise_metrics(wall2)
    hf3, lf3 = _chroma_noise_metrics(wall3)
    assert lf3 < lf2 and hf3 <= hf2 * 1.05
    avg2, avg3 = (float(cv2.cvtColor(wall, cv2.COLOR_BGR2GRAY).mean()) for wall in (wall2, wall3))
    assert 0.95 < avg3 / avg2 < 1.05
    blue, green, red = [float(v3.bgr[32:60, 135, c].mean()) for c in range(3)]
    assert blue > max(green, red) + 35
    bright = float(v3.bgr[112:120, 192:236].mean())
    letters = float(v3.bgr[124:128, 192:236].mean())
    assert bright - letters > 25


def test_raw_hdr_endpoint_returns_result_and_negotiates_version(client, auth_headers):
    png_bytes = _make_16bit_dark_room_with_bright_screen_png(128, 96)
    resp = client.post(
        "/api/ai/night",
        headers=auth_headers,
        files={"file": ("linear16.png", png_bytes, "image/png")},
        data={"mode": "night", "max_val": "2.0", "frames_merged": "3", "boost": "1.0", "algo_version": "v2"},
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data["bit_depth"] == 16
    assert data["frames_merged"] == 3
    assert data["width"] == 128 and data["height"] == 96
    assert "/uploads/" in data["output_url"]
    assert data["process_id"] > 0
    assert data["algo_version"] == "v2"
    assert "v2" in data["provider"]
    assert "input_clip_ratio" in data["metrics"]

    # 同时验证旧版兼容以及新端点对应的版本与存档信息。
    for version in ("v1", "v3"):
        response = client.post(
            "/api/ai/night",
            headers=auth_headers,
            files={"file": ("linear16.png", png_bytes, "image/png")},
            data={"mode": "night", "max_val": "2.0", "frames_merged": "3",
                  "boost": "1.0", "algo_version": version},
        )
        assert response.status_code == 200, response.text
        result = response.json()
        assert result["algo_version"] == version
        assert result["provider"].endswith(version)


def test_hires_jimeng_polish_uses_exact_prompt_and_preserves_resolution(monkeypatch):
    """50/200MP 超分完成后交给即梦精修：校验固定提示词、尺寸不缩水且压制暗部彩噪。"""
    from app.routers import ai as ai_router
    from app.services import genimg

    rng = np.random.default_rng(7)
    h, w = 240, 320
    # 构造带暗部彩噪与右侧清晰边缘的高分测试图
    final_bgr = np.full((h, w, 3), 42, dtype=np.int16)
    final_bgr[:, : w // 2, 0] += rng.integers(-18, 19, size=(h, w // 2))
    final_bgr[:, : w // 2, 2] += rng.integers(-18, 19, size=(h, w // 2))
    final_bgr[:, w // 2 :, :] = 180
    final_bgr = np.clip(final_bgr, 0, 255).astype(np.uint8)
    before_chroma = float(np.std(final_bgr[:, : w // 2, 2].astype(np.float32) - final_bgr[:, : w // 2, 0].astype(np.float32)))

    # 模拟即梦返回通透无彩噪的 1/2 尺寸精修图
    clean_ai = np.full((h // 2, w // 2, 3), 38, dtype=np.uint8)
    clean_ai[:, w // 4 :, :] = 186
    _, ai_jpg = cv2.imencode(".jpg", clean_ai, [int(cv2.IMWRITE_JPEG_QUALITY), 95])

    captured = {}

    def fake_generate(prompt, **kwargs):
        captured["prompt"] = prompt
        captured["has_ref_bytes"] = bool(kwargs.get("reference_bytes"))
        return {"raw": ai_jpg.tobytes(), "model": "doubao-seedream-5-5-261028", "elapsed_ms": 120}

    monkeypatch.setattr(genimg, "is_available", lambda: True)
    monkeypatch.setattr(genimg, "generate", fake_generate)

    info = ai_router._apply_jimeng_hires_polish(final_bgr, target_mp=200)
    assert info["applied"] is True
    assert captured["has_ref_bytes"] is True
    assert captured["prompt"] == (
        "在原图基础上只做画质优化：抑制暗部与纯色区域的噪点和彩色噪斑，"
        "去除灰雾与浑浊，让画面通透；轻微提升清晰度与层次，黑位扎实、白色干净、"
        "颜色不混浊。保持原构图、人物、物体位置、光线方向和色彩倾向，"
        "不重绘、不美化、不加颗粒、不加暗角。"
    )
    assert final_bgr.shape == (h, w, 3)
    after_chroma = float(np.std(final_bgr[:, : w // 2, 2].astype(np.float32) - final_bgr[:, : w // 2, 0].astype(np.float32)))
    assert after_chroma < before_chroma * 0.45, f"暗部彩噪应大幅下降: {before_chroma:.2f} -> {after_chroma:.2f}"
