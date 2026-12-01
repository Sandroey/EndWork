"""多帧鲁棒融合 + 学习型放大 —— 通用场景的「高像素」管线

定位（务必先读）：
    这不是"恢复真实光学细节"，而是业界主流做法（Google Super Res Zoom 同思路）：
        连拍 N 帧 → 亚像素配准 → 鲁棒融合（去噪 + 抗运动）→ 学习型放大
    产出的 50MP 里，**分辨率增益来自网络先验，不是传感器真实采样**。
    论文里必须写成"感知清晰度提升"，不能写成"真实 50MP"。

相比纯经典多帧（IBP）的区别：
    · 融合用逐像素中值做鲁棒基准，偏离过大的帧贡献被压制 → **允许画面里有运动物体**
      （树叶、路人、流水不会被平均成重影），这是"通用场景"的前提
    · 按条带处理，50MP 也不爆内存
    · 放大交给 ESPCN/EDSR/FSRCNN（OpenCV dnn_superres），而不是插值核

实测（真实照片、6 帧、2 倍）见 tools/bench_superres.py 的输出。
"""
from __future__ import annotations

import io
import logging
import time

import numpy as np
from PIL import Image, ImageFilter

logger = logging.getLogger(__name__)

MIN_WEIGHT = 1e-3

# 条带行数：决定鲁棒融合的峰值内存。
# 每个条带要同时持有 N 帧的重采样结果，公式约为
#   N × band_rows × out_w × 3 × 4 字节
# 6 帧 / 256 行 / 8192 宽 ≈ 151MB，配合后端可用内存足够。
BAND_ROWS = 256

# 鲁棒权重：偏差超过 k 倍鲁棒标准差时基本被丢弃
ROBUST_K = 2.5


class SuperResError(RuntimeError):
    """输入不合法或融合失败，调用方转成 4xx/5xx。"""


# ==================== 配准 ====================

def _to_gray_small(img: Image.Image, target_long_edge: int = 1536) -> np.ndarray:
    g = img.convert("L")
    w, h = g.size
    s = min(1.0, target_long_edge / max(w, h))
    if s < 1.0:
        g = g.resize((max(1, int(w * s)), max(1, int(h * s))), Image.BILINEAR)
    return np.asarray(g, dtype=np.float32)


def _cc_at(cross: np.ndarray, u: np.ndarray, v: np.ndarray) -> np.ndarray:
    h, w = cross.shape
    k = np.fft.fftfreq(h)
    l = np.fft.fftfreq(w)
    mu = np.exp(2j * np.pi * np.outer(k, u))
    mv = np.exp(2j * np.pi * np.outer(l, v))
    return np.real(mu.T @ cross @ mv) / (h * w)


def _refine_peak(cross: np.ndarray, py: int, px: int, span: float = 1.0, steps: int = 41):
    us = py + np.linspace(-span, span, steps)
    vs = px + np.linspace(-span, span, steps)
    grid = _cc_at(cross, us, vs)
    iy, ix = np.unravel_index(int(np.argmax(grid)), grid.shape)
    return float(us[iy]), float(vs[ix])


def _phase_correlate(ref: np.ndarray, mov: np.ndarray) -> tuple[float, float]:
    h, w = ref.shape
    win = np.outer(np.hanning(h), np.hanning(w)).astype(np.float32)
    fr = np.fft.rfft2(ref * win)
    fm = np.fft.rfft2(mov * win)

    cross = fr * np.conj(fm)
    cross /= np.abs(cross) + 1e-8

    # 频域限带：欠采样帧的高频是混叠出来的，相位不可靠
    ky = np.fft.fftfreq(h)
    kx = np.fft.rfftfreq(w)
    band = (np.abs(ky)[:, None] <= 0.25) & (np.abs(kx)[None, :] <= 0.25)
    cross = cross * band

    corr = np.fft.irfft2(cross, s=(h, w))
    py, px = np.unravel_index(int(np.argmax(corr)), corr.shape)
    dy, dx = _refine_peak(np.fft.fft2(corr), int(py), int(px))

    if dy > h / 2:
        dy -= h
    if dx > w / 2:
        dx -= w
    return dy, dx


