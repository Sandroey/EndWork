"""端到端 API 测试 —— 覆盖认证、作品、社交、上传、AI/Agent 全部接口"""
from __future__ import annotations


# ==================== 认证 ====================

def test_health(client):
    resp = client.get("/healthz")
    assert resp.status_code == 200
    assert resp.json()["status"] == "ok"


def test_login(client):
    resp = client.post(
        "/api/auth/login", json={"email": "mori@example.com", "password": "123456"}
    )
    assert resp.status_code == 200
    body = resp.json()
    assert body["token"]
    assert body["user"]["username"] == "Mori"
    assert body["user"]["account_id"].startswith("BW")


def test_login_wrong_password(client):
    resp = client.post(
        "/api/auth/login", json={"email": "mori@example.com", "password": "bad"}
    )
    assert resp.status_code == 401


def test_register_derives_account_id(client):
    resp = client.post(
        "/api/auth/register",
        json={
            "username": "测试用户",
            "email": "newbie@example.com",
            "password": "abc123",
            "phone": "13900000000",
        },
    )
    assert resp.status_code == 200, resp.text
    account_id = resp.json()["user"]["account_id"]
    assert account_id.startswith("BW")
    assert account_id[2:].isdigit()

    # 重复注册同邮箱应被拒
    dup = client.post(
        "/api/auth/register",
        json={
            "username": "重复",
            "email": "newbie@example.com",
            "password": "abc123",
            "phone": "",
        },
    )
    assert dup.status_code == 400


def test_requires_token(client):
    assert client.get("/api/user/profile").status_code == 401
    assert client.get("/api/user/profile", headers={"Authorization": "Bearer bad"}).status_code == 401


# ==================== 作品列表 / 详情 ====================

def test_list_posts_shape(client):
    resp = client.get("/api/posts", params={"limit": 100})
    assert resp.status_code == 200
    posts = resp.json()
    assert len(posts) == 6, "种子数据共 6 条作品"
    first = posts[0]
    for key in ("id", "image_url", "thumbnail_url", "liked", "favorited", "followed", "ev_value"):
        assert key in first, f"PostItem 缺少字段 {key}"
    # 缩略图缺失时应回退到原图，而不是空串
    assert first["thumbnail_url"]


def test_post_detail_and_view_count(client, auth_headers):
    detail = client.get("/api/posts/1").json()
    views = detail["view_count"]
    again = client.get("/api/posts/1").json()
    assert again["view_count"] >= views

    # 作者自己看自己的作品不涨浏览数
    own = client.get("/api/posts/1", headers=auth_headers).json()
    own2 = client.get("/api/posts/1", headers=auth_headers).json()
    assert own["view_count"] == own2["view_count"]


def test_post_detail_404(client):
    assert client.get("/api/posts/999999").status_code == 404


def test_search(client):
    assert client.get("/api/posts/search", params={"q": ""}).json() == []
    found = client.get("/api/posts/search", params={"q": "山"}).json()
    assert found, "搜索'山'应至少命中一条"


# ==================== 关注态（旧版永远是 false） ====================

def test_followed_flag_reflects_follow_state(client, auth_headers):
    # Mori(id=1) 在种子数据里关注了 North(2) 和 Lumen(3)
    posts = client.get("/api/posts", headers=auth_headers).json()
    followed_authors = {p["user_id"]: p["followed"] for p in posts if p["user_id"] != 1}
    assert followed_authors, "应存在他人的作品"
    assert any(followed_authors.values()), "已关注作者的 followed 必须为 True"

    # 取关后立刻为 False
    target = next(uid for uid, fl in followed_authors.items() if fl)
    assert client.post(f"/api/user/{target}/follow", headers=auth_headers).json()["followed"] is False
    posts_after = client.get("/api/posts", headers=auth_headers).json()
    assert all(
        p["followed"] is False for p in posts_after if p["user_id"] == target
    )
    # 重新关注，避免影响其它用例
    client.post(f"/api/user/{target}/follow", headers=auth_headers)


