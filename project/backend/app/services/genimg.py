"""火山方舟按量付费 · Seedream 5.5 —— 统一生图与修图客户端

接口地址：
    POST {ARK_PLAN_BASE}/images/generations（默认 https://ark.cn-beijing.volces.com/api/v3/images/generations）
    模型 ID：doubao-seedream-5-5-261028（生图 / 图生图修图统一使用）
    请求体：model / prompt / size / response_format=url / output_format / watermark
            image（参考图：单张传字符串、多张传数组；只要带图就自动走图生图）
            background / layer_decomposition / optimize_prompt_options

和 llm.py 一样的原则：调用失败抛异常交给路由层转成 4xx/5xx，
不静默返回假图。
"""
from __future__ import annotations

import base64
import logging
import time
from pathlib import Path

import requests

from app.config import (
    ARK_API_KEY,
    ARK_ENABLED,
    ARK_IMAGE_MODEL,
    ARK_IMAGE_MODEL_PRO,
    ARK_IMAGE_TIMEOUT,
    ARK_PLAN_BASE,
    UPLOAD_DIR,
    network_hint,
)

logger = logging.getLogger(__name__)

# 单张结果图下载上限，防止异常大文件把内存撑爆
MAX_DOWNLOAD_BYTES = 40 * 1024 * 1024

# 参考图转 data URI 前的体积上限（base64 会膨胀 4/3，接口对总包体也有限制）
MAX_REFERENCE_BYTES = 8 * 1024 * 1024

MODEL_FLASH = ARK_IMAGE_MODEL
MODEL_PRO = ARK_IMAGE_MODEL_PRO


class GenImgUnavailable(RuntimeError):
    """未配置或调用失败，调用方应返回明确错误而不是降级造假图。"""


def is_available() -> bool:
    return ARK_ENABLED


def resolve_model(model: str | None) -> str:
    """auto/flash/pro 及旧版 5.0 别名统一路由至当前按量付费模型 doubao-seedream-5-5-261028。"""
    key = (model or "auto").strip().lower()
    if key in ("", "auto", "flash", "doubao-seedream-5-0-flash", "doubao-seedream-5.0-flash"):
        return MODEL_FLASH
    if key in ("pro", "doubao-seedream-5-0-pro", "doubao-seedream-5.0-pro"):
        return MODEL_PRO
    return model.strip()


def _data_uri(image_url: str) -> str:
    """把上传目录里的图片转成 data URI 供图生图使用。"""
    if not image_url:
        raise GenImgUnavailable("image_url 为空")
    path = UPLOAD_DIR / Path(image_url).name
    if not path.is_file():
        raise GenImgUnavailable("参考图不存在，请先调用 /api/upload 上传")
    raw = path.read_bytes()
    if len(raw) > MAX_REFERENCE_BYTES:
        raise GenImgUnavailable("参考图过大（超过 8MB），请先压缩")
    mime = "image/png" if path.suffix.lower() == ".png" else "image/jpeg"
    return f"data:{mime};base64,{base64.b64encode(raw).decode()}"


def _download(url: str) -> bytes:
    try:
        with requests.get(url, timeout=ARK_IMAGE_TIMEOUT, stream=True) as resp:
            if resp.status_code >= 400:
                raise GenImgUnavailable(f"结果图下载失败: HTTP {resp.status_code}")
            declared = int(resp.headers.get("content-length") or 0)
            if declared > MAX_DOWNLOAD_BYTES:
                raise GenImgUnavailable("结果图超过 40MB 上限")
            chunks: list[bytes] = []
            total = 0
            for chunk in resp.iter_content(256 * 1024):
                total += len(chunk)
                if total > MAX_DOWNLOAD_BYTES:
                    raise GenImgUnavailable("结果图超过 40MB 上限")
                chunks.append(chunk)
            return b"".join(chunks)
    except requests.RequestException as exc:
        raise GenImgUnavailable(f"结果图下载失败: {exc}") from exc


def _data_uri_from_bytes(raw: bytes, mime: str = "image/jpeg") -> str:
    if not raw:
        raise GenImgUnavailable("参考图字节为空")
    if len(raw) > MAX_REFERENCE_BYTES:
        raise GenImgUnavailable("参考图过大（超过 8MB），请先压缩")
    return f"data:{mime};base64,{base64.b64encode(raw).decode()}"


def generate(
    prompt: str,
    *,
    model: str | None = None,
    size: str = "2k",
    image_url: str = "",
    reference_bytes: bytes | None = None,
    reference_mime: str = "image/jpeg",
    extra_reference_urls: list[str] | None = None,
    watermark: bool = False,
    output_format: str = "jpeg",
    background: str | None = None,
    layer_decomposition: bool | None = None,
    optimize_prompt_mode: str | None = None,
) -> dict:
    """调用 Seedream 生图（无参考图）或修图（带参考图）。

    返回 dict：raw(bytes) / model / usage / elapsed_ms / size
    """
    if not ARK_ENABLED:
        raise GenImgUnavailable("图片生成未配置（ARK_API_KEY 为空）")
    if not prompt.strip():
        raise GenImgUnavailable("prompt 不能为空")

    actual_model = resolve_model(model)

    refs: list[str] = []
    if reference_bytes is not None:
        refs.append(_data_uri_from_bytes(reference_bytes, reference_mime))
    elif image_url:
        refs.append(_data_uri(image_url))
    for url in extra_reference_urls or []:
        refs.append(_data_uri(url))

    payload: dict = {
        "model": actual_model,
        "prompt": prompt.strip(),
        "size": size,
        "response_format": "url",
        "output_format": output_format,
        "watermark": watermark,
    }
    if refs:
        payload["image"] = refs[0] if len(refs) == 1 else refs
    if background:
        payload["background"] = background
    if layer_decomposition is not None:
        payload["layer_decomposition"] = layer_decomposition
    if optimize_prompt_mode:
        # fast 仅 Pro 支持，交给服务端判断，不在这里擅自改模型
        payload["optimize_prompt_options"] = {"mode": optimize_prompt_mode}

    started = time.time()
    try:
        resp = requests.post(
            f"{ARK_PLAN_BASE}/images/generations",
            headers={
                "Authorization": f"Bearer {ARK_API_KEY}",
                "Content-Type": "application/json",
            },
            json=payload,
            timeout=ARK_IMAGE_TIMEOUT,
        )
    except requests.RequestException as exc:
        raise GenImgUnavailable(f"网络异常: {exc}{network_hint(str(exc))}") from exc

    if resp.status_code >= 400:
        raise GenImgUnavailable(f"HTTP {resp.status_code}: {resp.text[:300]}")

    try:
        data = resp.json()
        items = data.get("data") or []
        url = items[0]["url"]
    except (ValueError, KeyError, IndexError, TypeError) as exc:
        raise GenImgUnavailable(f"响应格式异常: {resp.text[:300]}") from exc

    raw = _download(url)
    elapsed_ms = int((time.time() - started) * 1000)
    logger.info(
        "seedream %s %s %dms refs=%d bytes=%d",
        actual_model, "edit" if refs else "generate", elapsed_ms, len(refs), len(raw),
    )
    return {
        "raw": raw,
        "model": actual_model,
        "usage": data.get("usage") or {},
        "elapsed_ms": elapsed_ms,
        "size": data.get("size") or "",
        "reference_count": len(refs),
    }