"""SQLAlchemy ORM 模型 (v3)

⚠️ 唯一真相是 database/schema.sql；本文件必须与之逐字段对齐。
   历史上 models.py 比 schema.sql 多 6 个字段，靠 schema.sql 建库后
   /api/posts 直接 Unknown column 500。修改任何一侧都要同步另一侧。
"""
from datetime import datetime

from sqlalchemy import (
    BigInteger,
    Boolean,
    DateTime,
    Double,
    Float,
    ForeignKey,
    Index,
    Integer,
    JSON,
    String,
    Text,
    UniqueConstraint,
)
from sqlalchemy.orm import Mapped, mapped_column, relationship

from app.database import Base


def _now() -> datetime:
    return datetime.now()


class User(Base):
    __tablename__ = "users"

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    account_id: Mapped[str] = mapped_column(String(20), unique=True, nullable=False)
    username: Mapped[str] = mapped_column(String(50), nullable=False)
    email: Mapped[str] = mapped_column(String(100), unique=True, nullable=False)
    password_hash: Mapped[str] = mapped_column(String(255), nullable=False)
    phone: Mapped[str] = mapped_column(String(20), default="")
    bio: Mapped[str] = mapped_column(String(200), default="")
    location: Mapped[str] = mapped_column(String(100), default="")
    avatar_url: Mapped[str] = mapped_column(String(255), default="")
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)
    updated_at: Mapped[datetime] = mapped_column(DateTime, default=_now, onupdate=_now)

    posts: Mapped[list["Post"]] = relationship(
        back_populates="author", cascade="all, delete-orphan"
    )


class Post(Base):
    __tablename__ = "posts"
    __table_args__ = (
        Index("idx_user_created", "user_id", "created_at"),
        Index("idx_created_at", "created_at"),
        Index("idx_lat", "latitude"),
        Index("idx_lng", "longitude"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    num: Mapped[int] = mapped_column(Integer, default=1)

    # ---- 图片 ----
    image_url: Mapped[str] = mapped_column(String(512), nullable=False)
    thumbnail_url: Mapped[str] = mapped_column(String(512), default="")
    processed_url: Mapped[str] = mapped_column(String(512), default="")

    # ---- 定位 ----
    location_name: Mapped[str] = mapped_column(String(100), default="")
    latitude: Mapped[float | None] = mapped_column(Double, default=None)
    longitude: Mapped[float | None] = mapped_column(Double, default=None)

    # ---- 文本 ----
    description: Mapped[str | None] = mapped_column(Text, default="")
    ai_caption: Mapped[str] = mapped_column(String(500), default="")

    # ---- 拍摄参数 ----
    aperture: Mapped[str] = mapped_column(String(20), default="")
    shutter_speed: Mapped[str] = mapped_column(String(20), default="")
    iso: Mapped[int] = mapped_column(Integer, default=100)
    focal_length: Mapped[str] = mapped_column(String(20), default="")
    ev_value: Mapped[str] = mapped_column(String(10), default="")
    taken_at: Mapped[datetime | None] = mapped_column(DateTime, default=None)
    pixel_width: Mapped[int] = mapped_column(Integer, default=0)
    pixel_height: Mapped[int] = mapped_column(Integer, default=0)

    # ---- GPS ----
    gps_altitude: Mapped[float | None] = mapped_column(Double, default=None)
    gps_accuracy: Mapped[float | None] = mapped_column(Float, default=None)

    # ---- 渲染 / 风格 ----
    style: Mapped[str] = mapped_column(String(50), default="")
    grad_r: Mapped[int] = mapped_column(Integer, default=58)
    grad_g: Mapped[int] = mapped_column(Integer, default=58)
    grad_b: Mapped[int] = mapped_column(Integer, default=58)
    sun_x: Mapped[float] = mapped_column(Float, default=0.5)
    sun_y: Mapped[float] = mapped_column(Float, default=0.3)

    # ---- 统计 / 状态 ----
    view_count: Mapped[int] = mapped_column(Integer, default=0)
    ai_enhanced: Mapped[bool] = mapped_column(Boolean, default=False)
    status: Mapped[str] = mapped_column(String(20), default="approved")
    # 审核结论说明：作者能看到"为什么没过"，人工复核的原因也写在这里
    review_note: Mapped[str] = mapped_column(String(200), default="")
    deleted_at: Mapped[datetime | None] = mapped_column(DateTime, default=None)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)

    author: Mapped["User"] = relationship(back_populates="posts")
    images: Mapped[list["PostImage"]] = relationship(
        back_populates="post",
        cascade="all, delete-orphan",
        order_by="PostImage.sort_order",
    )


class PostImage(Base):
    """一条作品的多张图（1~9 张）。posts.image_url 保留第一张，兼容旧读法。"""

    __tablename__ = "post_images"
    __table_args__ = (Index("idx_post_sort", "post_id", "sort_order"),)

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    post_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("posts.id", ondelete="CASCADE"), nullable=False
    )
    url: Mapped[str] = mapped_column(String(512), nullable=False)
    thumbnail_url: Mapped[str] = mapped_column(String(512), default="")
    sort_order: Mapped[int] = mapped_column(Integer, default=0)

    post: Mapped["Post"] = relationship(back_populates="images")