def estimate_shifts(images: list[Image.Image]) -> list[tuple[float, float]]:
    """每帧相对第一帧的平移 (dy, dx)，单位：原图像素。"""
    ref = _to_gray_small(images[0])
    scale_back = images[0].height / ref.shape[0]
    out: list[tuple[float, float]] = []
    for i, img in enumerate(images):
        if i == 0:
            out.append((0.0, 0.0))
            continue
        mov = _to_gray_small(img)
        if mov.shape != ref.shape:
            mov = np.asarray(
                Image.fromarray(mov.astype(np.uint8)).resize(
                    (ref.shape[1], ref.shape[0]), Image.BILINEAR), dtype=np.float32)
        dy, dx = _phase_correlate(ref, mov)
        out.append((dy * scale_back, dx * scale_back))
    return out


# ==================== 重采样 ====================

def _cubic_taps(t: np.ndarray):
    t2 = t * t
    t3 = t2 * t
    return (-0.5 * t3 + t2 - 0.5 * t,
            1.5 * t3 - 2.5 * t2 + 1.0,
            -1.5 * t3 + 2.0 * t2 + 0.5 * t,
            0.5 * t3 - 0.5 * t2)


def _sample_cubic_rowrange(src: np.ndarray, xs: np.ndarray, ys: np.ndarray) -> np.ndarray:
    """三次卷积采样。src (H,W,C)，xs (out_w,)，ys (band_h,)。"""
    h, w = src.shape[:2]
    x0 = np.floor(xs).astype(np.int32)
    y0 = np.floor(ys).astype(np.int32)
    wx = _cubic_taps(xs - x0)
    wy = _cubic_taps(ys - y0)

    acc = None
    for j in range(4):
        yj = np.clip(y0 + j - 1, 0, h - 1)
        rows = src[yj]                                   # (band_h, W, C)
        inner = None
        for i in range(4):
            xi = np.clip(x0 + i - 1, 0, w - 1)
            term = rows[:, xi] * wx[i][None, :, None]    # (band_h, out_w, C)
            inner = term if inner is None else inner + term
        inner = inner * wy[j][:, None, None]
        acc = inner if acc is None else acc + inner
    return acc




# ==================== 鲁棒融合 ====================

def _robust_weights(stack: np.ndarray, k: float = ROBUST_K) -> np.ndarray:
    """逐像素鲁棒权重 (N, h, w, 1)。

    以中值为基准，偏差用 MAD 归一化；Tukey 双权重：
      · 静止区域：各帧偏差都很小 → 权重接近 1，等效于平均（降噪）
      · 运动/遮挡区域：少数帧偏离中值 → 权重迅速降到 0，避免重影
    另外对过曝/死黑像素降权，避免它们污染平均值。
    """
    med = np.median(stack, axis=0)
    dev = np.abs(stack - med[None])                       # (N,h,w,3)
    dev = dev.mean(axis=3, keepdims=True)                 # (N,h,w,1)

    # 鲁棒尺度：1.4826*MAD，跨帧取中值，得到每个像素的"正常波动幅度"
    mad = np.median(dev, axis=0)                          # (h,w,1)
    scale = (1.4826 * mad) + 2.0                          # +2 防止纯平区域除零/过度自信
    u = dev / (k * scale[None])

    w = np.clip(1.0 - u * u, 0.0, None) ** 2              # Tukey

    # 过曝/死黑降权（这些像素本身没有可信信息）
    # med 是 (h,w,3)，通道维是 axis=2
    bright = med.mean(axis=2, keepdims=True)              # (h,w,1)
    w = w * np.where((bright >= 250) | (bright <= 4), 0.25, 1.0)
    return w


