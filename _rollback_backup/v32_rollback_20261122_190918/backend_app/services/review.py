"""作品审核：规则初审 + 人工复核（幂等，可离线跑）

为什么要有这一层：
    任务书要求"作品搜索与审核状态流转"。如果没有审核，`status` 只是一个
    永远等于 approved 的字段；有了这一层，一篇作品的生命周期是

        pending ──规则通过──▶ approved
            │
            └──规则拦截──▶ rejected（带原因，作者可见、可改后重新提交）
        approved/rejected ──人工复核（X-Review-Token）──▶ 任意

设计取舍：
    1. 规则是**确定性**的：同样的作品，反复审核得到同样的结论，
       论文里可以直接拿来做可复现实验；
    2. 审核不依赖大模型：断网也能跑，符合"降级后仍可用"的要求；
    3. 拒绝原因写进 review_note，作者在详情页能看到"为什么没过"。
"""
from __future__ import annotations

import re
from datetime import datetime, timedelta

from sqlalchemy.orm import Session

from app.models import Post

# 疑似导流 / 广告 / 联系方式的词与形态
BANNED_PATTERNS = [
    r"微信", r"威信", r"vx", r"wx号", r"加我", r"私聊", r"代购", r"接单", r"兼职",
    r"QQ群", r"扣扣", r"手机号", r"电话\s*[:：]?\s*\d", r"1[3-9]\d{9}",
    r"https?://", r"www\.", r"\.com\b", r"扫码", r"二维码",
]

# 规则结论
APPROVED = "approved"
REJECTED = "rejected"
PENDING = "pending"


def _text_of(post: Post) -> str:
    return " ".join(
        filter(None, [(post.description or "").strip(), (post.ai_caption or "").strip()])
    )


def review_reason(post: Post, db: Session | None = None) -> tuple[str, str]:
    """返回 (status, note)。纯函数式：只读传入的 post 与可选 db。"""
    if not (post.image_url or "").strip():
        return REJECTED, "缺少图片地址"

    text = _text_of(post)
    for pattern in BANNED_PATTERNS:
        if re.search(pattern, text, flags=re.IGNORECASE):
            return REJECTED, f"文案含疑似广告/联系方式（命中规则 {pattern}）"

    if len(text) > 500:
        return REJECTED, "文案超过 500 字，请精简后重新提交"

    width = post.pixel_width or 0
    height = post.pixel_height or 0
    if width and height and (width < 200 or height < 200):
        return REJECTED, f"图片尺寸过小（{width}×{height}）"

    # 重复发布：同一作者 10 分钟内用同一张图再发一次
    if db is not None:
        since = datetime.now() - timedelta(minutes=10)
        duplicated = (
            db.query(Post.id)
            .filter(
                Post.user_id == post.user_id,
                Post.image_url == post.image_url,
                Post.id != post.id,
                Post.created_at >= since,
                Post.deleted_at.is_(None),
            )
            .first()
        )
        if duplicated:
            return REJECTED, "疑似重复发布（10 分钟内同一张图）"

    return APPROVED, "规则审核通过"


def apply_review(post: Post, db: Session, force: bool = False) -> tuple[str, str]:
    """跑一次规则审核并把结论写回 post。`force` 用于人工复核后仍要走一遍规则校验。"""
    status, note = review_reason(post, db)
    post.status = status
    post.review_note = note
    if status == APPROVED or force:
        db.add(post)
    return status, note


def manual_review(post: Post, db: Session, status: str, note: str) -> Post:
    """人工复核：只接受 approved / rejected，note 最长 200 字。"""
    if status not in (APPROVED, REJECTED):
        raise ValueError("status 只能是 approved 或 rejected")
    post.status = status
    post.review_note = (note or "").strip()[:200] or (
        "人工复核通过" if status == APPROVED else "人工复核未通过"
    )
    db.add(post)
    db.commit()
    db.refresh(post)
    return post