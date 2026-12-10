"""搜索联想与垂直搜索（用户 / 地点）。

分工：
    · 作品搜索在 routers/posts.py 的 `GET /api/posts/search`
      （分页 + 多词 AND + X-Total-Count 头）
    · 这里负责"相关搜索"：联想词、热门标签，以及用户 / 地点两个垂直入口

所有联想都只统计公开可见的作品（未删除 + 审核通过），
不会把未过审或已删除作品里的词泄露出去。
"""
from __future__ import annotations

from datetime import datetime

from fastapi import APIRouter, Depends, Query
from sqlalchemy import and_, func, or_
from sqlalchemy.orm import Session

from app.database import get_db
from app.models import Post, User
from app.schemas import (
    SearchPlaceItem,
    SearchSuggestItem,
    SearchSuggestResponse,
    SearchUserItem,
)
from app.services.places import (
    CITY_CATALOG,
    CITY_ORDER,
    city_province,
    is_bare_city_label,
    match_city_rank,
    resolve_post_city,
)

router = APIRouter(prefix="/api/search", tags=["search"])


def _like(term: str) -> str:
    """转义 LIKE 通配符，避免一个 % 把全表拉出来。"""
    escaped = term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return f"%{escaped}%"


def _visible():
    return (Post.deleted_at.is_(None), Post.status == "approved")


def _tag_counts(db: Session, column, limit: int, keyword: str = ""):
    """按字段统计公开作品里的高频值（风格 / 地点）。"""
    query = (
        db.query(column, func.count(Post.id), func.max(Post.created_at))
        .filter(*_visible(), column.isnot(None), column != "")
    )
    if keyword:
        query = query.filter(column.like(_like(keyword), escape="\\"))
    return (
        query.group_by(column)
        .order_by(func.count(Post.id).desc(), func.max(Post.created_at).desc())
        .limit(limit)
        .all()
    )


def _tag_counts_where(db: Session, column, limit: int, *conditions):
    """在同一批可见作品里，按额外条件再统计一个字段（用于"相关搜索"）。"""
    return (
        db.query(column, func.count(Post.id), func.max(Post.created_at))
        .filter(*_visible(), column.isnot(None), column != "", *conditions)
        .group_by(column)
        .order_by(func.count(Post.id).desc())
        .limit(limit)
        .all()
    )


def _collect_place_index(db: Session):
    """汇总所有公开作品的城市与具体地名统计。

    返回:
        city_stats:  {city_name: [count, latest_dt]}
        place_stats: {location_name: [count, latest_dt, resolved_city]}
        city_post_ids: {city_name: [post_id, ...]}
    """
    rows = (
        db.query(Post.id, Post.location_name, Post.latitude, Post.longitude, Post.created_at)
        .filter(*_visible(), Post.location_name.isnot(None), Post.location_name != "")
        .all()
    )
    city_stats: dict[str, list] = {}
    place_stats: dict[str, list] = {}
    city_post_ids: dict[str, list[int]] = {}

    for pid, loc, lat, lng, created_at in rows:
        name = (loc or "").strip()
        if not name:
            continue
        city = resolve_post_city(name, lat, lng) or ""

        p_entry = place_stats.get(name)
        if p_entry is None:
            place_stats[name] = [1, created_at, city]
        else:
            p_entry[0] += 1
            if created_at and (p_entry[1] is None or created_at > p_entry[1]):
                p_entry[1] = created_at
            if not p_entry[2] and city:
                p_entry[2] = city

        if city:
            c_entry = city_stats.get(city)
            if c_entry is None:
                city_stats[city] = [1, created_at]
            else:
                c_entry[0] += 1
                if created_at and (c_entry[1] is None or created_at > c_entry[1]):
                    c_entry[1] = created_at
            city_post_ids.setdefault(city, []).append(pid)

    return city_stats, place_stats, city_post_ids


def _ts(dt: datetime | None) -> float:
    return dt.timestamp() if dt is not None else 0.0


