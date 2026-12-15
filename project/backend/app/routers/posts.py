"""作品路由 (v3)

相比 v2 的改动：
  · 所有读取走 post_service，作者 joinedload，彻底消除 N+1
  · /map 支持视口（bbox）查询 + 上限，前端可随地图拖动增量拉取
  · 删除改为软删除，不再依赖（可能不存在的）数据库级联
  · 点赞返回最新计数，前端不用二次请求
  · PostItem 增加 followed 字段，关注按钮状态不再永远是「关注」
"""
from __future__ import annotations

import hmac
import re
from datetime import datetime

from fastapi import APIRouter, Depends, Header, HTTPException, Query, Response
from sqlalchemy import func, or_
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session, joinedload

from app.auth import get_current_user, get_optional_user
from app.database import get_db
from app.models import AiProcessRecord, Comment, Favorite, Follow, Like, Post, PostImage, User
from app.schemas import (
    CommentItem,
    CommentRequest,
    FavoriteResponse,
    LikeResponse,
    MapPostResponse,
    MessageResponse,
    PostCreateRequest,
    PostItem,
    PostUpdateRequest,
    ReviewRequest,
    ReviewResponse,
)
from app.services.post_service import MAX_IMAGES, count_favorites, count_likes, post_query, to_items
from app.config import REVIEW_TOKEN
from app.services.images import remove_stored
from app.services.places import CITY_BY_NAME, normalize_city_name, resolve_post_city
from app.services.review import apply_review, manual_review

router = APIRouter(prefix="/api/posts", tags=["posts"])


def review_token_ok(provided: str | None) -> bool:
    """常量时间比较复核令牌。

    两个细节：
      · 用 hmac.compare_digest 而不是 !=，避免按字节短路带来的时序侧信道；
      · 两边都先编码成 bytes —— compare_digest 对含非 ASCII 的 str 会抛
        TypeError（恶意请求可以拿它把接口打成 500）。
    """
    expected = (REVIEW_TOKEN or "").encode("utf-8")
    if not expected:
        return False
    return hmac.compare_digest((provided or "").encode("utf-8"), expected)


# ==================== 作品列表 ====================