# ==================== 点赞 / 收藏 / 评论 ====================

def test_like_returns_count(client, auth_headers):
    """点赞接口要返回最新计数，前端不必二次请求。

    种子数据里 Mori 可能已经点过赞，所以断言的是"翻转"而不是固定值。
    """
    before = client.get("/api/posts/2", headers=auth_headers).json()
    was_liked = before["liked"]

    body = client.post("/api/posts/2/like", headers=auth_headers).json()
    assert body["liked"] is (not was_liked)
    assert body["like_count"] == before["like_count"] + (1 if body["liked"] else -1)

    undo = client.post("/api/posts/2/like", headers=auth_headers).json()
    assert undo["liked"] is was_liked
    assert undo["like_count"] == before["like_count"]


def test_favorite_toggle(client, auth_headers):
    first = client.post("/api/posts/3/favorite", headers=auth_headers).json()
    second = client.post("/api/posts/3/favorite", headers=auth_headers).json()
    assert first["favorited"] != second["favorited"]


def test_comment_flow(client, auth_headers):
    resp = client.post(
        "/api/posts/1/comments", headers=auth_headers, json={"content": "构图很棒"}
    )
    assert resp.status_code == 200
    comment = resp.json()
    assert comment["username"] == "Mori"

    listed = client.get("/api/posts/1/comments").json()
    assert any(c["id"] == comment["id"] for c in listed)

    assert (
        client.post("/api/posts/1/comments", headers=auth_headers, json={"content": "   "}).status_code
        == 400
    )
    assert (
        client.post(
            "/api/posts/1/comments", headers=auth_headers, json={"content": "长" * 501}
        ).status_code
        == 400
    )


# ==================== 上传（P0-1） ====================

def test_upload_requires_auth(client, sample_jpeg):
    resp = client.post(
        "/api/upload", files={"file": ("a.jpg", sample_jpeg, "image/jpeg")}
    )
    assert resp.status_code == 401


def test_upload_creates_thumbnail(client, auth_headers, sample_jpeg):
    resp = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("sample.jpg", sample_jpeg, "image/jpeg")},
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["url"].endswith(".jpg")
    assert body["thumbnail_url"].endswith("_t.jpg")
    assert body["width"] == 640 and body["height"] == 480
    assert body["url"] != body["thumbnail_url"]

    # 静态目录真的能取到文件
    path = body["url"].replace("http://testserver", "")
    assert client.get(path).status_code == 200


def test_upload_rejects_non_image(client, auth_headers):
    resp = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("a.txt", b"hello world", "text/plain")},
    )
    assert resp.status_code == 415

    resp2 = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("a.jpg", b"not really an image", "image/jpeg")},
    )
    assert resp2.status_code == 400


def test_create_post_rejects_content_uri(client, auth_headers):
    """旧版 bug 的核心回归测试：本地 content:// URI 不允许入库。"""
    resp = client.post(
        "/api/posts",
        headers=auth_headers,
        json={"image_url": "content://media/external/images/media/123", "description": "x"},
    )
    assert resp.status_code == 400
    assert "content://" in resp.json()["detail"]


def test_publish_with_uploaded_image(client, auth_headers, sample_jpeg):
    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("pub.jpg", sample_jpeg, "image/jpeg")},
    ).json()

    resp = client.post(
        "/api/posts",
        headers=auth_headers,
        json={
            "image_url": up["url"],
            "thumbnail_url": up["thumbnail_url"],
            "description": "测试发布",
            "latitude": 32.06,
            "longitude": 118.79,
            "ev_value": "+0.7",
            "pixel_width": up["width"],
            "pixel_height": up["height"],
            "ai_enhanced": True,
        },
    )
    assert resp.status_code == 200, resp.text
    post = resp.json()
    assert post["thumbnail_url"] == up["thumbnail_url"]
    assert post["ev_value"] == "+0.7"
    assert post["ai_enhanced"] is True
    assert post["pixel_width"] == 640
    # 记一下 id 供后续用例复用
    globals()["_published_post_id"] = post["id"]


