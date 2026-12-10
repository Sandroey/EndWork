"""作品相关的公共查询逻辑

历史问题：posts.py 与 users.py 各自实现了一份 `_post_to_item`，
一份做了批量计数、一份逐条查询 5 次 SQL，且字段还漏了几个。
这里收敛成唯一实现。
"""
from __future__ import annotations

from dataclasses import dataclass, field

from sqlalchemy import func
from sqlalchemy.orm import Session, joinedload

from app.models import Comment, Favorite, Follow, Like, Post, User
from app.schemas import PostItem

#: 一条作品最多 9 张图（发布校验与读取兜底共用这一个数）
MAX_IMAGES = 9


def image_urls(post: Post) -> list[str]:
    """一条作品的图片列表（有序）。

    旧数据的图只有 posts.image_url 一列，post_images 里没有行，这里兜底成单图，
    所以不需要为了兼容旧帖去跑数据迁移也能正常显示。
    """
    urls = [img.url for img in post.images if img.url]
    if not urls:
        urls = [post.image_url] if post.image_url else []
    # AI 处理图是"同一张的成品版"，挂在最后一张：没有独立多图时它就是第二页
    if post.processed_url and post.processed_url not in urls and len(urls) < MAX_IMAGES:
        urls.append(post.processed_url)
    return urls


@dataclass
class Counts:
    """一页作品的全部社交计数，批量查询后统一持有。"""

    likes: dict[int, int] = field(default_factory=dict)
    comments: dict[int, int] = field(default_factory=dict)
    favorites: dict[int, int] = field(default_factory=dict)
    liked: set[int] = field(default_factory=set)
    favorited: set[int] = field(default_factory=set)
    followed_authors: set[int] = field(default_factory=set)


def post_query(db: Session, include_unapproved: bool = False):
    """所有读作品的查询都从这里出发：预加载作者 + 过滤软删除 + 过滤未通过审核。

    [include_unapproved] 只给"作者看自己的作品"用（我的作品 / 我的收藏里自己那条），
    公开信息流、搜索、地图一律只看 approved。
    """
    query = (
        db.query(Post)
        .options(joinedload(Post.author), joinedload(Post.images))
        .filter(Post.deleted_at.is_(None))
    )
    if not include_unapproved:
        query = query.filter(Post.status == "approved")
    return query


def batch_counts(db: Session, posts: list[Post], viewer: User | None) -> Counts:
    """一次批量取出点赞数 / 评论数 / 是否点赞 / 是否收藏 / 是否已关注作者。

    5 条 SQL 覆盖整页数据，避免 N+1。
    """
    result = Counts()
    if not posts:
        return result

    post_ids = [p.id for p in posts]

    result.likes = dict(
        db.query(Like.post_id, func.count(Like.id))
        .filter(Like.post_id.in_(post_ids))
        .group_by(Like.post_id)
        .all()
    )
    result.comments = dict(
        db.query(Comment.post_id, func.count(Comment.id))
        .filter(Comment.post_id.in_(post_ids))
        .group_by(Comment.post_id)
        .all()
    )
    result.favorites = dict(
        db.query(Favorite.post_id, func.count(Favorite.id))
        .filter(Favorite.post_id.in_(post_ids))
        .group_by(Favorite.post_id)
        .all()
    )

    if viewer is None:
        return result

    result.liked = {
        row[0]
        for row in db.query(Like.post_id)
        .filter(Like.user_id == viewer.id, Like.post_id.in_(post_ids))
        .all()
    }
    result.favorited = {
        row[0]
        for row in db.query(Favorite.post_id)
        .filter(Favorite.user_id == viewer.id, Favorite.post_id.in_(post_ids))
        .all()
    }

    author_ids = {p.user_id for p in posts}
    result.followed_authors = {
        row[0]
        for row in db.query(Follow.following_id)
        .filter(
            Follow.follower_id == viewer.id,
            Follow.following_id.in_(author_ids),
        )
        .all()
    }
    return result


def to_item(post: Post, counts: Counts) -> PostItem:
    author = post.author
    urls = image_urls(post)
    return PostItem(
        id=post.id,
        user_id=post.user_id,
        num=post.num,
        username=author.username if author else "已注销用户",
        avatar_url=author.avatar_url if author else "",
        image_url=urls[0] if urls else "",
        thumbnail_url=post.thumbnail_url or (urls[0] if urls else ""),
        processed_url=post.processed_url or "",
        images=urls,
        location_name=post.location_name or "",
        latitude=post.latitude or 0.0,
        longitude=post.longitude or 0.0,
        description=post.description or "",
        ai_caption=post.ai_caption or "",
        aperture=post.aperture or "",
        shutter_speed=post.shutter_speed or "",
        iso=post.iso or 100,
        focal_length=post.focal_length or "",
        style=post.style or "",
        grad_r=post.grad_r,
        grad_g=post.grad_g,
        grad_b=post.grad_b,
        sun_x=post.sun_x,
        sun_y=post.sun_y,
        like_count=counts.likes.get(post.id, 0),
        comment_count=counts.comments.get(post.id, 0),
        favorite_count=counts.favorites.get(post.id, 0),
        liked=post.id in counts.liked,
        favorited=post.id in counts.favorited,
        followed=post.user_id in counts.followed_authors,
        ai_enhanced=bool(post.ai_enhanced),
        view_count=post.view_count or 0,
        pixel_width=post.pixel_width or 0,
        pixel_height=post.pixel_height or 0,
        ev_value=post.ev_value or "",
        gps_altitude=post.gps_altitude or 0.0,
        gps_accuracy=post.gps_accuracy or 0.0,
        status=post.status or "approved",
        review_note=post.review_note or "",
        created_at=post.created_at.strftime("%Y-%m-%d %H:%M:%S")
        if post.created_at
        else "",
    )


def to_items(db: Session, posts: list[Post], viewer: User | None) -> list[PostItem]:
    if not posts:
        return []
    counts = batch_counts(db, posts, viewer)
    return [to_item(p, counts) for p in posts]


def count_likes(db: Session, post_id: int) -> int:
    return db.query(func.count(Like.id)).filter(Like.post_id == post_id).scalar() or 0


def count_favorites(db: Session, post_id: int) -> int:
    return db.query(func.count(Favorite.id)).filter(Favorite.post_id == post_id).scalar() or 0