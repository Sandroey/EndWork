"""v3.1 新增接口的回归测试：他人主页 / 作品列表"""
from __future__ import annotations


def test_public_overview_of_other_user(client, auth_headers):
    """Mori(id=1) 看 North(id=2) 的主页。"""
    resp = client.get("/api/user/2/overview", headers=auth_headers)
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["user"]["username"] == "North"
    assert body["user"]["email"] == "", "公开主页不能泄露邮箱"
    assert body["isSelf"] is False
    # 种子数据里 Mori 关注了 North
    assert body["followed"] is True
    assert body["stats"]["posts"] >= 1
    assert body["stats"]["followers"] >= 1


def test_public_overview_of_self(client, auth_headers):
    body = client.get("/api/user/1/overview", headers=auth_headers).json()
    assert body["isSelf"] is True
    assert body["followed"] is False


def test_public_overview_anonymous(client):
    """未登录也能看，只是 followed 恒为 false。"""
    body = client.get("/api/user/2/overview").json()
    assert body["followed"] is False
    assert body["isSelf"] is False


def test_public_overview_404(client):
    assert client.get("/api/user/999999/overview").status_code == 404


def test_user_posts_endpoint(client, auth_headers):
    resp = client.get("/api/user/2/posts", headers=auth_headers)
    assert resp.status_code == 200, resp.text
    posts = resp.json()
    assert posts, "North 在种子数据里有作品"
    assert all(p["user_id"] == 2 for p in posts)
    assert all("followed" in p for p in posts)


def test_user_posts_404(client):
    assert client.get("/api/user/999999/posts").status_code == 404


def test_follow_then_overview_reflects(client, auth_headers):
    """取关 -> overview.followed 立刻变 false -> 重新关注。"""
    before = client.get("/api/user/3/overview", headers=auth_headers).json()
    client.post("/api/user/3/follow", headers=auth_headers)
    after = client.get("/api/user/3/overview", headers=auth_headers).json()
    assert after["followed"] is not before["followed"]
    # 恢复
    client.post("/api/user/3/follow", headers=auth_headers)