"""16-bit 线性 RAW 端云协同夜景 & 高动态范围增强引擎（OpenCV C++ SIMD）。

算法版本：
    - `v1`（基线对照）：线性光虚拟曝光 → 8-bit Mertens 融合 → 提亮后暗部 NLM → CLAHE + USM；
    - `v2`（默认，先降彩噪再提亮精修）：
        1. **16-bit 线性光无损解码与颜色协议校验**：读取端侧 16-bit 线性 sRGB/D65 PNG（OpenCV 自动转 BGR）；
        2. **线性域噪声估计与原亮度阴影掩码**：在提亮前基于原始线性亮度 `Y_lin` 与方差稳定（Anscombe）域
           计算局部噪声水平、暗部权重与边缘平坦度掩码；
        3. **多尺度保边线性色度与保守亮度降噪（先于色调映射）**：
           在 Anscombe-对手色域（Y/Cb/Cr）分别做粗尺度（1/4 分辨率，消低频色斑）与细尺度（消高频彩点）
           亮度引导滤波（Guided Filter），并仅对低纹理暗部做保守亮度抑噪，保护人脸、发丝、文字与霓虹边缘；
        4. **统一亮度滚降 + 克制饱和度权重的 Mertens 多尺度融合**：
           高光按统一亮度比例滚降避免分通道截断偏色，降低暗景虚拟提亮上限与 Mertens 饱和度权重，
           避免偏好带彩噪的暗部局部；
        5. **原始信噪比门控微反差与锐化**：深暗区不锐化，仅对中亮区清晰边缘轻度提锐。
"""
from __future__ import annotations

import logging
import time
from dataclasses import dataclass, field

import cv2
import numpy as np

logger = logging.getLogger(__name__)

LATEST_ALGO_VERSION = "v2"
SUPPORTED_ALGO_VERSIONS = ("v1", "v2", "v3")


@dataclass
class RawNightResult:
    bgr: np.ndarray
    width: int
    height: int
    bit_depth: int
    ev_stops: list[float]
    dynamic_range_stops: float
    duration_ms: int
    provider: str
    notes: list[str]
    algo_version: str = LATEST_ALGO_VERSION
    metrics: dict[str, float] = field(default_factory=dict)
    debug_stages: dict[str, np.ndarray] = field(default_factory=dict)


def _linear_to_srgb_u8(lin_bgr: np.ndarray) -> np.ndarray:
    """v1 分通道柔和肩部线性光 → 8-bit sRGB 转换（保留用于 v1 基线对照）。"""
    x = np.maximum(lin_bgr, 0.0)
    hi = x > 0.85
    if np.any(hi):
        excess = x[hi] - 0.85
        x = x.copy()
        x[hi] = 0.85 + 0.15 * (excess / (excess + 0.15))
    x = np.clip(x, 0.0, 1.0)
    srgb = np.where(
        x <= 0.0031308,
        x * 12.92,
        1.055 * np.power(np.maximum(x, 1e-6), 1.0 / 2.4) - 0.055,
    )
    return np.clip(srgb * 255.0 + 0.5, 0, 255).astype(np.uint8)


def _linear_to_srgb_luma_rolloff_f32(lin_bgr: np.ndarray) -> np.ndarray:
    """v2 统一亮度滚降高光保护 + 平滑超色域去色 → float32 sRGB [0, 1]。

    先按线性亮度统一缩放 RGB 防止分通道压缩引起高光偏色，
    再仅对超色域单通道向亮度平滑收敛，最后精确 sRGB 编码。
    """
    x = np.maximum(lin_bgr, 0.0)
    y = 0.0722 * x[:, :, 0] + 0.7152 * x[:, :, 1] + 0.2126 * x[:, :, 2]

    knee = 0.80
    hi = y > knee
    if np.any(hi):
        y_hi = y[hi]
        excess = y_hi - knee
        y_new = knee + (1.0 - knee) * (excess / (excess + 0.24))
        scale = y_new / np.maximum(y_hi, 1e-6)
        x = x.copy()
        x[hi] *= scale[:, None]
        y = y.copy()
        y[hi] = y_new

    # 平滑处理仍超过 1.0 的高饱和超色域通道：沿亮度等值线向中性灰收敛，不突变色相
    peak = np.max(x, axis=2)
    over = peak > 1.0
    if np.any(over):
        if x is lin_bgr:
            x = x.copy()
        y_o = np.clip(y[over], 0.0, 0.999)
        p_o = peak[over]
        denom = np.maximum(p_o - y_o, 1e-5)
        alpha = np.clip((1.0 - y_o) / denom, 0.0, 1.0)[:, None]
        x[over] = y_o[:, None] + (x[over] - y_o[:, None]) * alpha

    x = np.clip(x, 0.0, 1.0)
    return np.where(
        x <= 0.0031308,
        x * 12.92,
        1.055 * np.power(np.maximum(x, 1e-6), 1.0 / 2.4) - 0.055,
    ).astype(np.float32)


