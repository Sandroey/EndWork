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


def test_extract_city_rules():
    """城市提取不把路名/学校名里的城市词误当归属城市，且支持紧半径 GPS 兜底。"""
    from app.services.places import extract_city_from_text, resolve_post_city

    assert extract_city_from_text("江苏省泰州市海陵区城东街道育才路69-14号南京师范大学泰州学院") == "泰州市"
    assert extract_city_from_text("上海市黄浦区南京东路") == "上海市"
    assert extract_city_from_text("南京路步行街") is None
    assert extract_city_from_text("南京师范大学泰州学院") is None
    assert extract_city_from_text("上海") == "上海市"
    assert extract_city_from_text("西双版纳") == "西双版纳"
    assert resolve_post_city("紫金山", 32.0617, 118.849) == "南京市"


@pytest.fixture(scope="module")
def city_corpus(client, auth_headers, sample_jpeg):
    """构造同城多地名 + 跨城含关键字地名（如泰州的南京师范大学泰州学院）的测试语料。"""
    tag = uuid.uuid4().hex[:6]
    entries = [
        (f"校园午后 {tag}", "江苏省泰州市海陵区城东街道育才路69-14号南京师范大学泰州学院"),
        (f"晚自习后 {tag}", "江苏省泰州市海陵区城东街道育才路69-14号南京师范大学泰州学院"),
        (f"河边散步 {tag}", "江苏省泰州市海陵区"),
        (f"梧桐大道 {tag}", f"江苏省南京市玄武区中山陵{tag}"),
        (f"街角咖啡 {tag}", f"四川省成都市武侯区拉萨路{tag}"),
    ]
    made = []
    for desc, loc in entries:
        resp = _post(client, auth_headers, _upload(client, auth_headers, sample_jpeg), desc, "纪实", loc)
        assert resp.status_code == 200, resp.text
        made.append(resp.json())
    return {"tag": tag, "posts": made}


def test_place_search_city_first_then_places(client, city_corpus):
    """搜"泰州"与"南京"：顶部优先对应城市，下方再出现包含字段的地名。"""
    tz_rows = client.get("/api/search/places", params={"q": "泰州"}).json()
    assert tz_rows, "搜泰州应有结果"
    assert tz_rows[0]["kind"] == "city"
    assert tz_rows[0]["name"] == "泰州市"
    assert tz_rows[0]["province"] == "江苏省"
    assert tz_rows[0]["post_count"] >= 3
    place_rows = [r for r in tz_rows[1:] if r["kind"] == "place"]
    assert place_rows and all("泰州" in r["name"] for r in place_rows)

    nj_rows = client.get("/api/search/places", params={"q": "南京"}).json()
    assert nj_rows[0]["kind"] == "city"
    assert nj_rows[0]["name"] == "南京市"
    nj_places = [r for r in nj_rows if r["kind"] == "place"]
    assert nj_places
    # 属于南京市的地名排在"泰州市...南京师范大学泰州学院"前面
    nj_local_idx = next(i for i, r in enumerate(nj_places) if "中山陵" in r["name"])
    tz_school_idx = next(i for i, r in enumerate(nj_places) if "南京师范大学泰州学院" in r["name"])
    assert nj_local_idx < tz_school_idx


def test_place_search_city_first_even_when_city_has_zero_posts(client, city_corpus):
    """搜"拉萨"时即使库里没有拉萨市作品，也优先给出拉萨市，下方给出成都的拉萨路。"""
    rows = client.get("/api/search/places", params={"q": "拉萨"}).json()
    assert rows[0]["kind"] == "city"
    assert rows[0]["name"] == "拉萨市"
    assert any(r["kind"] == "place" and "拉萨路" in r["name"] for r in rows[1:])


def test_posts_search_city_filter_and_city_priority(client, corpus, city_corpus):
    """按 city 参数精准过滤时不混入跨城字面匹配；综合搜城市词时归属城市优先。"""
    tag = city_corpus["tag"]

    # 精准城市筛选：只返回真正属于南京市的作品，不混入泰州的"南京师范大学泰州学院"
    only_nj = client.get("/api/posts/search", params={"q": "南京市", "city": "南京市"}).json()
    assert any(f"中山陵{tag}" in p["location_name"] for p in only_nj)
    assert all("南京师范大学泰州学院" not in p["location_name"] for p in only_nj)

    # 综合搜索"南京"：南京市作品排在泰州学校作品前面
    mixed = _search(client, "南京").json()
    nj_idx = next(i for i, p in enumerate(mixed) if f"中山陵{tag}" in p["location_name"])
    tz_idx = next(i for i, p in enumerate(mixed) if "南京师范大学泰州学院" in p["location_name"])
    assert nj_idx < tz_idx

    # 搜"上海市"可命中仅标注了"上海"的作品
    sh = _search(client, "上海市").json()
    assert any(p["location_name"] == "上海" for p in sh)