def fuse(
    images: list[Image.Image],
    out_w: int,
    out_h: int,
    *,
    robust: bool = True,
    band_rows: int = BAND_ROWS,
    sharpen: float = 0.0,
    progress=None,
) -> dict:
    """连拍多帧 → 一张高分辨率基准图（亚像素配准 + 鲁棒加权融合）。

    Args:
        robust: True 用中值+鲁棒权重（抗运动）；False 用等权平均（仅静态场景）
        sharpen: 融合后是否额外 USM。接学习型放大时建议 0，别和网络争着锐化
    """
    started = time.time()
    if len(images) < 2:
        raise SuperResError("多帧融合至少需要 2 帧")
    if len(images) > 16:
        raise SuperResError("最多支持 16 帧")

    base = images[0]
    lr_w, lr_h = base.size
    for i, im in enumerate(images[1:], start=1):
        if im.size != base.size:
            raise SuperResError(f"第 {i + 1} 帧尺寸 {im.size} 与首帧 {base.size} 不一致")
    # 允许输出 == 输入：这是「先按原生分辨率鲁棒融合、再交给学习型放大」的用法
    # （scale=1 时采样仍按亚像素位移做对齐，等效于带位移补偿的平均，能降噪）
    if out_w < lr_w or out_h < lr_h:
        raise SuperResError("输出尺寸不能小于输入尺寸")

    scale_x = out_w / lr_w
    scale_y = out_h / lr_h

    shifts = estimate_shifts(images)
    if progress:
        progress(0.15)

    frames = [np.asarray(im, dtype=np.float32) for im in images]
    n = len(frames)

    out = np.zeros((out_h, out_w, 3), dtype=np.float32)

    ys_all = (np.arange(out_h, dtype=np.float32) + 0.5) / scale_y - 0.5
    xs_all = (np.arange(out_w, dtype=np.float32) + 0.5) / scale_x - 0.5

    for y0 in range(0, out_h, band_rows):
        y1 = min(y0 + band_rows, out_h)
        ys = ys_all[y0:y1]

        stack = np.empty((n, y1 - y0, out_w, 3), dtype=np.float32)
        valid = np.ones((n, y1 - y0, out_w, 1), dtype=np.float32)

        for k, (arr, (dy, dx)) in enumerate(zip(frames, shifts)):
            xs = xs_all - dx
            yy = ys - dy
            # 越界区域权重记 0，避免边缘被外推值污染
            vx = ((xs >= 0) & (xs <= lr_w - 1)).astype(np.float32)[None, :, None]
            vy = ((yy >= 0) & (yy <= lr_h - 1)).astype(np.float32)[:, None, None]
            v = vx * vy
            stack[k] = _sample_cubic_rowrange(arr, xs, yy)
            valid[k] = v

        if robust and n >= 3:
            w = _robust_weights(stack) * valid
        else:
            w = valid

        num = (stack * w).sum(axis=0)
        den = np.maximum(w.sum(axis=0), MIN_WEIGHT)
        out[y0:y1] = num / den

        if progress:
            progress(0.15 + 0.75 * (y1 / out_h))

    result = Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), mode="RGB")
    if sharpen > 0:
        result = result.filter(
            ImageFilter.UnsharpMask(radius=1.2, percent=int(sharpen * 100), threshold=3))

    elapsed = int((time.time() - started) * 1000)
    logger.info(
        "multiframe fuse: %d 帧 %dx%d -> %dx%d robust=%s %dms",
        n, lr_w, lr_h, out_w, out_h, robust, elapsed)

    if progress:
        progress(1.0)

    return {
        "image": result,
        "width": out_w,
        "height": out_h,
        "frames": n,
        "shifts": shifts,
        "scale": round((scale_x + scale_y) / 2, 4),
        "robust": robust,
        "elapsed_ms": elapsed,
    }


def encode_jpeg(img: Image.Image, quality: int = 92) -> bytes:
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=quality, subsampling=0, optimize=True)
    return buf.getvalue()