def _srgb_u8_to_linear(bgr_u8: np.ndarray) -> np.ndarray:
    v = bgr_u8.astype(np.float32) * (1.0 / 255.0)
    return np.where(v <= 0.04045, v / 12.92, np.power((v + 0.055) / 1.055, 2.4)).astype(np.float32)


def _decode_linear_radiance(raw_bytes: bytes, max_val: float = 2.0) -> tuple[np.ndarray, int]:
    """解码 16-bit 线性 PNG 或 8-bit 图像，返回 (linear_bgr_float32, bit_depth)。"""
    arr = np.frombuffer(raw_bytes, dtype=np.uint8)
    img = cv2.imdecode(arr, cv2.IMREAD_UNCHANGED)
    if img is None:
        raise ValueError("无法解码上传的图像字节流")
    if img.ndim == 2:
        img = cv2.cvtColor(img, cv2.COLOR_GRAY2BGR)
    elif img.shape[2] == 4:
        img = img[:, :, :3]

    if img.dtype == np.uint16:
        scale = float(max(max_val, 0.5)) / 65535.0
        return img.astype(np.float32) * scale, 16
    return _srgb_u8_to_linear(img), 8


def _guided_filter_gray(guide: np.ndarray, src: np.ndarray, radius: int, eps: float) -> np.ndarray:
    """快速 O(N) 亮度引导保边滤波（float32，纯 OpenCV SIMD boxFilter）。"""
    k = max(3, int(radius) * 2 + 1)
    ksize = (k, k)
    mean_i = cv2.boxFilter(guide, cv2.CV_32F, ksize, borderType=cv2.BORDER_REFLECT)
    mean_p = cv2.boxFilter(src, cv2.CV_32F, ksize, borderType=cv2.BORDER_REFLECT)
    mean_ip = cv2.boxFilter(guide * src, cv2.CV_32F, ksize, borderType=cv2.BORDER_REFLECT)
    cov_ip = mean_ip - mean_i * mean_p

    mean_ii = cv2.boxFilter(guide * guide, cv2.CV_32F, ksize, borderType=cv2.BORDER_REFLECT)
    var_i = np.maximum(mean_ii - mean_i * mean_i, 0.0)

    a = cov_ip / (var_i + eps)
    b = mean_p - a * mean_i

    mean_a = cv2.boxFilter(a, cv2.CV_32F, ksize, borderType=cv2.BORDER_REFLECT)
    mean_b = cv2.boxFilter(b, cv2.CV_32F, ksize, borderType=cv2.BORDER_REFLECT)
    return mean_a * guide + mean_b