def test_thumbnail_guessed_when_omitted(client, auth_headers, sample_jpeg):
    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("guess.jpg", sample_jpeg, "image/jpeg")},
    ).json()
    post = client.post(
        "/api/posts", headers=auth_headers, json={"image_url": up["url"]}
    ).json()
    assert post["thumbnail_url"].endswith("_t.jpg")


def test_update_can_clear_location(client, auth_headers):
    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("loc.jpg", _tiny_jpeg(), "image/jpeg")},
    ).json()
    created = client.post(
        "/api/posts",
        headers=auth_headers,
        json={"image_url": up["url"], "latitude": 30.0, "longitude": 120.0},
    ).json()
    assert created["latitude"] == 30.0

    updated = client.put(
        f"/api/posts/{created['id']}",
        headers=auth_headers,
        json={"latitude": 0, "longitude": 0},
    ).json()
    assert updated["latitude"] == 0.0, "应能把定位清成 0（旧版永远清不掉）"


def test_delete_is_soft(client, auth_headers, sample_jpeg):
    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("del.jpg", sample_jpeg, "image/jpeg")},
    ).json()
    created = client.post(
        "/api/posts", headers=auth_headers, json={"image_url": up["url"]}
    ).json()

    assert client.delete(f"/api/posts/{created['id']}", headers=auth_headers).status_code == 200
    assert client.get(f"/api/posts/{created['id']}").status_code == 404

    listed = client.get("/api/posts", params={"limit": 100}).json()
    assert all(p["id"] != created["id"] for p in listed)

    # 别人删不掉
    other = client.post(
        "/api/auth/login", json={"email": "north@example.com", "password": "123456"}
    ).json()
    other_headers = {"Authorization": f"Bearer {other['token']}"}
    assert client.delete("/api/posts/1", headers=other_headers).status_code == 403


def _tiny_jpeg() -> bytes:
    import io

    from PIL import Image

    buf = io.BytesIO()
    Image.new("RGB", (32, 32), (128, 128, 128)).save(buf, "JPEG")
    return buf.getvalue()


# ==================== 地图视口 ====================

def test_map_bbox_filters(client):
    all_points = client.get("/api/posts/map", params={"limit": 500}).json()
    assert all_points

    # 用一个只覆盖紫金山(32.0617,118.8490)的小窗口
    narrow = client.get(
        "/api/posts/map",
        params={
            "min_lat": 32.0, "max_lat": 32.1,
            "min_lng": 118.8, "max_lng": 118.9,
        },
    ).json()
    assert len(narrow) < len(all_points), "视口查询必须真的收窄结果"
    for p in narrow:
        assert 32.0 <= p["latitude"] <= 32.1
        assert 118.8 <= p["longitude"] <= 118.9


# ==================== AI / Agent ====================

def test_caption_is_deterministic(client, auth_headers):
    """旧版 hash(str) 受 PYTHONHASHSEED 影响，同一张图文案会变；这里必须稳定。"""
    payload = {"image_url": "https://example.com/a.jpg", "location_name": "南京", "style": "电影"}
    first = client.post("/api/ai/caption", headers=auth_headers, json=payload).json()
    second = client.post("/api/ai/caption", headers=auth_headers, json=payload).json()
    assert first["caption"] == second["caption"]
    assert first["candidates"] == second["candidates"]
    assert first["caption"]
    assert first["provider"] == "local"


def test_caption_candidates_count(client, auth_headers):
    body = client.post(
        "/api/ai/caption",
        headers=auth_headers,
        json={"image_url": "x", "location_name": "杭州", "count": 4},
    ).json()
    assert len(body["candidates"]) == 4


def test_chat_falls_back_to_local(client, auth_headers):
    body = client.post(
        "/api/ai/chat", headers=auth_headers, json={"message": "帮我调一下构图"}
    ).json()
    assert body["provider"] == "local"
    assert body["reply"]


