"""图像处理工具 — EXIF 纠正、缩略图、规格校验（服务端 Pillow 实现）"""
from __future__ import annotations

import io
import uuid
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageOps, UnidentifiedImageError

from app.config import (
    FULL_LONG_EDGE,
    MAX_UPLOAD_PIXELS,
    PUBLIC_BASE_URL,
    THUMB_LONG_EDGE,
    UPLOAD_DIR,
)

# 允许的输入格式 -> 统一输出为 JPEG
ALLOWED_FORMATS = {"JPEG", "PNG", "WEBP", "MPO", "BMP", "HEIF", "HEIC"}
CONTENT_TYPES = {
    "image/jpeg",
    "image/jpg",
    "image/png",
    "image/webp",
    "image/heic",
    "image/heif",
}


class ImageRejected(ValueError):
    """图片不合法（格式/尺寸/损坏），由调用方转成 4xx。"""


@dataclass(frozen=True)
class StoredImage:
    url: str
    thumbnail_url: str
    width: int
    height: int
    size_bytes: int

    def as_dict(self) -> dict:
        return {
            "url": self.url,
            "thumbnail_url": self.thumbnail_url,
            "width": self.width,
            "height": self.height,
            "size_bytes": self.size_bytes,
        }


def _public_url(filename: str) -> str:
    path = f"/static/uploads/{filename}"
    return f"{PUBLIC_BASE_URL}{path}" if PUBLIC_BASE_URL else path


def load_image(raw: bytes, *, allow_huge: bool = False) -> Image.Image:
    """把上传的字节解成 RGB 图像（自动修正 EXIF 方向）。

    Android 端拍照后 EXIF 里通常带 Orientation=6/8，如果不在这里烘进像素，
    网页端看到的图会是"躺着的"。这一步必须在生成缩略图之前完成。

    [allow_huge] 只给"服务端自己生成的大图"用（如 200MP 超分成品）：
    它会临时放开 PIL 的解压炸弹阈值并在函数返回前恢复。
    以前这个阈值是在 learned_sr 模块导入时**全局**关掉的，
    等于上传接口也一起失去保护 —— 20MB 的 30000×30000 PNG 能直接吃掉 2.7GB。
    """
    if not raw:
        raise ImageRejected("空文件")

    previous_limit = Image.MAX_IMAGE_PIXELS
    if allow_huge:
        Image.MAX_IMAGE_PIXELS = None
    try:
        try:
            img = Image.open(io.BytesIO(raw))
            if not allow_huge and img.width * img.height > MAX_UPLOAD_PIXELS:
                raise ImageRejected(
                    f"图片像素过多（{img.width}×{img.height}，"
                    f"上限 {MAX_UPLOAD_PIXELS // 1_000_000}MP），请压缩后再上传"
                )
            img.load()
        except ImageRejected:
            raise
        except Image.DecompressionBombError as exc:
            raise ImageRejected("图片像素超出安全上限，请压缩后再上传") from exc
        except (UnidentifiedImageError, OSError) as exc:
            raise ImageRejected("无法解析图片，可能已损坏或不是图片") from exc
    finally:
        Image.MAX_IMAGE_PIXELS = previous_limit

    if img.format not in ALLOWED_FORMATS:
        raise ImageRejected(f"不支持的图片格式: {img.format}")

    # 逐帧解多帧图（GIF/多帧 HEIC）只取第一帧，避免异常
    if getattr(img, "n_frames", 1) > 1:
        img.seek(0)

    img = ImageOps.exif_transpose(img)
    if img.mode not in ("RGB", "L"):
        img = img.convert("RGB")
    if img.mode == "L":
        img = img.convert("RGB")
    return img


def _fit(img: Image.Image, long_edge: int) -> Image.Image:
    """等比缩放到长边不超过 long_edge；本来就小则原样返回。"""
    w, h = img.size
    longest = max(w, h)
    if longest <= long_edge:
        return img.copy()
    scale = long_edge / float(longest)
    return img.resize(
        (max(1, round(w * scale)), max(1, round(h * scale))),
        Image.LANCZOS,
    )


