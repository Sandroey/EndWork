"""用户路由 (v3) — 复用 post_service，去掉重复实现与 N+1"""
from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, Query
from sqlalchemy import func
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.auth import get_current_user, get_optional_user, hash_password, verify_password
from app.database import get_db
from app.models import Favorite, Follow, Like, Post, User
from app.schemas import (
    FollowResponse,
    FollowUser,
    MessageResponse,
    PasswordRequest,
    PostItem,
    ProfileUpdate,
    PublicUserOverview,
    UserData,
    UserStats,
)
from app.services.post_service import post_query, to_items

router = APIRouter(prefix="/api/user", tags=["user"])


def _to_userdata(u: User) -> UserData:
    return UserData(
        id=u.id,
        account_id=u.account_id,
        username=u.username,
        email=u.email,
        phone=u.phone,
        bio=u.bio,
        location=u.location,
        avatar_url=u.avatar_url,
    )


# ==================== 个人资料 ====================

@router.get("/profile", response_model=UserData)
def get_profile(user: User = Depends(get_current_user)):
    return _to_userdata(user)


@router.get("/{user_id}/profile", response_model=UserData)
def get_public_profile(user_id: int, db: Session = Depends(get_db)):
    """查看他人主页 —— 只返回公开字段，不泄露 email/phone。"""
    target = db.get(User, user_id)
    if target is None:
        raise HTTPException(status_code=404, detail="用户不存在")
    data = _to_userdata(target)
    data.email = ""
    data.phone = ""
    return data


