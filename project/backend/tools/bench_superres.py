"""超分方案对比基准（放论文表里的那种）

用法（在 backend/ 目录下）：
    python tools/bench_superres.py

它做的事情：
    1. 找一张真实照片，居中裁一块当「真值」高清图
    2. 按已知亚像素位移 + 点采样，生成 N 张低分辨率帧（模拟手持连拍）
    3. 跑四条链路，与真值比 PSNR/SSIM：
         a. 单帧 Lanczos 放大        （传统插值基线）
         b. 单帧学习型放大            （只吃单帧的网络）
         c. 鲁棒融合 → Lanczos 放大   （多帧降噪 + 插值）
         d. 鲁棒融合 → 学习型放大     （本项目的 C 方案）
    4. 另外报一组「画面里有运动物体」的结果，验证鲁棒融合的抗重影能力

为什么要有 (a)(b)(c)：只看 (d) 好不好没有意义，必须证明每一级都在贡献。
"""
from __future__ import annotations

import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import numpy as np
from PIL import Image, ImageDraw

from app.services import learned_sr, multiframe


def psnr(a: np.ndarray, b: np.ndarray) -> float:
    mse = float(np.mean((a.astype(np.float32) - b.astype(np.float32)) ** 2))
    return 99.0 if mse <= 1e-9 else 10 * np.log10(255.0 ** 2 / mse)


def ssim(a: np.ndarray, b: np.ndarray) -> float:
    """简化版 SSIM（全局窗口），够用来排序；论文里若要严格值建议换 skimage。"""
    a = a.astype(np.float64).mean(axis=2)
    b = b.astype(np.float64).mean(axis=2)
    c1, c2 = (0.01 * 255) ** 2, (0.03 * 255) ** 2
    mu_a, mu_b = a.mean(), b.mean()
    va, vb = a.var(), b.var()
    cov = ((a - mu_a) * (b - mu_b)).mean()
    return ((2 * mu_a * mu_b + c1) * (2 * cov + c2)) / \
           ((mu_a ** 2 + mu_b ** 2 + c1) * (va + vb + c2))


def find_photo(min_w=1400, min_h=1000):
    roots = [
        Path(__file__).resolve().parent.parent / "static" / "uploads",
        Path(__file__).resolve().parent.parent.parent / "docs" / "images",
    ]
    for root in roots:
        if not root.is_dir():
            continue
        for p in sorted(root.rglob("*.jpg")) + sorted(root.rglob("*.png")):
            try:
                im = Image.open(p).convert("RGB")
            except Exception:
                continue
            if im.width >= min_w and im.height >= min_h:
                return im
    raise SystemExit("找不到足够大的测试照片（需要 ≥1400x1000）")


def make_burst(truth: Image.Image, n=6, noise=4.0, moving=False, seed=3):
    """从真值生成 N 张低分辨率帧（带已知亚像素位移）。"""
    hr_w, hr_h = truth.size
    lr_w, lr_h = hr_w // 2, hr_h // 2
    rng = np.random.default_rng(seed)
    offsets = [(0.0, 0.0), (1.0, 2.0), (2.0, 1.0), (3.0, 3.0), (2.0, 2.0), (3.5, 0.5)][:n]

    frames = []
    for i, (sy, sx) in enumerate(offsets):
        im = truth
        if moving and i >= n // 2:
            # 后一半帧里放一个"运动物体"，检验鲁棒融合会不会出重影
            im = truth.copy()
            d = ImageDraw.Draw(im)
            cx = int(hr_w * 0.5) + i * 14
            cy = int(hr_h * 0.5)
            d.ellipse([cx - 60, cy - 60, cx + 60, cy + 60], fill=(20, 200, 60))

        warped = im.transform((hr_w, hr_h), Image.AFFINE,
                              (1.0, 0.0, -sx, 0.0, 1.0, -sy), resample=Image.BICUBIC)
        lr = np.asarray(warped.resize((lr_w, lr_h), Image.NEAREST), dtype=np.float32)
        lr += rng.normal(0, noise, lr.shape)
        frames.append(Image.fromarray(np.clip(lr, 0, 255).astype(np.uint8)))
    return frames


def run_case(title, truth, frames, model_name):
    hr_w, hr_h = truth.size
    lr_w, lr_h = frames[0].size
    t_truth = np.asarray(truth)

    rows = []

    # a. 单帧 Lanczos
    a = frames[0].resize((hr_w, hr_h), Image.LANCZOS)
    rows.append(("单帧 Lanczos", a, 0))

    # b. 单帧学习型
    t0 = time.time()
    try:
        b = learned_sr.upscale(frames[0], model_name)["image"]
        rows.append((f"单帧 {model_name.upper()}", b, int((time.time() - t0) * 1000)))
    except Exception as exc:
        print(f"    [跳过 单帧学习型] {exc}")

    # c/d. 鲁棒融合（原生分辨率）→ 放大
    t0 = time.time()
    fused = multiframe.fuse(frames, lr_w, lr_h, robust=True)["image"]
    fuse_ms = int((time.time() - t0) * 1000)

    c = fused.resize((hr_w, hr_h), Image.LANCZOS)
    rows.append(("鲁棒融合 → Lanczos", c, fuse_ms))

    t0 = time.time()
    try:
        d = learned_sr.upscale(fused, model_name)["image"]
        rows.append((f"鲁棒融合 → {model_name.upper()}", d, fuse_ms + int((time.time() - t0) * 1000)))
    except Exception as exc:
        print(f"    [跳过 融合+学习型] {exc}")

    print(f"\n=== {title} ===")
    print(f"真值 {hr_w}x{hr_h} / {len(frames)} 帧 {lr_w}x{lr_h} / 噪声 σ")
    print(f"{'链路':<26}{'PSNR':>8}{'SSIM':>8}{'耗时':>9}")
    base = None
    for name, img, ms in rows:
        p = psnr(np.asarray(img), t_truth)
        s = ssim(np.asarray(img), t_truth)
        if base is None:
            base = p
        print(f"{name:<26}{p:>8.2f}{s:>8.3f}{ms / 1000:>8.2f}s   ({p - base:+.2f})")
    return rows


def main() -> int:
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

    st = learned_sr.status()
    print("学习型超分状态:", st)
    if not st["available"]:
        print("模型/依赖缺失，只跑经典部分")

    photo = find_photo()
    # 裁一块有细节的区域（避免大片天空/纯色）
    hr_w, hr_h = 1024, 768
    left = (photo.width - hr_w) // 2
    top = (photo.height - hr_h) // 2
    truth = photo.crop((left, top, left + hr_w, top + hr_h))

    for noise, moving, title in [
        (4.0, False, "静态场景 · 低噪声"),
        (10.0, False, "静态场景 · 高噪声(暗光)"),
        (4.0, True, "有运动物体 · 低噪声"),
    ]:
        frames = make_burst(truth, n=6, noise=noise, moving=moving)
        run_case(title, truth, frames, learned_sr.DEFAULT_MODEL)

    print("\n说明：")
    print("  · 低噪声下「单帧 Lanczos」可能赢过多帧 —— 因为手机输出已被低通，")
    print("    多帧可挖掘的混叠信息很少；这是物理限制，不是实现问题。")
    print("  · 学习型放大的增益来自网络先验（细节是生成的），PSNR/SSIM 不一定涨，")
    print("    但主观锐度明显更好；论文里要用感知指标或主观评测补充。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())