def _rank_places(
    db: Session,
    keyword: str,
    limit: int,
    include_zero_post_cities: bool = True,
) -> tuple[list[SearchPlaceItem], list[SearchPlaceItem], dict[str, list[int]]]:
    """把地区搜索拆成两层：优先对应的城市，下方是包含关键词的地名。"""
    city_stats, place_stats, city_post_ids = _collect_place_index(db)

    if not keyword:
        city_items = [
            SearchPlaceItem(
                name=cname,
                post_count=count,
                kind="city",
                city=cname,
                province=city_province(cname),
            )
            for cname, (count, latest) in sorted(
                city_stats.items(),
                key=lambda kv: (-kv[1][0], -_ts(kv[1][1]), CITY_ORDER.get(kv[0], 9999)),
            )
        ]
        city_names = set(city_stats.keys())
        place_items = [
            SearchPlaceItem(
                name=pname,
                post_count=count,
                kind="place",
                city=p_city,
                province=city_province(p_city) if p_city else "",
            )
            for pname, (count, latest, p_city) in sorted(
                place_stats.items(),
                key=lambda kv: (-kv[1][0], len(kv[0]), -_ts(kv[1][1])),
            )
            if not (p_city in city_names and is_bare_city_label(pname, p_city))
        ]
        return city_items, place_items, city_post_ids

    # 1) 对应城市：先统计站内有作品的城市
    matched_cities: list[tuple[int, int, float, int, str]] = []
    seen_cities: set[str] = set()
    has_exact_city = False
    has_post_in_province_match = False

    for cname, (count, latest) in city_stats.items():
        rank = match_city_rank(cname, keyword)
        if rank is None:
            continue
        seen_cities.add(cname)
        if rank == 0:
            has_exact_city = True
        if rank == 3:
            has_post_in_province_match = True
        matched_cities.append((rank, count, _ts(latest), CITY_ORDER.get(cname, 9999), cname))

    # 再从全国城市词典补全对应城市（如搜"北京""南京"但库里暂时还没有该市作品时，依然优先识别出城市）
    if include_zero_post_cities:
        zero_candidates: list[tuple[int, int, str]] = []
        for info in CITY_CATALOG:
            if info.name in seen_cities:
                continue
            rank = match_city_rank(info.name, keyword)
            if rank is None:
                continue
            if rank == 0:
                zero_candidates.append((rank, CITY_ORDER.get(info.name, 9999), info.name))
                has_exact_city = True
            elif len(keyword) >= 2 and rank == 1:
                zero_candidates.append((rank, CITY_ORDER.get(info.name, 9999), info.name))
            elif len(keyword) >= 2 and rank == 3 and not has_post_in_province_match:
                zero_candidates.append((rank, CITY_ORDER.get(info.name, 9999), info.name))

        zero_candidates.sort(key=lambda x: (x[0], x[1]))
        added_zero = 0
        for rank, order_idx, cname in zero_candidates:
            # 已有精确命中的城市时，不再追加无作品的模糊/前缀城市噪声
            if has_exact_city and rank > 0:
                continue
            if added_zero >= 3 and rank > 0:
                break
            seen_cities.add(cname)
            matched_cities.append((rank, 0, 0.0, order_idx, cname))
            added_zero += 1

    matched_cities.sort(key=lambda x: (x[0], 0 if x[1] > 0 else 1, -x[1], -x[2], x[3]))
    city_items = [
        SearchPlaceItem(
            name=cname,
            post_count=count,
            kind="city",
            city=cname,
            province=city_province(cname),
        )
        for _, count, _, _, cname in matched_cities
    ]

    # 2) 包含字段的具体地名（排在城市下方；属于命中城市的地名优先于跨城仅字面包含的地名）
    kw_low = keyword.lower()
    matched_city_set = {item.name for item in city_items}
    matched_places: list[tuple[int, int, int, int, float, str, int, str]] = []
    for pname, (count, latest, p_city) in place_stats.items():
        if kw_low not in pname.lower():
            continue
        if p_city in matched_city_set and is_bare_city_label(pname, p_city):
            continue
        in_matched_city = 0 if p_city in matched_city_set else 1
        exact_place = 0 if pname.lower() == kw_low else 1
        matched_places.append(
            (in_matched_city, exact_place, -count, len(pname), -_ts(latest), pname, count, p_city)
        )
    matched_places.sort()
    place_items = [
        SearchPlaceItem(
            name=pname,
            post_count=count,
            kind="place",
            city=p_city,
            province=city_province(p_city) if p_city else "",
        )
        for _, _, _, _, _, pname, count, p_city in matched_places
    ]

    return city_items, place_items, city_post_ids


