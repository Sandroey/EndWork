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

# ==================== 审核 ====================
# 人工复核令牌：POST /api/posts/{id}/review 必须带请求头 X-Review-Token
# 默认值只用于本地开发；部署时请在 .env 里改成随机串
REVIEW_TOKEN = os.getenv("REVIEW_TOKEN", "dev-review-token")

# ==================== 上传 ====================
# 注意：必须用 or 兜底。.env 里写 `UPLOAD_DIR=`（空串）时，os.getenv 的默认值
# 不会生效，Path("") 会解析成当前目录，图片就落到 backend/ 根目录、
# 而 /static/uploads 静态挂载读不到 —— 表现为上传成功但图片全部 404。
UPLOAD_DIR = Path(
    os.getenv("UPLOAD_DIR", "").strip() or str(BASE_DIR / "static" / "uploads")
)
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
# DeepSeek 的 flash 系列默认会先吐思维链：实时接口等不起，而且 max_tokens 会被推理吃光，
# 正文直接是空串。后端统一在这里关掉，调用方不需要关心。
LLM_DISABLE_REASONING = os.getenv("LLM_DISABLE_REASONING", "true").lower() == "true"
# 关闭后一律走本地规则，便于断网演示与单元测试
LLM_ENABLED = bool(LLM_BASE_URL and LLM_API_KEY) and os.getenv(
    "LLM_ENABLED", "true"
).lower() != "false"

# ==================== 图片生成 / 修图（火山方舟 AgentPlan · Seedream 5.0）====================
# 注意：AgentPlan 套餐走独立路径 /api/plan/v3，不是后付费的 /api/v3；
# 拿套餐 Key 去请求 /api/v3 会一律返回 401 AuthenticationError。
ARK_PLAN_BASE = os.getenv("ARK_PLAN_BASE", "https://ark.cn-beijing.volces.com/api/plan/v3").rstrip("/")
ARK_API_KEY = os.getenv("ARK_API_KEY", "")
# 模型 ID 用连字符写法（官方 skill 的规范形式）
ARK_IMAGE_MODEL = os.getenv("ARK_IMAGE_MODEL", "doubao-seedream-5-0-flash")
ARK_IMAGE_MODEL_PRO = os.getenv("ARK_IMAGE_MODEL_PRO", "doubao-seedream-5-0-pro")
# Pro 出 2K 图实测要 70 秒以上，超时给足
ARK_IMAGE_TIMEOUT = int(os.getenv("ARK_IMAGE_TIMEOUT", "300"))
ARK_ENABLED = bool(ARK_API_KEY)