@router.get("/{user_id}/overview", response_model=PublicUserOverview)
def get_user_overview(
    user_id: int,
    viewer: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    """他人主页头部：公开资料 + 统计 + 我是否已关注。

    旧版本只能看自己的 profile，点别人头像没地方去 —— 社交闭环是断的。
    """
    target = db.get(User, user_id)
    if target is None:
        raise HTTPException(status_code=404, detail="用户不存在")

    active = (Post.deleted_at.is_(None), Post.status != "rejected")
    posts = db.query(func.count(Post.id)).filter(Post.user_id == user_id, *active).scalar() or 0
    total_likes = (
        db.query(func.count(Like.id))
        .join(Post, Like.post_id == Post.id)
        .filter(Post.user_id == user_id, *active)
        .scalar()
        or 0
    )
    followers = (
        db.query(func.count(Follow.id)).filter(Follow.following_id == user_id).scalar() or 0
    )
    following = (
        db.query(func.count(Follow.id)).filter(Follow.follower_id == user_id).scalar() or 0
    )

    followed = False
    is_self = False
    if viewer is not None:
        is_self = viewer.id == user_id
        if not is_self:
            followed = (
                db.query(Follow)
                .filter_by(follower_id=viewer.id, following_id=user_id)
                .first()
                is not None
            )

    data = _to_userdata(target)
    data.email = ""
    data.phone = ""
    return PublicUserOverview(
        user=data,
        stats=UserStats(
            posts=posts,
            totalLikes=total_likes,
            favorites=0,
            followers=followers,
            following=following,
        ),
        followed=followed,
        isSelf=is_self,
    )


@router.get("/{user_id}/posts", response_model=list[PostItem])
def get_user_posts(
    user_id: int,
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    viewer: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    """他人主页的作品列表（公开）。"""
    if db.get(User, user_id) is None:
        raise HTTPException(status_code=404, detail="用户不存在")
    posts = (
        post_query(db)
        .filter(Post.user_id == user_id)
        .order_by(Post.created_at.desc())
        .offset((page - 1) * limit)
        .limit(limit)
        .all()
    )
    return to_items(db, posts, viewer)


@router.put("/profile", response_model=UserData)
def update_profile(
    body: ProfileUpdate,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if body.email and body.email != user.email:
        exists = db.query(User).filter(User.email == body.email, User.id != user.id).first()
        if exists:
            raise HTTPException(status_code=400, detail="邮箱已被使用")
        user.email = body.email

    if body.username:
        if len(body.username) < 2:
            raise HTTPException(status_code=400, detail="用户名至少2个字符")
        user.username = body.username

    # 空字符串是合法的"清空"操作，所以不用 if body.xxx 判断
    user.bio = body.bio
    user.location = body.location
    user.phone = body.phone
    if body.avatar_url:
        user.avatar_url = body.avatar_url

    try:
        db.commit()
    except IntegrityError as exc:
        db.rollback()
        raise HTTPException(status_code=400, detail="邮箱已被使用") from exc
    db.refresh(user)
    return _to_userdata(user)


@router.put("/password", response_model=MessageResponse)
def change_password(
    body: PasswordRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if len(body.newPassword) < 6:
        raise HTTPException(status_code=400, detail="新密码长度至少6位")
    if not verify_password(body.oldPassword, user.password_hash):
        raise HTTPException(status_code=400, detail="原密码错误")
    try:
        user.password_hash = hash_password(body.newPassword)
    except ValueError as exc:  # 超过 bcrypt 的 72 字节上限
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    db.commit()
    return MessageResponse(message="密码已修改")


# ==================== 统计 ====================

@router.get("/stats", response_model=UserStats)
def get_stats(user: User = Depends(get_current_user), db: Session = Depends(get_db)):
    active = (Post.deleted_at.is_(None), Post.status != "rejected")

    posts = db.query(func.count(Post.id)).filter(Post.user_id == user.id, *active).scalar() or 0
    total_likes = (
        db.query(func.count(Like.id))
        .join(Post, Like.post_id == Post.id)
        .filter(Post.user_id == user.id, *active)
        .scalar()
        or 0
    )
    # 收藏数只统计"还看得见"的作品：作品被删/被驳回后收藏记录仍在表里，
    # 直接 count 会让「我的收藏」标题显示 4 件、列表只有 3 条。
    favorites = (
        db.query(func.count(Favorite.id))
        .join(Post, Favorite.post_id == Post.id)
        .filter(Favorite.user_id == user.id, *active)
        .scalar()
        or 0
    )
    followers = db.query(func.count(Follow.id)).filter(Follow.following_id == user.id).scalar() or 0
    following = db.query(func.count(Follow.id)).filter(Follow.follower_id == user.id).scalar() or 0
    return UserStats(
        posts=posts,
        totalLikes=total_likes,
        favorites=favorites,
        followers=followers,
        following=following,
    )


# ==================== 我的作品 / 收藏 ====================

@router.get("/posts", response_model=list[PostItem])
def get_my_posts(
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    posts = (
        post_query(db, include_unapproved=True)
        .filter(Post.user_id == user.id)
        .order_by(Post.created_at.desc())
        .offset((page - 1) * limit)
        .limit(limit)
        .all()
    )
    return to_items(db, posts, user)


@router.get("/favorites", response_model=list[PostItem])
def get_favorites(
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    favs = (
        db.query(Favorite)
        .filter(Favorite.user_id == user.id)
        .order_by(Favorite.created_at.desc())
        .offset((page - 1) * limit)
        .limit(limit)
        .all()
    )
    if not favs:
        return []
    post_ids = [f.post_id for f in favs]
    posts = post_query(db).filter(Post.id.in_(post_ids)).all()
    by_id = {p.id: p for p in posts}
    ordered = [by_id[pid] for pid in post_ids if pid in by_id]
    return to_items(db, ordered, user)


# ==================== 关注 ====================

@router.post("/{user_id}/follow", response_model=FollowResponse)
def toggle_follow(
    user_id: int,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if user_id == user.id:
        raise HTTPException(status_code=400, detail="不能关注自己")
    if db.get(User, user_id) is None:
        raise HTTPException(status_code=404, detail="用户不存在")

    existing = (
        db.query(Follow)
        .filter_by(follower_id=user.id, following_id=user_id)
        .first()
    )
    if existing:
        db.delete(existing)
        db.commit()
        return FollowResponse(followed=False)

    db.add(Follow(follower_id=user.id, following_id=user_id))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
    return FollowResponse(followed=True)


@router.get("/following", response_model=list[FollowUser])
def get_following(user: User = Depends(get_current_user), db: Session = Depends(get_db)):
    follows = db.query(Follow).filter(Follow.follower_id == user.id).all()
    if not follows:
        return []
    ids = [f.following_id for f in follows]
    users = db.query(User).filter(User.id.in_(ids)).all()
    return [
        FollowUser(id=u.id, account_id=u.account_id, username=u.username, avatar_url=u.avatar_url)
        for u in users
    ]


@router.get("/{user_id}/followers", response_model=list[FollowUser])
def get_followers(user_id: int, db: Session = Depends(get_db)):
    follows = db.query(Follow).filter(Follow.following_id == user_id).all()
    if not follows:
        return []
    ids = [f.follower_id for f in follows]
    users = db.query(User).filter(User.id.in_(ids)).all()
    return [
        FollowUser(id=u.id, account_id=u.account_id, username=u.username, avatar_url=u.avatar_url)
        for u in users
    ]