def store_image(img: Image.Image, long_edge: int | None = None) -> StoredImage:
    """落盘原图 + 缩略图，返回可访问 URL。"""
    stem = uuid.uuid4().hex
    full_name = f"{stem}.jpg"
    thumb_name = f"{stem}_t.jpg"

    # long_edge 显式传入时以它为准；<=0 表示不缩放（多帧超分要保留 50MP 原始尺寸）
    edge = FULL_LONG_EDGE if long_edge is None else long_edge
    full = img.copy() if edge <= 0 else _fit(img, edge)
    thumb = _fit(img, THUMB_LONG_EDGE)

    full_path = UPLOAD_DIR / full_name
    thumb_path = UPLOAD_DIR / thumb_name

    full.save(full_path, "JPEG", quality=92, optimize=True, progressive=True)
    thumb.save(thumb_path, "JPEG", quality=85, optimize=True)

    return StoredImage(
        url=_public_url(full_name),
        thumbnail_url=_public_url(thumb_name),
        # 返回【实际落盘】的尺寸，不是入参尺寸 —— 两者被 _fit 缩小后会不一致
        width=full.width,
        height=full.height,
        size_bytes=full_path.stat().st_size,
    )


def store_bgr_fast(bgr, quality: int = 92) -> StoredImage:
    """高像素超分成片直写盘（单次 libjpeg-turbo SIMD 编码 + INTER_AREA 缩略图）。

    彻底消除原先 200MP 落盘时的「JPEG 编码 → 604MB 解码 → 604MB 拷贝 → 再次渐进重编」双重画质损耗与 ~25s 延迟。
    """
    import cv2  # noqa: PLC0415

    h, w = bgr.shape[:2]
    stem = uuid.uuid4().hex
    full_name = f"{stem}.jpg"
    thumb_name = f"{stem}_t.jpg"
    full_path = UPLOAD_DIR / full_name
    thumb_path = UPLOAD_DIR / thumb_name

    # 直接编码写盘（避免 Windows 中文路径 cv2.imwrite 限制，先 imencode 再 write_bytes）
    ok_full, buf_full = cv2.imencode(".jpg", bgr, [int(cv2.IMWRITE_JPEG_QUALITY), int(quality)])
    if not ok_full:
        raise ImageRejected("高像素成片编码失败")
    full_path.write_bytes(buf_full.tobytes())

    longest = max(w, h)
    if longest > THUMB_LONG_EDGE:
        scale = THUMB_LONG_EDGE / float(longest)
        tw, th = max(1, round(w * scale)), max(1, round(h * scale))
        thumb_bgr = cv2.resize(bgr, (tw, th), interpolation=cv2.INTER_AREA)
    else:
        thumb_bgr = bgr
    ok_thumb, buf_thumb = cv2.imencode(".jpg", thumb_bgr, [int(cv2.IMWRITE_JPEG_QUALITY), 85])
    if ok_thumb:
        thumb_path.write_bytes(buf_thumb.tobytes())
    else:
        thumb_path.write_bytes(buf_full.tobytes())

    return StoredImage(
        url=_public_url(full_name),
        thumbnail_url=_public_url(thumb_name),
        width=int(w),
        height=int(h),
        size_bytes=full_path.stat().st_size,
    )


def save_bytes(
    raw: bytes,
    long_edge: int | None = None,
    *,
    allow_huge: bool = False,
) -> StoredImage:
    """一步到位：字节 -> 校验 -> 纠正方向 -> 落盘。

    [allow_huge] 仅供服务端自己生成的大图（超分成品）使用，见 [load_image]。
    """
    return store_image(load_image(raw, allow_huge=allow_huge), long_edge=long_edge)


def remove_stored(url: str) -> None:
    """删除某条已存图片（软删除或清理孤儿文件时用）。失败静默。"""
    if not url:
        return
    name = Path(url).name
    target = UPLOAD_DIR / name
    try:
        if target.is_file() and target.parent.resolve() == UPLOAD_DIR.resolve():
            target.unlink()
    except OSError:
        pass