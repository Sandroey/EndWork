"""应用配置 — 从 .env 读取，开发环境可直接改默认值"""
import os
from pathlib import Path

from dotenv import load_dotenv

BASE_DIR = Path(__file__).resolve().parent.parent
load_dotenv(BASE_DIR / ".env")

# ==================== MySQL 连接 ====================
DB_HOST = os.getenv("DB_HOST", "localhost")
DB_PORT = int(os.getenv("DB_PORT", "3306"))
DB_USER = os.getenv("DB_USER", "root")
DB_PASSWORD = os.getenv("DB_PASSWORD", "123456")
DB_NAME = os.getenv("DB_NAME", "mpfor200")

DATABASE_URL = (
    f"mysql+pymysql://{DB_USER}:{DB_PASSWORD}@{DB_HOST}:{DB_PORT}/{DB_NAME}?charset=utf8mb4"
)

# ==================== JWT ====================
DEFAULT_JWT_SECRET = "mpfor200-dev-secret-key-not-for-production"
JWT_SECRET = os.getenv("JWT_SECRET", DEFAULT_JWT_SECRET)
JWT_ALGORITHM = "HS256"
JWT_EXPIRE_HOURS = int(os.getenv("JWT_EXPIRE_HOURS", "168"))  # 7 天
# 生产环境下若仍使用默认密钥，启动时直接报错（见 main.py）
STRICT_SECRET_CHECK = os.getenv("STRICT_SECRET_CHECK", "false").lower() == "true"

# ==================== 上传 ====================
UPLOAD_DIR = Path(os.getenv("UPLOAD_DIR", str(BASE_DIR / "static" / "uploads")))
UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
MAX_UPLOAD_MB = int(os.getenv("MAX_UPLOAD_MB", "20"))
THUMB_LONG_EDGE = int(os.getenv("THUMB_LONG_EDGE", "512"))
FULL_LONG_EDGE = int(os.getenv("FULL_LONG_EDGE", "4096"))
# 客户端拿到的图片绝对地址前缀，例如 http://10.0.2.2:8000
PUBLIC_BASE_URL = os.getenv("PUBLIC_BASE_URL", "").rstrip("/")

# ==================== 大模型（可选，缺失时自动降级为本地规则） ====================
# 任何 OpenAI 兼容端点都可用：DashScope / 智谱 GLM / DeepSeek / Ollama ...
LLM_BASE_URL = os.getenv("LLM_BASE_URL", "").rstrip("/")
LLM_API_KEY = os.getenv("LLM_API_KEY", "")
LLM_CHAT_MODEL = os.getenv("LLM_CHAT_MODEL", "qwen-plus")
LLM_VISION_MODEL = os.getenv("LLM_VISION_MODEL", "qwen-vl-max")
LLM_TIMEOUT = int(os.getenv("LLM_TIMEOUT", "30"))
# 关闭后一律走本地规则，便于断网演示与单元测试
LLM_ENABLED = bool(LLM_BASE_URL and LLM_API_KEY) and os.getenv(
    "LLM_ENABLED", "true"
).lower() != "false"