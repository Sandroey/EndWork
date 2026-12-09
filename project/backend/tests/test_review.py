"""审核状态流转的接口测试

覆盖：
    · 新作品走规则初审：正常文案 → approved
    · 命中广告规则 → rejected，且不出现在公开信息流
    · 未过审作品：作者可见（带原因），他人 404
    · 作者改好文案后重新提交 → 自动转为 approved
    · 人工复核接口：无令牌 403，带令牌可改判
"""
from __future__ import annotations

import uuid

from app.config import REVIEW_TOKEN


def _upload(client, auth_headers, sample_jpeg) -> str:
    resp = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("shot.jpg", sample_jpeg, "image/jpeg")},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()["url"]


def _create(client, auth_headers, image_url: str, description: str):
    return client.post(
        "/api/posts",
        headers=auth_headers,
        json={
            "image_url": image_url,
            "description": description,
            "style": "胶片",
            "pixel_width": 640,
            "pixel_height": 480,
        },
    )


def test_clean_post_is_approved(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    resp = _create(client, auth_headers, url, f"清晨的光刚刚好 {uuid.uuid4().hex[:6]}")
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["status"] == "approved"
    assert "审核" in body["review_note"]

    # 公开列表里能看到（同一批测试数据里 id 唯一）
    feed = client.get("/api/posts?limit=100").json()
    assert any(p["id"] == body["id"] for p in feed)


def test_ad_post_is_rejected_and_hidden(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    resp = _create(client, auth_headers, url, "出片接单，加我微信 vx123456 私聊")
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["status"] == "rejected"
    assert "广告" in body["review_note"] or "联系方式" in body["review_note"]

    # 公开信息流不出现
    feed = client.get("/api/posts?limit=100").json()
    assert all(p["id"] != body["id"] for p in feed)

    # 作者自己可以看到，并拿到原因
    mine = client.get(f"/api/posts/{body['id']}", headers=auth_headers)
    assert mine.status_code == 200
    assert mine.json()["status"] == "rejected"
    assert mine.json()["review_note"]


def test_rejected_post_hidden_from_others(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    body = _create(client, auth_headers, url, "加我微信领壁纸").json()
    assert body["status"] == "rejected"

    # 匿名访问未过审作品：404（不能暴露"存在但被拒"）
    anon = client.get(f"/api/posts/{body['id']}")
    assert anon.status_code == 404


def test_edit_triggers_re_review(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    body = _create(client, auth_headers, url, "扫码加群，代购相机").json()
    assert body["status"] == "rejected"

    fixed = client.put(
        f"/api/posts/{body['id']}",
        headers=auth_headers,
        json={"description": "午后的窗台，光落在木纹上。"},
    )
    assert fixed.status_code == 200, fixed.text
    assert fixed.json()["status"] == "approved"


def test_manual_review_requires_token(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    body = _create(client, auth_headers, url, "微信联系我").json()

    denied = client.post(
        f"/api/posts/{body['id']}/review",
        json={"status": "approved", "note": "人工通过"},
    )
    assert denied.status_code == 403

    ok = client.post(
        f"/api/posts/{body['id']}/review",
        headers={"X-Review-Token": REVIEW_TOKEN},
        json={"status": "approved", "note": "人工复核：作品本身没问题"},
    )
    assert ok.status_code == 200, ok.text
    assert ok.json()["status"] == "approved"

    # 改判之后公开可见
    feed = client.get("/api/posts?limit=100").json()
    assert any(p["id"] == body["id"] for p in feed)


def test_manual_review_rejects_bad_status(client, auth_headers, sample_jpeg):
    url = _upload(client, auth_headers, sample_jpeg)
    body = _create(client, auth_headers, url, "普通文案").json()
    bad = client.post(
        f"/api/posts/{body['id']}/review",
        headers={"X-Review-Token": REVIEW_TOKEN},
        json={"status": "whatever"},
    )
    assert bad.status_code == 400