@router.get("", response_model=list[PostItem])
def get_posts(
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    user: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    posts = (
        post_query(db)
        .order_by(Post.created_at.desc(), Post.id.desc())
        .offset((page - 1) * limit)
        .limit(limit)
        .all()
    )
    return to_items(db, posts, user)


def _like_pattern(term: str) -> str:
    """把用户输入转成安全的 LIKE 模式。

    % 和 _ 是 LIKE 通配符：不转义时用户输入一个 "%" 就能把全表拉出来，
    输入 "_" 会匹配任意单字。反斜杠本身也要先转义。
    """
    escaped = term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return f"%{escaped}%"


def _post_text_contains(post: Post, term_low: str) -> bool:
    fields = (
        post.description or "",
        post.ai_caption or "",
        post.location_name or "",
        post.style or "",
        post.author.username if post.author else "",
    )
    return any(term_low in f.lower() for f in fields)


@router.get("/search", response_model=list[PostItem])
def search_posts(
    response: Response,
    q: str = Query("", max_length=100),
    city: str = Query("", max_length=50),
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=50),
    user: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    """关键词搜索作品（支持分页、多词 AND 与城市优先匹配）。

    · city 非空时：精准按归属城市过滤（例如点选"南京市"只看南京的作品，
      不会把"泰州市...南京师范大学泰州学院"混进来）；
    · 多个关键词用空格分隔：每个词都要在描述 / AI 文案 / 地点 / 风格 / 作者名 / 归属城市里命中；
    · 若关键词命中城市名（如"南京""泰州"），归属该城市的作品排在前面，
      其余仅字面包含该词的作品排在后面；
    · 返回头 X-Total-Count / X-Has-More，客户端用来显示"共 N 条"与判断是否有下一页。
    """
    keyword = q.strip()
    city_filter = city.strip()
    if not keyword and not city_filter:
        response.headers["X-Total-Count"] = "0"
        response.headers["X-Has-More"] = "false"
        return []

    # 1) 显式按城市过滤（点选"地点"页的城市项）
    if city_filter:
        target_city = normalize_city_name(city_filter) or city_filter
        extra_terms: list[str] = []
        if keyword and keyword != city_filter and normalize_city_name(keyword) != target_city:
            extra_terms = [t for t in re.split(r"\s+", keyword) if t][:5]

        query = post_query(db)
        for term in extra_terms:
            pattern = _like_pattern(term)
            query = query.filter(
                or_(
                    Post.description.like(pattern, escape="\\"),
                    Post.ai_caption.like(pattern, escape="\\"),
                    Post.location_name.like(pattern, escape="\\"),
                    Post.style.like(pattern, escape="\\"),
                    Post.author.has(User.username.like(pattern, escape="\\")),
                )
            )
        candidates = query.order_by(Post.created_at.desc(), Post.id.desc()).all()
        if target_city in CITY_BY_NAME:
            matched = [
                p for p in candidates
                if resolve_post_city(p.location_name, p.latitude, p.longitude) == target_city
            ]
        else:
            tc_low = target_city.lower()
            matched = [p for p in candidates if tc_low in (p.location_name or "").lower()]

        total = len(matched)
        page_posts = matched[(page - 1) * limit : page * limit]
        response.headers["X-Total-Count"] = str(total)
        response.headers["X-Has-More"] = "true" if page * limit < total else "false"
        return to_items(db, page_posts, user)

    terms = [t for t in re.split(r"\s+", keyword) if t][:5]
    term_cities = [normalize_city_name(t) for t in terms]

    # 2) 不含城市词时走纯 SQL 快路径
    if not any(term_cities):
        conditions = []
        for term in terms:
            pattern = _like_pattern(term)
            conditions.append(
                or_(
                    Post.description.like(pattern, escape="\\"),
                    Post.ai_caption.like(pattern, escape="\\"),
                    Post.location_name.like(pattern, escape="\\"),
                    Post.style.like(pattern, escape="\\"),
                    Post.author.has(User.username.like(pattern, escape="\\")),
                )
            )

        query = post_query(db).filter(*conditions)
        total = query.count()
        posts = (
            query.order_by(Post.created_at.desc(), Post.id.desc())
            .offset((page - 1) * limit)
            .limit(limit)
            .all()
        )
        response.headers["X-Total-Count"] = str(total)
        response.headers["X-Has-More"] = "true" if page * limit < total else "false"
        return to_items(db, posts, user)

    # 3) 含城市词时：归属该城市的作品优先，仅字面包含该词的作品排在后面
    candidates = post_query(db).order_by(Post.created_at.desc(), Post.id.desc()).all()
    scored: list[tuple[int, Post]] = []
    for p in candidates:
        p_city = resolve_post_city(p.location_name, p.latitude, p.longitude)
        city_hits = 0
        ok = True
        for term, t_city in zip(terms, term_cities):
            is_city_match = bool(t_city and p_city == t_city)
            is_text_match = _post_text_contains(p, term.lower())
            if not (is_city_match or is_text_match):
                ok = False
                break
            if is_city_match:
                city_hits += 1
        if ok:
            scored.append((city_hits, p))

    # Timsort 稳定排序：归属城市命中数多的在前，同组保留时间倒序
    scored.sort(key=lambda item: -item[0])
    total = len(scored)
    page_posts = [p for _, p in scored[(page - 1) * limit : page * limit]]
    response.headers["X-Total-Count"] = str(total)
    response.headers["X-Has-More"] = "true" if page * limit < total else "false"
    return to_items(db, page_posts, user)


@router.get("/map", response_model=list[MapPostResponse])
def get_map_posts(
    min_lat: float = Query(-90.0, ge=-90, le=90),
    max_lat: float = Query(90.0, ge=-90, le=90),
    min_lng: float = Query(-180.0, ge=-180, le=180),
    max_lng: float = Query(180.0, ge=-180, le=180),
    limit: int = Query(200, ge=1, le=500),
    db: Session = Depends(get_db),
):
    """按地图视口取点 —— 前端在地图 onCameraChangeFinish 时带 bbox 调用。

    旧实现无参数、全表返回，地图无论怎么拖都是同一批点。
    """
    rows = (
        post_query(db)
        .filter(
            Post.latitude.isnot(None),
            Post.longitude.isnot(None),
            Post.latitude.between(min_lat, max_lat),
            Post.longitude.between(min_lng, max_lng),
        )
        .order_by(Post.created_at.desc())
        .limit(limit)
        .all()
    )
    if not rows:
        return []

    like_counts = dict(
        db.query(Like.post_id, func.count(Like.id))
        .filter(Like.post_id.in_([p.id for p in rows]))
        .group_by(Like.post_id)
        .all()
    )
    return [
        MapPostResponse(
            id=p.id,
            latitude=p.latitude or 0.0,
            longitude=p.longitude or 0.0,
            location_name=p.location_name or "",
            username=p.author.username if p.author else "",
            thumbnail_url=p.thumbnail_url or p.image_url,
            description=(p.description or "")[:80],
            like_count=like_counts.get(p.id, 0),
        )
        for p in rows
    ]


@router.get("/following", response_model=list[PostItem])
def get_following_posts(
    page: int = Query(1, ge=1),
    limit: int = Query(20, ge=1, le=100),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    following_ids = [
        row[0]
        for row in db.query(Follow.following_id)
        .filter(Follow.follower_id == user.id)
        .all()
    ]
    if not following_ids:
        return []
    posts = (
        post_query(db)
        .filter(Post.user_id.in_(following_ids))
        .order_by(Post.created_at.desc())
        .offset((page - 1) * limit)
        .limit(limit)
        .all()
    )
    return to_items(db, posts, user)


# ==================== 作品详情 ====================

@router.get("/{post_id}", response_model=PostItem)
def get_post(
    post_id: int,
    user: User | None = Depends(get_optional_user),
    db: Session = Depends(get_db),
):
    post = post_query(db, include_unapproved=user is not None).filter(Post.id == post_id).first()
    if post is None:
        raise HTTPException(status_code=404, detail="作品不存在")
    # 未通过审核的作品只有作者本人看得到；别人拿到的是 404，而不是"存在但被拒"
    if (post.status or "approved") != "approved" and (user is None or user.id != post.user_id):
        raise HTTPException(status_code=404, detail="作品不存在")

    # 浏览数：作者自己看自己的作品不计数，避免刷新刷量
    if user is None or user.id != post.user_id:
        post.view_count = (post.view_count or 0) + 1
        db.commit()
        db.refresh(post)

    return to_items(db, [post], user)[0]


# ==================== 发布作品 ====================

@router.post("", response_model=PostItem)
def create_post(
    body: PostCreateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    # 新客户端传 image_urls（1~9 张）；旧客户端只传 image_url，等同单图
    urls = [u.strip() for u in body.image_urls if u and u.strip()]
    if not urls and body.image_url.strip():
        urls = [body.image_url.strip()]
    if not urls:
        raise HTTPException(status_code=400, detail="至少需要 1 张图片")
    if len(urls) > MAX_IMAGES:
        raise HTTPException(status_code=400, detail=f"最多只能选 {MAX_IMAGES} 张图片")
    if any(u.startswith("content://") for u in urls):
        raise HTTPException(
            status_code=400,
            detail="图片必须是 /api/upload 返回的服务端地址，不能是本地 content:// URI",
        )

    first_url = urls[0]
    thumbnail = body.thumbnail_url or _guess_thumbnail(first_url)

    # num 有 UNIQUE(user_id, num) 约束，并发时可能撞号，重试即可
    last_error: Exception | None = None
    for _ in range(3):
        max_num = (
            db.query(func.max(Post.num)).filter(Post.user_id == user.id).scalar() or 0
        )
        post = Post(
            user_id=user.id,
            num=max_num + 1,
            image_url=first_url,
            thumbnail_url=thumbnail,
            processed_url=body.processed_url,
            ai_caption=body.ai_caption,
            ai_enhanced=body.ai_enhanced,
            location_name=body.location_name,
            latitude=body.latitude if body.latitude else None,
            longitude=body.longitude if body.longitude else None,
            description=body.description,
            aperture=body.aperture,
            shutter_speed=body.shutter_speed,
            iso=body.iso,
            focal_length=body.focal_length,
            style=body.style,
            grad_r=body.grad_r,
            grad_g=body.grad_g,
            grad_b=body.grad_b,
            sun_x=body.sun_x,
            sun_y=body.sun_y,
            pixel_width=body.pixel_width,
            pixel_height=body.pixel_height,
            ev_value=body.ev_value,
            gps_altitude=body.gps_altitude or None,
            gps_accuracy=body.gps_accuracy or None,
            taken_at=datetime.now(),
        )
        post.images = [
            PostImage(url=u, thumbnail_url=_guess_thumbnail(u), sort_order=i)
            for i, u in enumerate(urls)
        ]
        db.add(post)
        try:
            db.commit()
            db.refresh(post)
            # 规则初审：新作品先过一遍审核，结论写回 status / review_note
            apply_review(post, db)
            # 回填关联 AI 审计记录的 post_id（显式 ai_process_ids 或按图片 URL 自动归集）
            if body.ai_process_ids:
                (
                    db.query(AiProcessRecord)
                    .filter(
                        AiProcessRecord.user_id == user.id,
                        AiProcessRecord.id.in_(body.ai_process_ids),
                    )
                    .update({"post_id": post.id}, synchronize_session=False)
                )
            (
                db.query(AiProcessRecord)
                .filter(
                    AiProcessRecord.user_id == user.id,
                    AiProcessRecord.post_id.is_(None),
                    or_(
                        AiProcessRecord.output_url.in_(urls),
                        AiProcessRecord.input_url.in_(urls),
                    ),
                )
                .update({"post_id": post.id}, synchronize_session=False)
            )
            db.commit()
            db.refresh(post)
            return to_items(db, [post], user)[0]
        except IntegrityError as exc:  # 撞 num，重试
            db.rollback()
            last_error = exc

    raise HTTPException(status_code=409, detail="发布冲突，请重试") from last_error


def _guess_thumbnail(image_url: str) -> str:
    """上传接口产出 xxx.jpg + xxx_t.jpg，客户端没传缩略图时按约定推导。"""
    if image_url.endswith(".jpg"):
        return image_url[:-4] + "_t.jpg"
    return ""


# ==================== 编辑作品 ====================

@router.put("/{post_id}", response_model=PostItem)
def update_post(
    post_id: int,
    body: PostUpdateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    post = post_query(db, include_unapproved=True).filter(Post.id == post_id).first()
    if post is None:
        raise HTTPException(status_code=404, detail="作品不存在")
    if post.user_id != user.id:
        raise HTTPException(status_code=403, detail="只能编辑自己的作品")

    # 只更新调用方显式传了的字段，这样 latitude=0 也不会被误判成"没传"
    for name, value in body.model_dump(exclude_unset=True).items():
        setattr(post, name, value)

    # 文案/图片改了就要重新审核：结论可能从 rejected 变 approved（作者改好了）
    apply_review(post, db, force=True)

    db.commit()
    db.refresh(post)
    return to_items(db, [post], user)[0]


# ==================== 人工复核 ====================

@router.post("/{post_id}/review", response_model=ReviewResponse)
def review_post(
    post_id: int,
    body: ReviewRequest,
    x_review_token: str | None = Header(default=None, alias="X-Review-Token"),
    db: Session = Depends(get_db),
):
    """人工复核：管理员带 X-Review-Token 直接把作品判为通过/不通过。

    没有审核后台时，这就是"人工"的入口：可以用 curl 调，也可以在论文里
    作为"规则初审 + 人工复核"两级的证据。
    """
    if not review_token_ok(x_review_token):
        raise HTTPException(status_code=403, detail="需要有效的复核令牌")

    post = (
        db.query(Post)
        .filter(Post.id == post_id, Post.deleted_at.is_(None))
        .first()
    )
    if post is None:
        raise HTTPException(status_code=404, detail="作品不存在")

    try:
        manual_review(post, db, body.status, body.note)
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc

    return ReviewResponse(
        id=post.id,
        status=post.status,
        review_note=post.review_note or "",
        reviewed_at=datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
    )


# ==================== 删除作品（软删除） ====================

@router.delete("/{post_id}", response_model=MessageResponse)
def delete_post(
    post_id: int,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    post = post_query(db, include_unapproved=True).filter(Post.id == post_id).first()
    if post is None:
        raise HTTPException(status_code=404, detail="作品不存在")
    if post.user_id != user.id:
        raise HTTPException(status_code=403, detail="只能删除自己的作品")

    # 软删除：保留数据库行、关联互动记录与磁盘原图，确保审计可追溯且避免缓存缩略图 404。
    post.deleted_at = datetime.now()
    db.commit()
    return MessageResponse(message="作品已删除")


# ==================== 点赞 ====================

@router.post("/{post_id}/like", response_model=LikeResponse)
def toggle_like(
    post_id: int,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if post_query(db).filter(Post.id == post_id).first() is None:
        raise HTTPException(status_code=404, detail="作品不存在")

    existing = (
        db.query(Like).filter_by(user_id=user.id, post_id=post_id).first()
    )
    if existing:
        db.delete(existing)
        db.commit()
        return LikeResponse(liked=False, like_count=count_likes(db, post_id))

    db.add(Like(user_id=user.id, post_id=post_id))
    try:
        db.commit()
    except IntegrityError:
        # 并发下同一用户重复点赞，唯一索引会拦住；按"已点赞"处理
        db.rollback()
    return LikeResponse(liked=True, like_count=count_likes(db, post_id))


# ==================== 收藏 ====================

@router.post("/{post_id}/favorite", response_model=FavoriteResponse)
def toggle_favorite(
    post_id: int,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    if post_query(db).filter(Post.id == post_id).first() is None:
        raise HTTPException(status_code=404, detail="作品不存在")

    existing = (
        db.query(Favorite).filter_by(user_id=user.id, post_id=post_id).first()
    )
    if existing:
        db.delete(existing)
        db.commit()
        return FavoriteResponse(favorited=False, favorite_count=count_favorites(db, post_id))

    db.add(Favorite(user_id=user.id, post_id=post_id))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
    return FavoriteResponse(favorited=True, favorite_count=count_favorites(db, post_id))


# ==================== 评论 ====================

@router.get("/{post_id}/comments", response_model=list[CommentItem])
def get_comments(post_id: int, db: Session = Depends(get_db)):
    comments = (
        db.query(Comment)
        .options(joinedload(Comment.author))
        .filter(Comment.post_id == post_id)
        .order_by(Comment.created_at.desc())
        .all()
    )
    return [
        CommentItem(
            id=c.id,
            user_id=c.user_id,
            username=c.author.username if c.author else "已注销用户",
            avatar_url=(c.author.avatar_url or "") if c.author else "",
            content=c.content,
            created_at=c.created_at.strftime("%Y-%m-%d %H:%M:%S")
            if c.created_at
            else "",
        )
        for c in comments
    ]


@router.post("/{post_id}/comments", response_model=CommentItem)
def post_comment(
    post_id: int,
    body: CommentRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    content = body.content.strip()
    if not content:
        raise HTTPException(status_code=400, detail="评论内容不能为空")
    if len(content) > 500:
        raise HTTPException(status_code=400, detail="评论内容过长")
    if post_query(db).filter(Post.id == post_id).first() is None:
        raise HTTPException(status_code=404, detail="作品不存在")

    comment = Comment(user_id=user.id, post_id=post_id, content=content)
    db.add(comment)
    db.commit()
    db.refresh(comment)
    return CommentItem(
        id=comment.id,
        user_id=user.id,
        username=user.username,
        avatar_url=user.avatar_url or "",
        content=comment.content,
        created_at=comment.created_at.strftime("%Y-%m-%d %H:%M:%S")
        if comment.created_at
        else "",
    )