"""搜索联想与垂直搜索（用户 / 地点）。

分工：
    · 作品搜索在 routers/posts.py 的 `GET /api/posts/search`
      （分页 + 多词 AND + X-Total-Count 头）
    · 这里负责"相关搜索"：联想词、热门标签，以及用户 / 地点两个垂直入口

所有联想都只统计公开可见的作品（未删除 + 审核通过），
不会把未过审或已删除作品里的词泄露出去。
"""
from __future__ import annotations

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


@router.get("/suggest", response_model=SearchSuggestResponse)
def suggest(
    q: str = Query("", max_length=100),
    limit: int = Query(8, ge=1, le=20),
    db: Session = Depends(get_db),
):
    """搜索联想 + 相关搜索。

    · 空关键词：返回站内最常用的风格与地点（"热门搜索"）；
    · 有关键词：返回命中的风格 / 地点 / 用户名，
      并给出"相关搜索"——搜风格时给常一起出现的地点，搜地点时给当地常用的风格。
    """
    keyword = q.strip()
    items: list[SearchSuggestItem] = []

    if not keyword:
        for name, count, _ in _tag_counts(db, Post.style, limit):
            items.append(SearchSuggestItem(type="style", text=name, count=count))
        for name, count, _ in _tag_counts(db, Post.location_name, max(1, limit - len(items))):
            items.append(SearchSuggestItem(type="place", text=name, count=count))
        return SearchSuggestResponse(items=items[:limit])

    styles = _tag_counts(db, Post.style, limit, keyword)
    places = _tag_counts(db, Post.location_name, limit, keyword)

    for name, count, _ in styles:
        items.append(SearchSuggestItem(type="style", text=name, count=count))
    for name, count, _ in places:
        items.append(SearchSuggestItem(type="place", text=name, count=count))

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
    elif places:
        related = [
            SearchSuggestItem(type="style", text=name, count=count)
            for name, count, _ in _tag_counts_where(db, Post.style, 4, Post.location_name == places[0][0])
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
    """按地点名搜地点，带作品数（用于"地点"标签页；空关键词返回热门地点）。"""
    rows = _tag_counts(db, Post.location_name, limit, q.strip())
    return [SearchPlaceItem(name=name, post_count=count) for name, count, _ in rows]