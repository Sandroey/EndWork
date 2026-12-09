"""JWT 认证 + 密码加密 + 当前用户依赖"""
from __future__ import annotations

from datetime import datetime, timedelta, timezone

import bcrypt
import jwt
from fastapi import Depends, HTTPException, status
from fastapi.security import HTTPAuthorizationCredentials, HTTPBearer
from sqlalchemy.orm import Session

from app.config import JWT_ALGORITHM, JWT_EXPIRE_HOURS, JWT_SECRET
from app.database import get_db
from app.models import User

bearer_scheme = HTTPBearer(auto_error=False)
# bcrypt 只处理前 72 字节，bcrypt>=5 对超长输入直接抛 ValueError（表现为 500）。
# 在入口显式拦截，返回可读的 4xx。
MAX_BCRYPT_BYTES = 72
_credentials_error = HTTPException(
    status_code=status.HTTP_401_UNAUTHORIZED,
    detail="未登录或登录已过期",
    headers={"WWW-Authenticate": "Bearer"},
)


def hash_password(plain: str) -> str:
    raw = plain.encode()
    if len(raw) > MAX_BCRYPT_BYTES:
        raise ValueError(f"口令超过 {MAX_BCRYPT_BYTES} 字节（bcrypt 上限）")
    return bcrypt.hashpw(raw, bcrypt.gensalt()).decode()


def verify_password(plain: str, hashed: str) -> bool:
    try:
        return bcrypt.checkpw(plain.encode(), hashed.encode())
    except (ValueError, TypeError):
        return False


def create_token(user_id: int) -> str:
    now = datetime.now(timezone.utc)
    payload = {
        "sub": str(user_id),
        "iat": now,
        "exp": now + timedelta(hours=JWT_EXPIRE_HOURS),
    }
    return jwt.encode(payload, JWT_SECRET, algorithm=JWT_ALGORITHM)


def _decode(token: str) -> int | None:
    try:
        payload = jwt.decode(token, JWT_SECRET, algorithms=[JWT_ALGORITHM])
        return int(payload["sub"])
    except (jwt.ExpiredSignatureError, jwt.InvalidTokenError, KeyError, ValueError):
        return None


def get_current_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    db: Session = Depends(get_db),
) -> User:
    """从 Authorization: Bearer <token> 解析出当前用户"""
    if credentials is None:
        raise _credentials_error
    user_id = _decode(credentials.credentials)
    if user_id is None:
        raise _credentials_error
    user = db.get(User, user_id)
    if user is None:
        raise _credentials_error
    return user


def get_optional_user(
    credentials: HTTPAuthorizationCredentials | None = Depends(bearer_scheme),
    db: Session = Depends(get_db),
) -> User | None:
    """可选登录 —— 未携带 token 或 token 无效时返回 None（用于作品列表等）"""
    if credentials is None:
        return None
    user_id = _decode(credentials.credentials)
    if user_id is None:
        return None
    return db.get(User, user_id)