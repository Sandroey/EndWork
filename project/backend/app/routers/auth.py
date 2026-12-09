"""认证路由 — 注册 / 登录"""
from __future__ import annotations

import re
import uuid

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.auth import create_token, hash_password, verify_password
from app.database import get_db
from app.models import User
from app.schemas import AuthResponse, LoginRequest, RegisterRequest, UserData

router = APIRouter(prefix="/api/auth", tags=["auth"])

EMAIL_RE = re.compile(r"^[\w.+-]+@[\w-]+\.[\w.]{2,}$")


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


@router.post("/register", response_model=AuthResponse)
def register(body: RegisterRequest, db: Session = Depends(get_db)):
    email = body.email.strip()
    username = body.username.strip()

    if not EMAIL_RE.match(email):
        raise HTTPException(status_code=400, detail="邮箱格式不正确")
    if len(body.password) < 6:
        raise HTTPException(status_code=400, detail="密码长度至少6位")
    if len(username) < 2:
        raise HTTPException(status_code=400, detail="用户名至少2个字符")
    if db.query(User).filter(User.email == email).first():
        raise HTTPException(status_code=400, detail="邮箱已被注册")

    # account_id 由主键派生，不再用 count() 生成 ——
    # 旧实现删除用户后会复用号段，必然撞号。
    try:
        password_hash = hash_password(body.password)
    except ValueError as exc:  # 超过 bcrypt 的 72 字节上限
        raise HTTPException(status_code=400, detail=str(exc)) from exc

    user = User(
        account_id=f"T{uuid.uuid4().hex}"[:20],
        username=username,
        email=email,
        password_hash=password_hash,
        phone=body.phone,
    )
    db.add(user)
    try:
        db.flush()  # 拿到自增 id
        user.account_id = f"BW{10000 + user.id}"
        db.commit()
    except IntegrityError as exc:
        db.rollback()
        raise HTTPException(status_code=400, detail="邮箱已被注册") from exc

    db.refresh(user)
    return AuthResponse(token=create_token(user.id), user=_to_userdata(user))


@router.post("/login", response_model=AuthResponse)
def login(body: LoginRequest, db: Session = Depends(get_db)):
    user = db.query(User).filter(User.email == body.email.strip()).first()
    if user is None or not verify_password(body.password, user.password_hash):
        raise HTTPException(status_code=401, detail="邮箱或密码错误")
    return AuthResponse(token=create_token(user.id), user=_to_userdata(user))