class Like(Base):
    __tablename__ = "likes"
    __table_args__ = (
        UniqueConstraint("user_id", "post_id", name="uk_like_user_post"),
        Index("idx_like_post", "post_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    post_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("posts.id", ondelete="CASCADE"), nullable=False
    )
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)


class Favorite(Base):
    __tablename__ = "favorites"
    __table_args__ = (
        UniqueConstraint("user_id", "post_id", name="uk_fav_user_post"),
        Index("idx_fav_post", "post_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    post_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("posts.id", ondelete="CASCADE"), nullable=False
    )
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)


class Comment(Base):
    __tablename__ = "comments"
    __table_args__ = (
        Index("idx_comment_post", "post_id"),
        Index("idx_comment_user", "user_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    post_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("posts.id", ondelete="CASCADE"), nullable=False
    )
    content: Mapped[str] = mapped_column(Text, nullable=False)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)

    author: Mapped["User"] = relationship()


class Follow(Base):
    __tablename__ = "follows"
    __table_args__ = (
        UniqueConstraint("follower_id", "following_id", name="uk_follow_pair"),
        Index("idx_following_id", "following_id"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    follower_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    following_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)


class AiProcessRecord(Base):
    __tablename__ = "ai_process_records"
    __table_args__ = (
        Index("idx_ai_user", "user_id"),
        Index("idx_ai_post", "post_id"),
        Index("idx_ai_type", "process_type"),
    )

    id: Mapped[int] = mapped_column(BigInteger, primary_key=True, autoincrement=True)
    user_id: Mapped[int] = mapped_column(
        BigInteger, ForeignKey("users.id", ondelete="CASCADE"), nullable=False
    )
    post_id: Mapped[int | None] = mapped_column(
        BigInteger, ForeignKey("posts.id", ondelete="SET NULL"), default=None
    )
    process_type: Mapped[str] = mapped_column(String(50), nullable=False)
    params: Mapped[dict | None] = mapped_column(JSON, default=None)
    input_url: Mapped[str] = mapped_column(String(512), default="")
    output_url: Mapped[str] = mapped_column(String(512), default="")
    result_text: Mapped[str | None] = mapped_column(Text, default=None)
    api_provider: Mapped[str] = mapped_column(String(30), default="local")
    status: Mapped[str] = mapped_column(String(20), default="pending")
    error_msg: Mapped[str] = mapped_column(String(500), default="")
    duration_ms: Mapped[int] = mapped_column(Integer, default=0)
    created_at: Mapped[datetime] = mapped_column(DateTime, default=_now)