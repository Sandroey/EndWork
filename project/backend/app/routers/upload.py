"""上传路由 — 图片上传 / 缩略图生成

Android 端拍照后必须先走这里拿到服务端 URL，再把 URL 写进 posts.image_url。
历史实现直接把 content://media/... 存进数据库，导致跨设备看不到图。
"""
from __future__ import annotations

import logging

from fastapi import APIRouter, Depends, File, HTTPException, UploadFile
from starlette.concurrency import run_in_threadpool

from app.auth import get_current_user
from app.config import MAX_UPLOAD_MB
from app.models import User
from app.services.images import CONTENT_TYPES, ImageRejected, save_bytes

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/upload", tags=["upload"])

MAX_BYTES = MAX_UPLOAD_MB * 1024 * 1024


@router.post("")
async def upload_image(
    file: UploadFile = File(...),
    user: User = Depends(get_current_user),
):
    """上传一张图片，返回 { url, thumbnail_url, width, height }。

    · 只接受图片类型；· 限制体积；· 服务端统一转 JPEG 并生成缩略图；
    · EXIF 方向在服务端烘进像素，避免网页端看到躺着的图。
    """
    if file.content_type and file.content_type.lower() not in CONTENT_TYPES:
        raise HTTPException(415, f"仅支持图片格式，收到 {file.content_type}")

    raw = await file.read(MAX_BYTES + 1)
    if len(raw) > MAX_BYTES:
        raise HTTPException(413, f"图片超过 {MAX_UPLOAD_MB}MB 限制")
    if not raw:
        raise HTTPException(400, "空文件")

    try:
        # 解码 + 两次 JPEG 编码是 CPU 密集的同步操作（20MB 图 0.3~2s）。
        # 直接在 async 路由里跑会独占事件循环，期间所有请求排队；
        # 丢进线程池，读文件的 await 仍不阻塞。
        stored = await run_in_threadpool(save_bytes, raw)
    except ImageRejected as exc:
        raise HTTPException(400, str(exc)) from exc
    except Exception as exc:  # 兜底，避免 500 泄露堆栈给客户端
        logger.exception("图片落盘失败 user=%s", user.id)
        raise HTTPException(500, "图片处理失败，请稍后重试") from exc

    logger.info("上传成功 user=%s size=%s url=%s", user.id, len(raw), stored.url)
    return stored.as_dict()