def _estimate_mad_sigma(plane: np.ndarray, mask: np.ndarray | None = None) -> float:
    """Immerkaer 3x3 高通 MAD 稳健噪声估计（对真实边缘与纹理鲁棒）。"""
    h, w = plane.shape[:2]
    if h < 6 or w < 6:
        return 0.005
    step = max(1, min(h, w) // 200)
    sub = plane[::step, ::step]
    kernel = np.array([[1, -2, 1], [-2, 4, -2], [1, -2, 1]], dtype=np.float32)
    resp = np.abs(cv2.filter2D(sub, cv2.CV_32F, kernel, borderType=cv2.BORDER_REFLECT))
    if mask is not None:
        sub_m = mask[::step, ::step]
        vals = resp[sub_m]
        if vals.size < 64:
            vals = resp.ravel()
    else:
        vals = resp.ravel()
    if vals.size == 0:
        return 0.005
    # sqrt(pi/2)/6 ≈ 0.2089, MAD->sigma = 1.4826
    mad = float(np.median(vals))
    return float(np.clip(mad * 0.2089 * 1.4826, 0.001, 0.25))


def _denoise_linear_v2(
    lin_bgr: np.ndarray,
    *,
    is_night: bool,
    frames_merged: int,
    protect_color_edges: bool = False,
) -> tuple[np.ndarray, np.ndarray, dict[str, float]]:
    """v2 线性域先降彩噪（粗尺度消低频色斑 + 细尺度消高频彩点）与保守暗部亮度降噪。

    返回 `(denoised_lin_bgr, orig_luma_lin, noise_metrics)`。
    """
    h, w = lin_bgr.shape[:2]
    x = np.maximum(lin_bgr, 0.0)
    orig_y = 0.0722 * x[:, :, 0] + 0.7152 * x[:, :, 1] + 0.2126 * x[:, :, 2]

    # 1) Anscombe 平方根方差稳定变换（让泊松散粒噪声在线性暗部与中灰近似同方差）
    offset = 1.0e-4
    z = np.sqrt(x + offset).astype(np.float32)
    zb = z[:, :, 0]
    zg = z[:, :, 1]
    zr = z[:, :, 2]

    # 无损可逆亮度-色差分解（Rec.709 / sRGB D65 权重）
    yz = 0.0722 * zb + 0.7152 * zg + 0.2126 * zr
    cb = zb - yz
    cr = zr - yz

    # 2) 基于原始线性亮度计算暗部权重与边缘保护掩码（绝不在提亮后才算掩码）
    dark_mask_bool = orig_y < 0.14
    sigma_y = _estimate_mad_sigma(yz, dark_mask_bool)
    sigma_c = max(_estimate_mad_sigma(cb, dark_mask_bool), _estimate_mad_sigma(cr, dark_mask_bool))

    # 原始暗度权重：orig_y < 0.18 进入降噪，深暗区（< 0.04）满权，亮区平滑归零保护霓虹/文字
    shadow_knee = 0.22 if is_night else 0.14
    shadow_w = np.clip((shadow_knee - orig_y) / shadow_knee, 0.0, 1.0)
    shadow_w = np.power(shadow_w, 0.65).astype(np.float32)

    # 局部结构平坦度掩码（保护人脸轮廓、发丝、细字与强边缘）
    gx = cv2.Sobel(yz, cv2.CV_32F, 1, 0, ksize=3)
    gy = cv2.Sobel(yz, cv2.CV_32F, 0, 1, ksize=3)
    grad = np.sqrt(gx * gx + gy * gy)
    edge_scale = max(0.035, sigma_y * 4.5)
    flat_w = (1.0 / (1.0 + np.square(grad / edge_scale))).astype(np.float32)

    # 霓虹等高饱和区域可能整体亮度偏低，峰值通道仍需要高光保护。
    # 色度边界用低噪声梯度识别，保留亮度接近的暖窗与冷墙之间的色彩分界。
    color_edge_w = np.ones_like(flat_w)
    if protect_color_edges and is_night:
        peak = cv2.GaussianBlur(np.max(x, axis=2), (0, 0), 0.7)
        shadow_w *= 1.0 - np.clip((peak - 0.22) / 0.42, 0.0, 1.0)
        chroma_edge = np.zeros_like(yz)
        for chroma in (cb, cr):
            smooth = cv2.GaussianBlur(chroma, (0, 0), 1.05)
            dx = cv2.Sobel(smooth, cv2.CV_32F, 1, 0, ksize=3)
            dy = cv2.Sobel(smooth, cv2.CV_32F, 0, 1, ksize=3)
            chroma_edge = np.maximum(chroma_edge, cv2.magnitude(dx, dy))
        confidence = np.clip((chroma_edge - max(0.075, 5.0 * sigma_c)) / 0.12, 0.0, 3.0)
        color_edge_w = 1.0 / (1.0 + confidence * confidence)

    # 帧数只作为温和微调系数，核心强度由局部实测噪声主导
    frame_factor = float(np.clip(1.0 / np.power(max(1, frames_merged), 0.18), 0.72, 1.05))
    night_mult = (1.15 if is_night else 0.75) * frame_factor

    # 3) 粗尺度保边色度滤波（1/4 尺度，消除大块紫/绿低频色斑，同时被亮度边缘锁住绝不串色）
    if min(h, w) >= 48:
        cw = max(12, w // 4)
        ch = max(12, h // 4)
        yz_c = cv2.resize(yz, (cw, ch), interpolation=cv2.INTER_AREA)
        cb_c = cv2.resize(cb, (cw, ch), interpolation=cv2.INTER_AREA)
        cr_c = cv2.resize(cr, (cw, ch), interpolation=cv2.INTER_AREA)
        coarse_r = int(np.clip(min(cw, ch) // 28, 3, 9))
        coarse_eps = float(np.clip((sigma_y * 1.8) ** 2 + 1.2e-4, 1.5e-4, 2.5e-3))
        cb_c_dn = _guided_filter_gray(yz_c, cb_c, coarse_r, coarse_eps)
        cr_c_dn = _guided_filter_gray(yz_c, cr_c, coarse_r, coarse_eps)
        # 仅取低频色斑差值并上采样回原尺寸，避免损失细节色块
        cb_low_delta = cv2.resize(cb_c_dn - cb_c, (w, h), interpolation=cv2.INTER_LINEAR)
        cr_low_delta = cv2.resize(cr_c_dn - cr_c, (w, h), interpolation=cv2.INTER_LINEAR)
        coarse_mix = np.clip(shadow_w * (0.55 + 0.45 * flat_w) * min(1.0, 0.88 * night_mult), 0.0, 0.96)
        if protect_color_edges and is_night:
            coarse_mix *= color_edge_w
            # 平坦深暗区出现明显的低频色斑时加强一轮低频修正。
            coarse_mix = np.clip(coarse_mix * (1.20 + 0.30 * shadow_w), 0.0, 1.0)
        cb_stage1 = cb + cb_low_delta * coarse_mix
        cr_stage1 = cr + cr_low_delta * coarse_mix
    else:
        cb_stage1 = cb
        cr_stage1 = cr

    # 4) 细尺度保边色度滤波（消除像素级红绿蓝高频彩点）
    fine_r = int(np.clip(min(h, w) // 160, 2, 6))
    fine_eps = float(np.clip((sigma_y * 1.45) ** 2 + 8.0e-5, 1.0e-4, 1.8e-3))
    cb_fine = _guided_filter_gray(yz, cb_stage1, fine_r, fine_eps)
    cr_fine = _guided_filter_gray(yz, cr_stage1, fine_r, fine_eps)

    # 暗部强压色度噪声，中灰轻压（保肤色和色彩自然），亮部保持原样
    chroma_w = np.clip((0.18 + 0.82 * shadow_w) * (0.45 + 0.55 * flat_w) * min(1.0, 0.94 * night_mult), 0.0, 0.96)
    if protect_color_edges and is_night:
        chroma_w = np.clip(chroma_w * color_edge_w * (1.0 + 0.22 * shadow_w), 0.0, 0.96)
    cb_out = cb_stage1 * (1.0 - chroma_w) + cb_fine * chroma_w
    cr_out = cr_stage1 * (1.0 - chroma_w) + cr_fine * chroma_w

    # 5) 亮度通道保守降噪：仅在低纹理暗部平滑单像素散粒噪声，完整保留边缘与纹理
    luma_r = int(np.clip(min(h, w) // 240, 2, 4))
    luma_eps = float(np.clip((sigma_y * 1.25) ** 2 + 2.5e-5, 4.0e-5, 9.0e-4))
    yz_fine = _guided_filter_gray(yz, yz, luma_r, luma_eps)
    luma_w = np.clip(shadow_w * flat_w * (0.68 if is_night else 0.40) * frame_factor, 0.0, 0.72)
    yz_out = yz * (1.0 - luma_w) + yz_fine * luma_w

    # 6) 精确逆对手变换回 BGR 并还原线性辐照度
    zr_out = yz_out + cr_out
    zb_out = yz_out + cb_out
    zg_out = (yz_out - 0.2126 * zr_out - 0.0722 * zb_out) * (1.0 / 0.7152)

    z_out = np.stack([zb_out, zg_out, zr_out], axis=2)
    if protect_color_edges:
        np.maximum(z_out, 0.0, out=z_out)
    lin_dn = np.maximum(z_out * z_out - offset, 0.0).astype(np.float32)

    sigma_c_after = max(_estimate_mad_sigma(cb_out, dark_mask_bool), _estimate_mad_sigma(cr_out, dark_mask_bool))
    metrics = {
        "linear_sigma_y": round(sigma_y, 5),
        "linear_sigma_chroma_before": round(sigma_c, 5),
        "linear_sigma_chroma_after": round(sigma_c_after, 5),
    }
    return lin_dn, orig_y, metrics


def _plan_virtual_ev_stops(
    lin_bgr: np.ndarray,
    mode: str,
    boost: float,
    algo_version: str = LATEST_ALGO_VERSION,
) -> tuple[list[float], float]:
    """基于物理线性亮度分位自适应规划虚拟曝光序列与动态范围估计。"""
    h, w = lin_bgr.shape[:2]
    step = max(1, min(h, w) // 128)
    sub = lin_bgr[::step, ::step]
    luma = 0.0722 * sub[:, :, 0] + 0.7152 * sub[:, :, 1] + 0.2126 * sub[:, :, 2]

    p10 = float(np.percentile(luma, 10))
    p50 = float(np.percentile(luma, 50))
    p95 = float(np.percentile(luma, 95))
    p99 = float(np.percentile(luma, 99))

    dr_stops = float(np.log2(max(p99, 1e-4) / max(p10, 1e-4)))
    boost_ev = float(np.log2(np.clip(boost, 0.7, 2.0)))

    if mode == "hdr":
        if dr_stops >= 6.5 and p10 < 0.025:
            stops = [-2.0, -0.3, 1.5, 3.1]
        elif p95 > 0.75:
            stops = [-2.2, -0.4, 1.4]
        else:
            stops = [-1.6, 0.0, 1.8]
    elif algo_version == "v1":
        if p50 < 0.018:
            max_lift = 4.3 + boost_ev
        elif p50 < 0.048:
            max_lift = 3.5 + boost_ev
        else:
            max_lift = 2.7 + boost_ev
        max_lift = float(np.clip(max_lift, 2.2, 4.6))
        short_ev = -1.8 if p99 > 0.75 else -1.2
        mid_ev = 0.5 + boost_ev * 0.4
        long1_ev = (mid_ev + max_lift) * 0.54
        stops = [round(short_ev, 2), round(mid_ev, 2), round(long1_ev, 2), round(max_lift, 2)]
    else:
        # v2：控制暗部提亮上限（最高 +4.10 EV，低于 v1 的 +4.6 EV），在保持可比暗墙亮度的同时抑制深暗噪声放大
        if p50 < 0.018:
            max_lift = 3.95 + boost_ev * 0.55
        elif p50 < 0.048:
            max_lift = 3.25 + boost_ev * 0.55
        else:
            max_lift = 2.55 + boost_ev * 0.45
        max_lift = float(np.clip(max_lift, 2.0, 4.10))
        short_ev = -1.8 if p99 > 0.75 else -1.25
        mid_ev = 0.45 + boost_ev * 0.30
        long1_ev = (mid_ev + max_lift) * 0.56
        stops = [round(short_ev, 2), round(mid_ev, 2), round(long1_ev, 2), round(max_lift, 2)]

    return stops, round(dr_stops, 2)


def _denoise_shadows_adaptive(bgr_u8: np.ndarray, strength: float = 1.0) -> np.ndarray:
    """v1 暗部掩码非局部均值降噪（保留用于 v1 基线对照）。"""
    h, w = bgr_u8.shape[:2]
    gray = cv2.cvtColor(bgr_u8, cv2.COLOR_BGR2GRAY).astype(np.float32) * (1.0 / 255.0)
    mask = np.clip((0.44 - gray) / 0.44, 0.0, 1.0)
    mask = cv2.GaussianBlur(mask, (0, 0), sigmaX=2.5)
    if float(mask.max()) < 0.05:
        return bgr_u8

    scale = 0.5 if max(h, w) > 1500 else 1.0
    if scale < 1.0:
        small = cv2.resize(bgr_u8, (max(8, int(w * scale)), max(8, int(h * scale))), interpolation=cv2.INTER_AREA)
        h_luma = max(3.0, 5.5 * strength)
        h_color = max(5.0, 10.5 * strength)
        dn_small = cv2.fastNlMeansDenoisingColored(small, None, h_luma, h_color, 5, 13)
        dn_full = cv2.resize(dn_small, (w, h), interpolation=cv2.INTER_CUBIC)
        dn_full = cv2.bilateralFilter(dn_full, d=5, sigmaColor=22 * strength, sigmaSpace=5)
    else:
        dn_full = cv2.fastNlMeansDenoisingColored(
            bgr_u8, None, max(3.0, 5.0 * strength), max(5.0, 9.0 * strength), 5, 13
        )

    m3 = mask[:, :, None] * 0.85
    blended = bgr_u8.astype(np.float32) * (1.0 - m3) + dn_full.astype(np.float32) * m3
    return np.clip(blended + 0.5, 0, 255).astype(np.uint8)


def _polish_contrast_and_detail(bgr_u8: np.ndarray, is_night: bool) -> np.ndarray:
    """v1 温和 YCrCb CLAHE 微反差 + 边缘门控亮度锐化（保留用于 v1 对照）。"""
    ycrcb = cv2.cvtColor(bgr_u8, cv2.COLOR_BGR2YCrCb)
    y = ycrcb[:, :, 0]

    clahe = cv2.createCLAHE(clipLimit=1.45 if is_night else 1.65, tileGridSize=(8, 8))
    y_clahe = clahe.apply(y)
    y_mix = cv2.addWeighted(y, 0.78, y_clahe, 0.22, 0)

    lut = np.arange(256, dtype=np.float32) / 255.0
    s_curve = lut * lut * (3.0 - 2.0 * lut)
    amt = 0.14 if is_night else 0.16
    lut_u8 = np.clip((lut + (s_curve - lut) * amt) * 255.0 + 0.5, 0, 255).astype(np.uint8)
    y_mix = cv2.LUT(y_mix, lut_u8)

    y_f = y_mix.astype(np.float32)
    blur = cv2.GaussianBlur(y_f, (0, 0), sigmaX=1.1)
    diff = y_f - blur
    bright_gate = np.clip((y_f - 28.0) / 45.0, 0.0, 1.0)
    edge_gate = np.where(np.abs(diff) > 2.5, 1.0, 0.0)
    y_sharp = np.clip(y_f + np.clip(diff * 0.42, -16.0, 16.0) * bright_gate * edge_gate, 0, 255).astype(np.uint8)

    ycrcb[:, :, 0] = y_sharp
    return cv2.cvtColor(ycrcb, cv2.COLOR_YCrCb2BGR)


def _polish_v2_float32(
    fused_f32: np.ndarray,
    orig_y_lin: np.ndarray,
    *,
    is_night: bool,
) -> np.ndarray:
    """v2 全 float32 收尾：温和微反差 + 原始线性信噪比门控边缘锐化，最后单次量化为 uint8 BGR。"""
    # 柔和黑位锚定：仅当画面整体中灰偏亮（p50 > 0.34）时轻度去灰雾，绝不压黑极暗室墙面
    y_fused = 0.0722 * fused_f32[:, :, 0] + 0.7152 * fused_f32[:, :, 1] + 0.2126 * fused_f32[:, :, 2]
    p01 = float(np.percentile(y_fused, 0.8))
    p50 = float(np.percentile(y_fused, 50.0))
    black_toe = (
        float(np.clip(min(p01 * 0.40, max(0.0, (p50 - p01 - 0.12) * 0.30)), 0.0, 0.05))
        if p50 > 0.34
        else 0.0
    )
    if black_toe > 1e-4:
        fused_f32 = np.clip((fused_f32 - black_toe) / max(1.0 - black_toe, 0.5), 0.0, 1.0)

    # 轻度亮部归一化防截断
    p_hi = float(np.percentile(fused_f32, 99.8))
    if p_hi > 1.02:
        fused_f32 = fused_f32 / min(p_hi, 1.22)
    fused_f32 = np.clip(fused_f32, 0.0, 1.0)

    # 在亮度平面做温和微反差（保持 RGB 比例不变，不漂移色相）
    y0 = 0.0722 * fused_f32[:, :, 0] + 0.7152 * fused_f32[:, :, 1] + 0.2126 * fused_f32[:, :, 2]
    y_u8 = np.clip(y0 * 255.0 + 0.5, 0, 255).astype(np.uint8)
    clahe = cv2.createCLAHE(clipLimit=1.22 if is_night else 1.45, tileGridSize=(8, 8))
    y_clahe = clahe.apply(y_u8).astype(np.float32) * (1.0 / 255.0)
    clahe_mix = 0.14 if is_night else 0.18
    y_adj = y0 * (1.0 - clahe_mix) + y_clahe * clahe_mix

    # 轻度 S 曲线增强通透感
    s_amt = 0.10 if is_night else 0.14
    s_val = y_adj * y_adj * (3.0 - 2.0 * y_adj)
    y_adj = y_adj + (s_val - y_adj) * s_amt

    # 原始线性信噪比门控 USM：仅对原始信噪比足够且梯度清晰的边缘提锐，深暗平墙 0 锐化
    blur = cv2.GaussianBlur(y_adj, (0, 0), sigmaX=1.05)
    diff = y_adj - blur
    snr_gate = np.clip((orig_y_lin - 0.018) / 0.055, 0.0, 1.0)
    edge_gate = np.clip((np.abs(diff) - 0.012) / 0.018, 0.0, 1.0)
    usm_gain = 0.32 if is_night else 0.38
    y_final = np.clip(y_adj + np.clip(diff * usm_gain, -0.055, 0.055) * snr_gate * edge_gate, 0.0, 1.0)

    # 按统一亮度比例回写 BGR（绝不放大色度噪点）
    ratio = np.where(y0 > 1e-4, y_final / np.maximum(y0, 1e-4), 1.0)
    ratio = np.clip(ratio, 0.65, 1.45)
    out_f32 = np.clip(fused_f32 * ratio[:, :, None], 0.0, 1.0)
    return np.clip(out_f32 * 255.0 + 0.5, 0, 255).astype(np.uint8)


def enhance_linear_night_or_hdr(
    raw_bytes: bytes,
    *,
    mode: str = "night",
    max_val: float = 2.0,
    frames_merged: int = 1,
    boost: float = 1.0,
    algo_version: str = LATEST_ALGO_VERSION,
    return_stages: bool = False,
) -> RawNightResult:
    """端云协同 16-bit 线性 RAW 夜景 / HDR 主入口（支持 v1 基线和 v2、v3 线性降噪）。"""
    t0 = time.perf_counter()
    requested = str(algo_version).strip().lower()
    ver = requested if requested in SUPPORTED_ALGO_VERSIONS else LATEST_ALGO_VERSION
    lin_bgr, bit_depth = _decode_linear_radiance(raw_bytes, max_val=max_val)
    h, w = lin_bgr.shape[:2]
    is_night = mode != "hdr"

    # 统计输入截断比例（用于追踪 max_val=2.0 是否存在大面积截断）
    clip_ratio = float(np.mean(np.max(lin_bgr, axis=2) >= max_val * 0.995))

    if ver == "v1":
        ev_stops, dr_stops = _plan_virtual_ev_stops(lin_bgr, mode=mode, boost=boost, algo_version="v1")
        exposures = [_linear_to_srgb_u8(lin_bgr * float(2.0 ** ev)) for ev in ev_stops]
        merge_mertens = cv2.createMergeMertens(
            contrast_weight=0.95,
            saturation_weight=0.95,
            exposure_weight=1.35,
        )
        fused_f32 = merge_mertens.process(exposures)
        p_hi = float(np.percentile(fused_f32, 99.8))
        if p_hi > 1.02:
            fused_f32 = fused_f32 / min(p_hi, 1.25)
        fused_u8 = np.clip(fused_f32 * 255.0 + 0.5, 0, 255).astype(np.uint8)

        dn_strength = (1.15 if is_night else 0.75) / float(np.sqrt(max(1, frames_merged)))
        denoised = _denoise_shadows_adaptive(fused_u8, strength=dn_strength)
        polished = _polish_contrast_and_detail(denoised, is_night=is_night)

        stages = {}
        if return_stages:
            stages = {"mapped": fused_u8, "denoised": denoised, "final": polished}
        elapsed_ms = int((time.perf_counter() - t0) * 1000)
        notes = [
            f"{bit_depth}-bit 线性域输入（端侧合并 {frames_merged} 帧 · v1）",
            f"Mertens {len(ev_stops)} 档拉普拉斯金字塔融合 {ev_stops}",
            f"暗部掩码 NLM 降噪（强度 {dn_strength:.2f}）+ 边缘门控微反差",
        ]
        return RawNightResult(
            bgr=polished,
            width=w,
            height=h,
            bit_depth=bit_depth,
            ev_stops=ev_stops,
            dynamic_range_stops=dr_stops,
            duration_ms=elapsed_ms,
            provider=f"opencv-mertens-nlm-raw{bit_depth}-v1",
            notes=notes,
            algo_version="v1",
            metrics={"input_clip_ratio": round(clip_ratio, 5)},
            debug_stages=stages,
        )

    # ===== v2：先线性域多尺度降彩噪与暗部保守抑噪 → 统一亮度滚降 + 克制 Mertens 融合 → float32 精修 =====
    lin_dn, orig_y_lin, dn_metrics = _denoise_linear_v2(
        lin_bgr,
        is_night=is_night,
        frames_merged=max(1, int(frames_merged)),
        protect_color_edges=ver == "v3",
    )
    ev_stops, dr_stops = _plan_virtual_ev_stops(lin_dn, mode=mode, boost=boost, algo_version="v2")

    # 生成浮点虚拟曝光（统一亮度滚降防偏色），仅在传给 OpenCV MergeMertens 时提供清洁 8-bit 序列
    exposures_u8 = [
        np.clip(_linear_to_srgb_luma_rolloff_f32(lin_dn * float(2.0 ** ev)) * 255.0 + 0.5, 0, 255).astype(np.uint8)
        for ev in ev_stops
    ]
    # 关键改进：saturation_weight 从 0.95 降至 0.30，杜绝融合权重偏爱残余暗部彩噪局部
    merge_mertens = cv2.createMergeMertens(
        contrast_weight=0.90,
        saturation_weight=0.30 if is_night else 0.55,
        exposure_weight=1.40,
    )
    fused_f32 = merge_mertens.process(exposures_u8).astype(np.float32)

    polished = _polish_v2_float32(fused_f32, orig_y_lin, is_night=is_night)

    stages = {}
    if return_stages:
        stages = {
            "denoised_0ev": np.clip(_linear_to_srgb_luma_rolloff_f32(lin_dn) * 255.0 + 0.5, 0, 255).astype(np.uint8),
            "mapped": np.clip(fused_f32 * 255.0 + 0.5, 0, 255).astype(np.uint8),
            "final": polished,
        }

    elapsed_ms = int((time.perf_counter() - t0) * 1000)
    dn_metrics["input_clip_ratio"] = round(clip_ratio, 5)
    notes = [
        f"{bit_depth}-bit 线性域输入（端侧合并 {frames_merged} 帧 · {ver}）",
        "线性 Anscombe 多尺度保边色度降噪（先于色调映射）",
        f"统一亮度高光滚降 + Mertens {len(ev_stops)} 档融合 {ev_stops}",
        "原始信噪比门控微反差与边缘锐化（单次量化）",
    ]
    logger.info(
        "raw_night %s 完成 mode=%s size=%dx%d bits=%d frames=%d dr=%.1fEV evs=%s clip=%.4f "
        "c_noise=%.4f->%.4f ms=%d",
        ver,
        mode,
        w,
        h,
        bit_depth,
        frames_merged,
        dr_stops,
        ev_stops,
        clip_ratio,
        dn_metrics["linear_sigma_chroma_before"],
        dn_metrics["linear_sigma_chroma_after"],
        elapsed_ms,
    )
    return RawNightResult(
        bgr=polished,
        width=w,
        height=h,
        bit_depth=bit_depth,
        ev_stops=ev_stops,
        dynamic_range_stops=dr_stops,
        duration_ms=elapsed_ms,
        provider=f"opencv-raw{bit_depth}-{ver}",
        notes=notes,
        algo_version=ver,
        metrics=dn_metrics,
        debug_stages=stages,
    )
