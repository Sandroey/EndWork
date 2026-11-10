"""图像处理工具 — EXIF 纠正、缩略图、规格校验（服务端 Pillow 实现）"""
from __future__ import annotations

import io
import uuid
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageOps, UnidentifiedImageError

from app.config import (
    FULL_LONG_EDGE,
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


def load_image(raw: bytes) -> Image.Image:
    """把上传的字节解成 RGB 图像（自动修正 EXIF 方向）。

    Android 端拍照后 EXIF 里通常带 Orientation=6/8，如果不在这里烘进像素，
    网页端看到的图会是"躺着的"。这一步必须在生成缩略图之前完成。
    """
    if not raw:
        raise ImageRejected("空文件")
    try:
        img = Image.open(io.BytesIO(raw))
        img.load()
    except (UnidentifiedImageError, OSError) as exc:
        raise ImageRejected("无法解析图片，可能已损坏或不是图片") from exc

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


def store_image(img: Image.Image) -> StoredImage:
    """落盘原图 + 缩略图，返回可访问 URL。"""
    stem = uuid.uuid4().hex
    full_name = f"{stem}.jpg"
    thumb_name = f"{stem}_t.jpg"

    full = _fit(img, FULL_LONG_EDGE)
    thumb = _fit(img, THUMB_LONG_EDGE)

    full_path = UPLOAD_DIR / full_name
    thumb_path = UPLOAD_DIR / thumb_name

    full.save(full_path, "JPEG", quality=92, optimize=True, progressive=True)
    thumb.save(thumb_path, "JPEG", quality=85, optimize=True)

    return StoredImage(
        url=_public_url(full_name),
        thumbnail_url=_public_url(thumb_name),
        width=img.width,
        height=img.height,
        size_bytes=full_path.stat().st_size,
    )


def save_bytes(raw: bytes) -> StoredImage:
    """一步到位：字节 -> 校验 -> 纠正方向 -> 落盘。"""
    return store_image(load_image(raw))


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