def test_plan_returns_empty_steps_without_llm(client, auth_headers):
    body = client.post(
        "/api/ai/plan",
        headers=auth_headers,
        json={"intent": "自动处理", "scene": "landscape", "stats": {"meanLuma": 0.3}},
    ).json()
    assert body["steps"] == []
    assert body["provider"] == "local"


def test_chat_plan_for_processing_intent_local(client, auth_headers):
    """P0-3：处理指令的 chat 会附带确定性本地计划，断网（测试环境）也成立。"""
    body = client.post(
        "/api/ai/chat",
        headers=auth_headers,
        json={"message": "帮我调成胶片感，降噪以后再超分"},
    ).json()
    assert body["provider"] == "local"
    assert body["plan"] and body["plan"]["steps"], "处理指令应返回计划步骤"
    tools = [s["tool"] for s in body["plan"]["steps"]]
    assert "denoise" in tools
    assert "apply_filter" in tools
    assert "upscale" in tools
    assert tools[-1] == "upscale", "超分必须放在最后"


def test_chat_plan_deterministic(client, auth_headers):
    """同一指令两次调用的计划必须逐字节一致（论文可复现性）。"""
    payload = {"message": "压暗一点，白平衡校正，锐化"}
    first = client.post("/api/ai/chat", headers=auth_headers, json=payload).json()
    second = client.post("/api/ai/chat", headers=auth_headers, json=payload).json()
    assert first["plan"]["steps"] == second["plan"]["steps"]


def test_chat_no_plan_for_plain_question(client, auth_headers):
    body = client.post(
        "/api/ai/chat", headers=auth_headers, json={"message": "今天天气怎么样？"}
    ).json()
    assert body["plan"] is None


def test_enhance_really_changes_pixels(client, auth_headers, sample_jpeg):
    """旧版 /enhance 原样返回入参；必须返回一个不同的、真实存在的新文件。"""
    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("enh.jpg", sample_jpeg, "image/jpeg")},
    ).json()

    resp = client.post(
        "/api/ai/enhance",
        headers=auth_headers,
        json={"image_url": up["url"], "enhance_type": "enhance"},
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["output_url"] != up["url"], "/enhance 不能原样返回入参"
    assert body["notes"], "应返回处理说明供 Agent 时间线展示"
    assert client.get(body["output_url"].replace("http://testserver", "")).status_code == 200


def test_enhance_upscale_doubles_size(client, auth_headers, sample_jpeg):
    from PIL import Image

    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("up.jpg", sample_jpeg, "image/jpeg")},
    ).json()
    body = client.post(
        "/api/ai/enhance",
        headers=auth_headers,
        json={"image_url": up["url"], "enhance_type": "upscale"},
    ).json()

    out_path = body["output_url"].replace("http://testserver", "")
    raw = client.get(out_path).content
    import io

    with Image.open(io.BytesIO(raw)) as img:
        assert img.width == up["width"] * 2
        assert img.height == up["height"] * 2


def test_enhance_missing_file_404(client, auth_headers):
    resp = client.post(
        "/api/ai/enhance",
        headers=auth_headers,
        json={"image_url": "/static/uploads/nope.jpg"},
    )
    assert resp.status_code == 404


def test_ai_records_audit_trail(client, auth_headers):
    rows = client.get("/api/ai/records", headers=auth_headers).json()
    assert rows
    assert {"process_type", "duration_ms", "provider"} <= set(rows[0])


# ==================== 统计 / 我的 ====================

def test_stats(client, auth_headers):
    body = client.get("/api/user/stats", headers=auth_headers).json()
    for key in ("posts", "totalLikes", "favorites", "followers", "following"):
        assert key in body
    assert body["posts"] >= 1


def test_my_posts_and_favorites(client, auth_headers):
    assert client.get("/api/user/posts", headers=auth_headers).status_code == 200
    favs = client.get("/api/user/favorites", headers=auth_headers).json()
    assert isinstance(favs, list)


def test_public_profile_hides_pii(client, auth_headers):
    body = client.get("/api/user/2/profile").json()
    assert body["username"] == "North"
    assert body["email"] == "" and body["phone"] == ""