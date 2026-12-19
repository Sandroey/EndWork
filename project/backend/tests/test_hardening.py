"""步 2 加固项的回归测试

覆盖：
    1. /api/ai/edit 先过画风红线（422），合法请求不会被误拦
    2. 人工复核令牌常量时间比较，非 ASCII 令牌不会变成 500
    3. 超过 72 字节的口令返回 4xx，不再是 bcrypt 抛 ValueError 的 500
    4. 上传像素上限（解压炸弹）真的会拦，且豁免只作用于单次调用
    5. 上传路由不再在事件循环里同步解码
    6. 默认密钥 / 缺复核令牌 / 旧默认令牌时拒绝启动
"""
from __future__ import annotations

import inspect
import io
import os
import subprocess
import sys
from pathlib import Path

import pytest
from PIL import Image

BACKEND_DIR = Path(__file__).resolve().parent.parent


def _upload(client, auth_headers, sample_jpeg) -> str:
    resp = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("hard.jpg", sample_jpeg, "image/jpeg")},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()["url"]


# ==================== 1. /api/ai/edit 的画风红线 ====================

def test_edit_rejects_style_intent_before_calling_model(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    resp = client.post(
        "/api/ai/edit",
        headers=auth_headers,
        json={"image_url": url, "prompt": "把这张照片变成赛博朋克霓虹插画"},
    )
    # 关键点：即使 ARK 没配置（本测试环境就是没配），也应该是 422 而不是 503 ——
    # 红线判断必须在"能不能调模型"之前，命中就直接拒绝、不花钱。
    assert resp.status_code == 422, resp.text
    assert "画风" in resp.json()["detail"]


def test_edit_allows_realistic_prompt(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    resp = client.post(
        "/api/ai/edit",
        headers=auth_headers,
        json={"image_url": url, "prompt": "把背景换成海边日落，保持真实摄影质感"},
    )
    # 没配 ARK 时走到这里才是 503；说明合法请求没有被红线误杀
    assert resp.status_code == 503, resp.text


def test_camera_filter_roundtrip(client, auth_headers, sample_jpeg, monkeypatch):
    """用测试图片覆盖相机的上传、即梦请求和下载，不调用付费模型。"""
    from app.services import genimg

    source = _upload(client, auth_headers, sample_jpeg)
    prompt = "保留主体与构图，深翡翠绿阴影搭配柔和琥珀暖光。"

    def simulate_edit(text, **kwargs):
        assert text == prompt
        assert kwargs["image_url"] == source
        assert kwargs["size"] == "2k"
        assert kwargs["model"] == "auto"
        assert kwargs["output_format"] == "jpeg"
        return {"raw": sample_jpeg, "model": "seedream-test", "elapsed_ms": 10}

    monkeypatch.setattr(genimg, "is_available", lambda: True)
    monkeypatch.setattr(genimg, "generate", simulate_edit)
    response = client.post(
        "/api/ai/edit", headers=auth_headers,
        json={"image_url": source, "prompt": prompt, "size": "2k", "model": "auto",
              "watermark": False, "output_format": "jpeg"},
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["output_url"] != source
    downloaded = client.get(result["output_url"])
    assert downloaded.status_code == 200
    assert downloaded.content.startswith(b"\xff\xd8")


# ==================== 2. 复核令牌 ====================

def test_review_token_rejects_wrong_ascii_token(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    post = client.post(
        "/api/posts",
        headers=auth_headers,
        json={"image_url": url, "description": "微信联系我"},
    ).json()
    assert post["status"] == "rejected"

    resp = client.post(
        f"/api/posts/{post['id']}/review",
        headers={"X-Review-Token": "definitely-not-the-token"},
        json={"status": "approved"},
    )
    assert resp.status_code == 403, resp.text


def test_review_token_ok_handles_non_ascii_without_typeerror():
    """compare_digest 对含非 ASCII 的 str 会抛 TypeError（可被用来打 500）。

    httpx 不允许发非 ASCII 的请求头，所以直接测比较函数本身。
    """
    from app.config import REVIEW_TOKEN
    from app.routers.posts import review_token_ok

    assert review_token_ok(REVIEW_TOKEN) is True
    assert review_token_ok("赛博朋克令牌") is False
    assert review_token_ok(None) is False
    assert review_token_ok("") is False


# ==================== 3. 超长口令 ====================

def test_register_with_long_ascii_password_is_rejected(client):
    resp = client.post(
        "/api/auth/register",
        json={"username": "longpw", "email": "longpw@example.com", "password": "a" * 100},
    )
    assert resp.status_code in (400, 422), resp.text


def test_register_with_multibyte_password_over_72_bytes_is_400(client):
    # 30 个汉字 = 90 字节：字符数没超 72，但字节数超 bcrypt 上限。
    # 这条路径靠 hash_password 的前置校验拦住，之前是 500。
    resp = client.post(
        "/api/auth/register",
        json={"username": "cjkpw", "email": "cjkpw@example.com", "password": "密" * 30},
    )
    assert resp.status_code == 400, resp.text
    assert "72" in resp.json()["detail"]


# ==================== 4. 上传像素上限 ====================

def test_upload_rejects_decompression_bomb(client, auth_headers):
    # conftest 把测试环境的 MAX_UPLOAD_PIXELS 调成 1MP，这里 1600x1200 ≈ 1.92MP
    buf = io.BytesIO()
    Image.new("RGB", (1600, 1200), (12, 34, 56)).save(buf, "PNG")
    resp = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("bomb.png", buf.getvalue(), "image/png")},
    )
    assert resp.status_code == 400, resp.text
    assert "像素" in resp.json()["detail"]


# ==================== 5/6. 工程约束 ====================

def test_upload_offloads_decoding_to_threadpool():
    from app.routers import upload

    src = inspect.getsource(upload.upload_image)
    assert "run_in_threadpool(save_bytes" in src, "同步解码必须丢进线程池，否则会卡事件循环"


def test_pil_bomb_threshold_is_not_disabled_globally():
    import app.main  # noqa: F401 —— 触发全部模块导入

    assert Image.MAX_IMAGE_PIXELS is not None, (
        "learned_sr 以前在导入时把 MAX_IMAGE_PIXELS 设为 None，"
        "会让上传接口的解压炸弹保护一起失效"
    )


def test_allow_huge_is_scoped_to_one_call(sample_jpeg):
    """超分落盘要临时放开阈值，但必须只作用于这次调用。"""
    from app.services.images import ImageRejected, load_image

    previous = Image.MAX_IMAGE_PIXELS
    Image.MAX_IMAGE_PIXELS = 10  # 人为压到 10 像素：任何真实图片都会触发炸弹保护
    try:
        with pytest.raises(ImageRejected):
            load_image(sample_jpeg)
        img = load_image(sample_jpeg, allow_huge=True)
        assert img.width == 640
        assert Image.MAX_IMAGE_PIXELS == 10, "调用结束后必须恢复全局阈值"
    finally:
        Image.MAX_IMAGE_PIXELS = previous


def _import_app(overrides: dict[str, str]) -> subprocess.CompletedProcess:
    env = os.environ.copy()
    env.update(overrides)
    env["AUTO_CREATE_TABLES"] = "false"  # 子进程不碰数据库
    return subprocess.run(
        [sys.executable, "-c", "import app.main"],
        cwd=BACKEND_DIR,
        env=env,
        capture_output=True,
        text=True,
        timeout=120,
    )


def test_startup_refuses_default_jwt_secret():
    from app.config import DEFAULT_JWT_SECRET

    proc = _import_app(
        {"JWT_SECRET": DEFAULT_JWT_SECRET, "REVIEW_TOKEN": "startup-test-token"}
    )
    assert proc.returncode != 0
    assert "JWT_SECRET" in proc.stderr


def test_startup_refuses_missing_review_token():
    proc = _import_app({"JWT_SECRET": "pytest-secret", "REVIEW_TOKEN": ""})
    assert proc.returncode != 0
    assert "REVIEW_TOKEN" in proc.stderr


def test_startup_refuses_legacy_review_token():
    proc = _import_app({"JWT_SECRET": "pytest-secret", "REVIEW_TOKEN": "dev-review-token"})
    assert proc.returncode != 0
    assert "dev-review-token" in proc.stderr