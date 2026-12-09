"""MPfor200 / 留白 后端入口 (v3)

变更要点：
  · 挂载 /static 静态目录，上传的图片才能被访问
  · 新增 upload 路由
  · create_all 只在 DEBUG 下作为兜底；生产以 database/schema.sql 为唯一真相
  · 增加 /healthz，DB 不通时能立刻看出来
"""
from __future__ import annotations

import logging
import os

from fastapi import FastAPI
from fastapi.middleware.cors import CORSMiddleware
from fastapi.staticfiles import StaticFiles
from sqlalchemy import text

from app.config import (
    DEFAULT_JWT_SECRET,
    JWT_SECRET,
    LEGACY_REVIEW_TOKEN,
    REVIEW_TOKEN,
    STRICT_SECRET_CHECK,
    UPLOAD_DIR,
)
from app.database import engine
from app.routers import agents
from app.routers import ai, auth, posts, search, upload, users

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
)
logger = logging.getLogger(__name__)

if STRICT_SECRET_CHECK and JWT_SECRET == DEFAULT_JWT_SECRET:
    raise RuntimeError(
        "JWT_SECRET 仍是开发默认值，生产环境必须通过环境变量覆盖后才能启动"
    )

# 人工复核令牌没有默认值：宁可起不来，也不要挂一个公开的默认口令。
if not REVIEW_TOKEN:
    raise RuntimeError(
        "REVIEW_TOKEN 未配置：请在 backend/.env 里设置一个随机串"
        "（人工复核接口 /api/posts/{id}/review 需要它）"
    )
if STRICT_SECRET_CHECK and REVIEW_TOKEN == LEGACY_REVIEW_TOKEN:
    raise RuntimeError(
        "REVIEW_TOKEN 仍是旧的默认值 dev-review-token，请换成随机串后再启动"
    )

# 开发期兜底：SQLite / 全新 MySQL 没有表时自动建表。
# 生产环境请执行 database/schema.sql（唯一真相）并把 AUTO_CREATE_TABLES 设为 false。
if os.getenv("AUTO_CREATE_TABLES", "true").lower() == "true":
    try:
        from app.database import Base

        Base.metadata.create_all(bind=engine)
    except Exception as exc:  # 数据库没起来也应该能打开 /docs 排查
        logger.warning("自动建表跳过（数据库不可用）: %s", exc)

app = FastAPI(
    title="留白 · 摄影社区 API",
    description="基于数字图像智能处理与智能 Agent 的移动端应用 — 用户 / 作品 / 社交 / Agent",
    version="3.0.0",
)

# 安卓端 + 调试页；生产请收紧到具体域名。
# 注意 allow_origins=["*"] 与 allow_credentials=True 在 CORS 规范里互斥，
# 这里用正则匹配而不是通配符，既方便局域网调试又不违反规范。
app.add_middleware(
    CORSMiddleware,
    allow_origin_regex=r"http://(localhost|127\.0\.0\.1|192\.168\.\d+\.\d+|10\.\d+\.\d+\.\d+):\d+",
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)

# 把上传目录直接挂到 /static/uploads —— 这样无论 UPLOAD_DIR 指向哪里
# （生产是 backend/static/uploads，测试用临时目录）URL 都保持一致。
app.mount(
    "/static/uploads",
    StaticFiles(directory=str(UPLOAD_DIR)),
    name="uploads",
)

app.include_router(auth.router)
app.include_router(users.router)
app.include_router(posts.router)
app.include_router(search.router)
app.include_router(ai.router)
app.include_router(agents.router)
app.include_router(upload.router)


@app.get("/")
def root():
    return {"message": "留白 API is running", "docs": "/docs"}


@app.get("/healthz")
def healthz():
    try:
        with engine.connect() as conn:
            conn.execute(text("SELECT 1"))
        return {"status": "ok", "database": "up"}
    except Exception as exc:
        return {"status": "degraded", "database": "down", "error": str(exc)}