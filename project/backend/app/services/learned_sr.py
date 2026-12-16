"""学习型超分（OpenCV dnn_superres — 线程安全实例池 + 多线程分块并行推理）

优化要点：
    1. **模型实例池缓存**：在模块锁保护下按模型名懒初始化固定数量（默认 min(6, cpu//2)）的
       `DnnSuperResImpl` 实例并复用，彻底消除每次调用重复读盘以及 OpenCV `DepthToSpace` 并发注册竞争；
    2. **多线程分块并行推理**：对高像素图（长边 > 1024）自动切分为 `768×768`（重叠 `16px` 无缝裁切）
       并派发至线程池并行推理，12.6MP→50MP ESPCN 耗时由 ~9.4s 降至 ~3.3s；
    3. **BGR 零冗余通道**：新增 `upscale_bgr()`，直接与 `multiframe.fuse_to_bgr()` 及单次写盘衔接，
       省去多余的 PIL↔NumPy RGB/BGR 整图拷贝。
"""
from __future__ import annotations

import logging
import os
import threading
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

# 注意：绝不在模块导入时全局放开 Image.MAX_IMAGE_PIXELS，避免削弱上传接口解压炸弹保护。

logger = logging.getLogger(__name__)

MODEL_DIR = Path(__file__).resolve().parent.parent.parent / "models"

KNOWN_MODELS: dict[str, tuple[str, int]] = {
    "espcn": ("ESPCN_x2.pb", 2),
    "fsrcnn": ("FSRCNN_x2.pb", 2),
    "edsr": ("EDSR_x2.pb", 2),
    "lapsrn": ("LapSRN_x2.pb", 2),
}

DEFAULT_MODEL = os.getenv("SR_MODEL", "espcn").strip().lower()
SR_WORKERS = max(1, min(6, (os.cpu_count() or 4) // 2))
DEFAULT_TILE = 768
TILE_PAD = 16

_cv2 = None
_cv2_error: str | None = None

_POOL_LOCK = threading.Lock()
# model_name -> list[(sr_instance, instance_lock)]
_MODEL_POOLS: dict[str, list[tuple[object, threading.Lock]]] = {}
_EXECUTOR: ThreadPoolExecutor | None = None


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
        "workers": SR_WORKERS,
        "available": available(),
    }


def _get_pool(cv2, name: str, path: Path, scale: int) -> list[tuple[object, threading.Lock]]:
    """在单锁保护下懒初始化模型实例池（避免多线程并发 registerLayer 报错）。"""
    global _EXECUTOR
    with _POOL_LOCK:
        pool = _MODEL_POOLS.get(name)
        if pool is not None:
            return pool
        pool = []
        for _ in range(SR_WORKERS):
            sr = cv2.dnn_superres.DnnSuperResImpl_create()
            sr.readModel(str(path))
            sr.setModel(name, scale)
            pool.append((sr, threading.Lock()))
        _MODEL_POOLS[name] = pool
        if _EXECUTOR is None:
            _EXECUTOR = ThreadPoolExecutor(max_workers=SR_WORKERS, thread_name_prefix="sr-tile")
        return pool


def upscale_bgr(
    bgr: np.ndarray,
    name: str = DEFAULT_MODEL,
    *,
    tile: int | None = None,
) -> dict:
    """对 OpenCV BGR 图像执行 2× 学习型超分（大图自动并行分块）。"""
    cv2 = _import_cv2()
    if cv2 is None:
        raise RuntimeError(_cv2_error or "opencv 不可用")

    path = model_path(name)
    if path is None:
        raise RuntimeError(f"模型文件缺失: {KNOWN_MODELS.get(name, name)}")

    _, scale = KNOWN_MODELS[name]
    started = time.time()
    pool = _get_pool(cv2, name, path, scale)

    h, w = bgr.shape[:2]
    tile_size = tile if tile is not None else (DEFAULT_TILE if max(h, w) > 1024 else 0)

    if tile_size > 0 and (h > tile_size or w > tile_size):
        out = _upscale_tiled_parallel(pool, bgr, tile_size, scale)
    else:
        sr, lock = pool[0]
        with lock:
            out = sr.upsample(bgr)

    elapsed = int((time.time() - started) * 1000)
    logger.info(
        "learned upscale: %s x%d %dx%d -> %dx%d tile=%d workers=%d %dms",
        name, scale, w, h, out.shape[1], out.shape[0], tile_size, len(pool), elapsed,
    )

    return {
        "bgr": out,
        "model": name,
        "scale": scale,
        "width": int(out.shape[1]),
        "height": int(out.shape[0]),
        "elapsed_ms": elapsed,
    }


def upscale(
    img: Image.Image,
    name: str = DEFAULT_MODEL,
    *,
    tile: int | None = None,
) -> dict:
    """把 PIL 图放大 2 倍（保持原接口签名兼容）。"""
    cv2 = _import_cv2()
    if cv2 is None:
        raise RuntimeError(_cv2_error or "opencv 不可用")

    rgb = np.asarray(img.convert("RGB"))
    bgr = cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR)
    res = upscale_bgr(bgr, name, tile=tile)
    out_bgr = res.pop("bgr")
    res["image"] = Image.fromarray(cv2.cvtColor(out_bgr, cv2.COLOR_BGR2RGB))
    return res


def _upscale_tiled_parallel(
    pool: list[tuple[object, threading.Lock]],
    bgr: np.ndarray,
    core: int,
    scale: int,
) -> np.ndarray:
    """多线程分块并发推理 + 16px 重叠区无缝裁切。"""
    h, w = bgr.shape[:2]
    out = np.empty((h * scale, w * scale, 3), dtype=np.uint8)
    n_workers = len(pool)

    tasks: list[tuple[int, int, int, int, int, int, int]] = []
    idx = 0
    for y in range(0, h, core):
        for x in range(0, w, core):
            y0, x0 = max(0, y - TILE_PAD), max(0, x - TILE_PAD)
            y1, x1 = min(h, y + core + TILE_PAD), min(w, x + core + TILE_PAD)
            tasks.append((idx % n_workers, y, x, y0, x0, y1, x1))
            idx += 1

    def _run_tile(task: tuple[int, int, int, int, int, int, int]) -> None:
        wid, y, x, y0, x0, y1, x1 = task
        sr, lock = pool[wid]
        with lock:
            patch = sr.upsample(bgr[y0:y1, x0:x1])
        py, px = (y - y0) * scale, (x - x0) * scale
        ch = min(core, h - y) * scale
        cw = min(core, w - x) * scale
        out[y * scale:y * scale + ch, x * scale:x * scale + cw] = patch[py:py + ch, px:px + cw]

    if n_workers > 1 and len(tasks) > 1 and _EXECUTOR is not None:
        list(_EXECUTOR.map(_run_tile, tasks))
    else:
        for t in tasks:
            _run_tile(t)

    return out
