"""pytest 夹具：每个测试会话用一个全新的测试库 + 临时上传目录

运行方式（在 backend/ 目录下）：
    pytest tests -v
    pytest tests -v -k upload
"""
from __future__ import annotations

import os
import re
import shutil
import sys
import tempfile
from pathlib import Path

import pytest

BACKEND_DIR = Path(__file__).resolve().parent.parent
PROJECT_ROOT = BACKEND_DIR.parent
SCHEMA_SQL = PROJECT_ROOT / "database" / "schema.sql"
SEED_SQL = PROJECT_ROOT / "database" / "seed.sql"

TEST_DB = os.getenv("TEST_DB_NAME", "mpfor200_pytest")

# ---- 必须在 import app 之前设置环境变量 ----
_TMP_UPLOAD = Path(tempfile.mkdtemp(prefix="mpfor200_upload_"))
os.environ["DB_NAME"] = TEST_DB
os.environ["UPLOAD_DIR"] = str(_TMP_UPLOAD)
os.environ["PUBLIC_BASE_URL"] = "http://testserver"
os.environ["LLM_ENABLED"] = "false"  # 单元测试一律走本地规则，保证可复现
# 单元测试绝不能打到真实的大模型/生图服务（.env 里配了真 Key）：
# 清空 ARK Key，否则 /api/ai/edit 之类会真的出图并产生费用。
os.environ["ARK_API_KEY"] = ""
os.environ["AUTO_CREATE_TABLES"] = "false"
os.environ.setdefault("JWT_SECRET", "pytest-secret")
# 复核令牌没有默认值，测试里显式给一个
os.environ.setdefault("REVIEW_TOKEN", "pytest-review-token")
# 测试用更小的像素上限：便于用 1600x1200 的图验证"解压炸弹"拦截（真实默认 50MP）
os.environ.setdefault("MAX_UPLOAD_PIXELS", "1000000")

sys.path.insert(0, str(BACKEND_DIR))


def _split_sql(sql: str) -> list[str]:
    sql = re.sub(r"--[^\n]*", "", sql)
    return [s.strip() for s in sql.split(";") if s.strip()]


def _build_database() -> None:
    import pymysql

    conn = pymysql.connect(
        host=os.getenv("DB_HOST", "localhost"),
        port=int(os.getenv("DB_PORT", "3306")),
        user=os.getenv("DB_USER", "root"),
        password=os.getenv("DB_PASSWORD", "123456"),
        charset="utf8mb4",
    )
    cur = conn.cursor()
    cur.execute(f"DROP DATABASE IF EXISTS `{TEST_DB}`")
    for path in (SCHEMA_SQL, SEED_SQL):
        text = path.read_text(encoding="utf-8").replace("mpfor200", TEST_DB)
        for stmt in _split_sql(text):
            cur.execute(stmt)
    conn.commit()
    conn.close()


@pytest.fixture(scope="session", autouse=True)
def database():
    try:
        _build_database()
    except Exception as exc:  # noqa: BLE001
        pytest.skip(f"无法连接 MySQL，跳过集成测试: {exc}")
    yield
    shutil.rmtree(_TMP_UPLOAD, ignore_errors=True)


@pytest.fixture(scope="session")
def client():
    from fastapi.testclient import TestClient

    from app.main import app

    with TestClient(app) as c:
        yield c


@pytest.fixture(scope="session")
def auth_headers(client):
    """种子用户 Mori / 123456"""
    resp = client.post(
        "/api/auth/login",
        json={"email": "mori@example.com", "password": "123456"},
    )
    assert resp.status_code == 200, resp.text
    token = resp.json()["token"]
    return {"Authorization": f"Bearer {token}"}


@pytest.fixture(scope="session")
def sample_jpeg(tmp_path_factory) -> bytes:
    """生成一张有梯度的 640x480 JPEG，用于上传测试。"""
    from PIL import Image

    img = Image.new("RGB", (640, 480))
    px = img.load()
    for y in range(480):
        for x in range(640):
            px[x, y] = (x % 256, y % 256, (x + y) % 256)
    path = tmp_path_factory.mktemp("img") / "sample.jpg"
    img.save(path, "JPEG", quality=90)
    return path.read_bytes()