@router.get("/suggest", response_model=SearchSuggestResponse)
def suggest(
    q: str = Query("", max_length=100),
    limit: int = Query(8, ge=1, le=20),
    db: Session = Depends(get_db),
):
    """搜索联想 + 相关搜索。

    · 空关键词：返回站内最常用的风格、热门城市与简短地点（"热门搜索"）；
    · 有关键词：返回命中的风格 / 城市（优先）/ 地名 / 用户名，
      并给出"相关搜索"——搜风格时给常一起出现的地点，搜城市或地名时给当地常用的风格。
    """
    keyword = q.strip()
    items: list[SearchSuggestItem] = []

    if not keyword:
        for name, count, _ in _tag_counts(db, Post.style, limit):
            items.append(SearchSuggestItem(type="style", text=name, count=count))
        remaining = limit - len(items)
        if remaining > 0:
            city_items, place_items, _ = _rank_places(db, "", remaining, include_zero_post_cities=False)
            seen_texts = {it.text for it in items}
            # 热门搜索优先展示城市，再补简短地名，避免把 30 字门牌地址塞进热搜胶囊
            for c in city_items:
                if len(items) >= limit:
                    break
                if c.name not in seen_texts:
                    items.append(SearchSuggestItem(type="place", text=c.name, count=c.post_count))
                    seen_texts.add(c.name)
            short_places = [p for p in place_items if len(p.name) <= 12]
            long_places = [p for p in place_items if len(p.name) > 12]
            for p in short_places + long_places:
                if len(items) >= limit:
                    break
                if p.name not in seen_texts:
                    items.append(SearchSuggestItem(type="place", text=p.name, count=p.post_count))
                    seen_texts.add(p.name)
        return SearchSuggestResponse(items=items[:limit])

    styles = _tag_counts(db, Post.style, limit, keyword)
    city_items, place_items, city_post_ids = _rank_places(
        db, keyword, limit, include_zero_post_cities=False
    )

    for name, count, _ in styles:
        items.append(SearchSuggestItem(type="style", text=name, count=count))
    for c in city_items:
        items.append(SearchSuggestItem(type="place", text=c.name, count=c.post_count))
    for p in place_items:
        items.append(SearchSuggestItem(type="place", text=p.name, count=p.post_count))

    # 用户名联想最多补 3 个，避免把风格/地点挤掉
    if len(items) < limit:
        user_rows = (
            db.query(User.id, User.username, func.count(Post.id))
            .outerjoin(
                Post,
                and_(
                    Post.user_id == User.id,
                    Post.deleted_at.is_(None),
                    Post.status == "approved",
                ),
            )
            .filter(User.username.like(_like(keyword), escape="\\"))
            .group_by(User.id, User.username)
            .order_by(func.count(Post.id).desc())
            .limit(min(3, limit - len(items)))
            .all()
        )
        for _, name, count in user_rows:
            items.append(SearchSuggestItem(type="user", text=name, count=count))

    related: list[SearchSuggestItem] = []
    if styles:
        related = [
            SearchSuggestItem(type="place", text=name, count=count)
            for name, count, _ in _tag_counts_where(db, Post.location_name, 4, Post.style == styles[0][0])
        ]
    elif city_items:
        top_city = city_items[0].name
        pids = city_post_ids.get(top_city, [])
        if pids:
            related = [
                SearchSuggestItem(type="style", text=name, count=count)
                for name, count, _ in _tag_counts_where(db, Post.style, 4, Post.id.in_(pids))
            ]
    elif place_items:
        related = [
            SearchSuggestItem(type="style", text=name, count=count)
            for name, count, _ in _tag_counts_where(db, Post.style, 4, Post.location_name == place_items[0].name)
        ]

    return SearchSuggestResponse(query=keyword, items=items[:limit], related=related)


@router.get("/users", response_model=list[SearchUserItem])
def search_users(
    q: str = Query("", max_length=100),
    limit: int = Query(20, ge=1, le=50),
    db: Session = Depends(get_db),
):
    """按用户名 / 账号 ID 搜人，带公开作品数（用于"用户"标签页）。"""
    keyword = q.strip()
    if not keyword:
        return []
    pattern = _like(keyword)
    rows = (
        db.query(
            User.id,
            User.username,
            User.account_id,
            User.avatar_url,
            User.bio,
            func.count(Post.id),
        )
        .outerjoin(
            Post,
            and_(
                Post.user_id == User.id,
                Post.deleted_at.is_(None),
                Post.status == "approved",
            ),
        )
        .filter(
            or_(
                User.username.like(pattern, escape="\\"),
                User.account_id.like(pattern, escape="\\"),
            )
        )
        .group_by(User.id, User.username, User.account_id, User.avatar_url, User.bio)
        .order_by(func.count(Post.id).desc(), User.id.desc())
        .limit(limit)
        .all()
    )
    return [
        SearchUserItem(
            id=uid,
            username=username or "",
            account_id=account_id or "",
            avatar_url=avatar_url or "",
            bio=bio or "",
            post_count=count,
        )
        for uid, username, account_id, avatar_url, bio, count in rows
    ]


@router.get("/places", response_model=list[SearchPlaceItem])
def search_places(
    q: str = Query("", max_length=100),
    limit: int = Query(20, ge=1, le=50),
    db: Session = Depends(get_db),
):
    """地区/地点搜索：优先返回对应城市，下方返回包含关键词的具体地名（空关键词返回热门城市与热门地名）。"""
    keyword = q.strip()
    city_items, place_items, _ = _rank_places(
        db, keyword, limit, include_zero_post_cities=bool(keyword)
    )
    if not city_items:
        return place_items[:limit]
    if not place_items:
        return city_items[:limit]

    # 保证对应城市排在最前面，同时在城市数量多（如搜省份）时为下方地名留出展示位
    min_places = min(len(place_items), max(4, limit // 2))
    max_cities = max(1, limit - min_places)
    chosen_cities = city_items[:max_cities]
    chosen_places = place_items[: max(0, limit - len(chosen_cities))]
    return chosen_cities + chosen_places