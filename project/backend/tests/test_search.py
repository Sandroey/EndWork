"""搜索接口测试：多词 AND、分页头、通配符转义、联想 / 相关搜索、用户与地点。"""
from __future__ import annotations

import uuid

import pytest

TAG = uuid.uuid4().hex[:8]
STYLE = f"测试风格{TAG}"
PLACE = f"测试地点{TAG}"


def _upload(client, auth_headers, sample_jpeg) -> str:
    resp = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("search.jpg", sample_jpeg, "image/jpeg")},
    )
    assert resp.status_code == 200, resp.text
    return resp.json()["url"]


def _post(client, auth_headers, url, description, style="", location="", ai_caption=""):
    return client.post(
        "/api/posts",
        headers=auth_headers,
        json={
            "image_url": url,
            "description": description,
            "style": style,
            "location_name": location,
            "ai_caption": ai_caption,
            "pixel_width": 640,
            "pixel_height": 480,
        },
    )


@pytest.fixture(scope="module")
def corpus(client, auth_headers, sample_jpeg):
    """三条公开作品 + 一条会被规则判成广告的作品。

    每条作品单独上传一次：审核规则里有"同一张图 10 分钟内重复发布"，
    复用同一个 image_url 会被判成重复发布，这里必须各传一张。
    """
    made = []
    made.append(
        _post(client, auth_headers, _upload(client, auth_headers, sample_jpeg),
              f"海边日落 {TAG}", STYLE, PLACE).json()
    )
    made.append(
        _post(client, auth_headers, _upload(client, auth_headers, sample_jpeg),
              f"城市夜景 {TAG}", "电影", "上海").json()
    )
    made.append(
        _post(client, auth_headers, _upload(client, auth_headers, sample_jpeg),
              f"山里清晨 {TAG}", "胶片", PLACE).json()
    )
    rejected = _post(
        client, auth_headers, _upload(client, auth_headers, sample_jpeg),
        f"加我微信 wxid{TAG} 领壁纸",
    ).json()
    assert rejected["status"] == "rejected"
    return {"posts": made, "rejected": rejected}


def _search(client, q, **params):
    resp = client.get("/api/posts/search", params={"q": q, **params})
    assert resp.status_code == 200, resp.text
    return resp


def test_search_matches_description(client, corpus):
    body = _search(client, f"海边日落 {TAG}").json()
    assert len(body) == 1
    assert TAG in body[0]["description"]


def test_multi_term_requires_every_term(client, corpus):
    # 两个词都在同一批作品里 → 3 条
    assert len(_search(client, TAG).json()) == 3
    # 加一个地点词做 AND：只有该地点的 2 条
    assert len(_search(client, f"{TAG} {PLACE}").json()) == 2
    # 不存在的词 → 0
    assert _search(client, f"{TAG} 不存在的关键词").json() == []


def test_search_pagination_and_headers(client, corpus):
    first = _search(client, TAG, page=1, limit=1)
    assert len(first.json()) == 1
    assert first.headers["x-total-count"] == "3"
    assert first.headers["x-has-more"] == "true"

    third = _search(client, TAG, page=3, limit=1)
    assert len(third.json()) == 1
    assert third.headers["x-has-more"] == "false"

    beyond = _search(client, TAG, page=9, limit=1)
    assert beyond.json() == []
    assert beyond.headers["x-total-count"] == "3"


def test_like_wildcards_are_escaped(client, corpus):
    # 不转义的话 "%" 会匹配所有作品
    body = _search(client, "%").json()
    assert body == []
    assert _search(client, "_").json() == []


def test_search_by_author_name(client, corpus):
    body = _search(client, "mori").json()
    assert body, "应该能按作者名搜到作品"
    assert all(p["username"].lower() == "mori" for p in body)


def test_hot_suggestions_when_query_empty(client):
    resp = client.get("/api/search/suggest")
    assert resp.status_code == 200
    body = resp.json()
    assert body["query"] == ""
    assert body["items"], "空关键词应返回热门标签"
    assert all(item["type"] in ("style", "place", "user") for item in body["items"])


def test_suggest_matches_tag_and_gives_related_places(client, corpus):
    resp = client.get("/api/search/suggest", params={"q": STYLE})
    assert resp.status_code == 200
    body = resp.json()
    texts = [i["text"] for i in body["items"]]
    assert STYLE in texts
    # 搜风格时，相关搜索应给出这个风格常用的地点
    related = [i["text"] for i in body["related"]]
    assert PLACE in related, f"相关地点应包含 {PLACE}，实际 {related}"


def test_user_search_returns_post_count(client, auth_headers):
    resp = client.get("/api/search/users", params={"q": "mori"})
    assert resp.status_code == 200
    rows = resp.json()
    assert rows
    assert rows[0]["username"].lower() == "mori"
    assert rows[0]["post_count"] >= 1
    for key in ("id", "username", "account_id", "avatar_url", "post_count"):
        assert key in rows[0]


def test_user_search_requires_keyword(client):
    assert client.get("/api/search/users", params={"q": "  "}).json() == []


def test_place_search_counts(client, corpus):
    resp = client.get("/api/search/places", params={"q": PLACE})
    assert resp.status_code == 200
    rows = resp.json()
    assert rows and rows[0]["name"] == PLACE
    assert rows[0]["post_count"] == 2


def test_place_search_empty_returns_hot_places(client):
    rows = client.get("/api/search/places").json()
    assert rows, "空关键词应返回热门地点"
    assert all(r["post_count"] >= 1 for r in rows)


def test_rejected_post_is_not_searchable(client, corpus):
    """被规则判成广告的作品：正文搜不到，联想里也不能出现。"""
    assert _search(client, TAG).json().__len__() == 3  # 仍然只有 3 条公开作品
    assert all("wxid" not in (p["description"] or "") for p in _search(client, TAG).json())
    assert _search(client, f"wxid{TAG}").json() == []
    suggest = client.get("/api/search/suggest", params={"q": f"wxid{TAG}"}).json()
    assert suggest["items"] == []