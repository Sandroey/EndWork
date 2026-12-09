"""学习型超分（OpenCV dnn_superres）

为什么用 OpenCV dnn_superres 而不是 PyTorch：
    · 只需要 opencv-contrib（约 50MB），PyTorch 要 2GB+
    · 模型体积小：ESPCN 84KB / FSRCNN 38KB / EDSR 只有几 MB
    · CPU 上够快：实测 ESPCN 在 1.8MP→7.1MP 上 0.69s（约 10 MP/s），
      12.6MP→50MP 约 5 秒

放在哪：
    服务端。端侧只用 TensorFlow Lite 那一档才划算（几 MB 的 ESPCN 可以试试），
    50MP 输出本身也不适合在手机上做。

模型来源（放进 backend/models/）：
    ESPCN_x2.pb    fannymonori/TF-ESPCN 的 export 目录
    FSRCNN_x2.pb   Saafke/FSRCNN_Tensorflow 的 models 目录
    EDSR_x2.pb（可选，更慢更锐）  Saafke/EDSR_Tensorflow 的 models 目录

注意：这些是 TensorFlow 冻结图（.pb），OpenCV 5.x 已经移除了 TF 导入器，
      必须锁 opencv-contrib-python-headless 4.x。
"""
from __future__ import annotations

import logging
import os
import time
from pathlib import Path

import numpy as np
from PIL import Image

# 注意：200MP 输出（约 201MP = 12288x16384）远超 PIL 默认的 ~89MP 解压炸弹阈值，
# 但**不能在这里全局放开** —— 模块在启动时就会被导入，全局设置会把上传接口
# 的解压炸弹保护一起关掉（20MB 的 30000² PNG 能吃掉 2.7GB）。
# 需要处理大图时走 images.load_image(raw, allow_huge=True)，作用域限定在单次调用。

logger = logging.getLogger(__name__)

MODEL_DIR = Path(__file__).resolve().parent.parent.parent / "models"

# 名称 -> (文件名, 倍率)
KNOWN_MODELS: dict[str, tuple[str, int]] = {
    "espcn": ("ESPCN_x2.pb", 2),
    "fsrcnn": ("FSRCNN_x2.pb", 2),
    "edsr": ("EDSR_x2.pb", 2),
    "lapsrn": ("LapSRN_x2.pb", 2),
}

DEFAULT_MODEL = os.getenv("SR_MODEL", "espcn").strip().lower()

_cv2 = None
_cv2_error: str | None = None


def _import_cv2():
    """惰性导入。缺依赖时不要让整个后端启动失败 —— 只是这次降级为经典放大。"""
    global _cv2, _cv2_error
    if _cv2 is not None or _cv2_error is not None:
        return _cv2
    try:
        import cv2  # noqa: PLC0415
        if not hasattr(cv2, "dnn_superres"):
            _cv2_error = "当前 opencv 不含 dnn_superres（需要 opencv-contrib）"
            return None
        _cv2 = cv2
        return cv2
    except Exception as exc:  # noqa: BLE001
        _cv2_error = f"opencv 不可用: {exc}"
        logger.warning("学习型超分不可用：%s", _cv2_error)
        return None


def model_path(name: str = DEFAULT_MODEL) -> Path | None:
    entry = KNOWN_MODELS.get(name)
    if entry is None:
        return None
    p = MODEL_DIR / entry[0]
    return p if p.is_file() else None


def available(name: str = DEFAULT_MODEL) -> bool:
    return _import_cv2() is not None and model_path(name) is not None


def status() -> dict:
    """给 /healthz 或前端展示用的状态。"""
    cv2 = _import_cv2()
    models = {k: (MODEL_DIR / v[0]).is_file() for k, v in KNOWN_MODELS.items()}
    return {
        "opencv": getattr(cv2, "__version__", None),
        "opencv_error": _cv2_error,
        "models": models,
        "default": DEFAULT_MODEL,
        "available": available(),
    }


def upscale(
    img: Image.Image,
    name: str = DEFAULT_MODEL,
    *,
    tile: int | None = None,
) -> dict:
    """把 PIL 图放大 2 倍。

    模型缺失/依赖缺失时**抛异常**，由调用方决定是否退回经典放大 ——
    静默降级会让人误以为用了网络，实验数据就不可信了。

    Returns: dict(image, model, scale, elapsed_ms, width, height)
    """
    cv2 = _import_cv2()
    if cv2 is None:
        raise RuntimeError(_cv2_error or "opencv 不可用")

    path = model_path(name)
    if path is None:
        raise RuntimeError(f"模型文件缺失: {KNOWN_MODELS.get(name, name)}")

    _, scale = KNOWN_MODELS[name]
    started = time.time()

    sr = cv2.dnn_superres.DnnSuperResImpl_create()
    sr.readModel(str(path))
    sr.setModel(name, scale)

    rgb = np.asarray(img.convert("RGB"))
    bgr = cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR)

    if tile and (bgr.shape[0] > tile or bgr.shape[1] > tile):
        out = _upscale_tiled(cv2, sr, bgr, tile + 32, tile)
    else:
        out = sr.upsample(bgr)

    result = Image.fromarray(cv2.cvtColor(out, cv2.COLOR_BGR2RGB))
    elapsed = int((time.time() - started) * 1000)
    logger.info(
        "learned upscale: %s x%d %dx%d -> %dx%d %dms",
        name, scale, img.width, img.height, result.width, result.height, elapsed)

    return {
        "image": result,
        "model": name,
        "scale": scale,
        "width": result.width,
        "height": result.height,
        "elapsed_ms": elapsed,
    }


def _upscale_tiled(cv2, sr, bgr: np.ndarray, step: int, core: int) -> np.ndarray:
    """分块推理。块与块之间留 overlap，再裁掉重叠区，避免拼接缝。

    内存受限时才需要；ESPCN 在 12.6MP 上一次跑完只要几秒，可不用分块。
    """
    h, w = bgr.shape[:2]
    scale = 2
    out = np.zeros((h * scale, w * scale, 3), dtype=np.uint8)

    for y in range(0, h, core):
        for x in range(0, w, core):
            y0, x0 = max(0, y - 16), max(0, x - 16)
            y1, x1 = min(h, y + core + 16), min(w, x + core + 16)
            patch = sr.upsample(bgr[y0:y1, x0:x1])
            py, px = (y - y0) * scale, (x - x0) * scale
            ch = min(core, h - y) * scale
            cw = min(core, w - x) * scale
            out[y * scale:y * scale + ch, x * scale:x * scale + cw] = \
                patch[py:py + ch, px:px + cw]
    return out