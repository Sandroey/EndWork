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
# 默认开启：漏配 JWT_SECRET 时宁可起不来，也不要带着仓库里公开的默认密钥上线。
# 本地确实要用默认值时显式写 STRICT_SECRET_CHECK=false。
STRICT_SECRET_CHECK = os.getenv("STRICT_SECRET_CHECK", "true").lower() == "true"

# ==================== 审核 ====================
# 人工复核令牌：POST /api/posts/{id}/review 必须带请求头 X-Review-Token。
# 没有默认值 —— 未配置时 main.py 会拒绝启动（以前默认 "dev-review-token"，
# 等于把一个已知口令挂在了公网接口上）。
REVIEW_TOKEN = os.getenv("REVIEW_TOKEN", "").strip()
LEGACY_REVIEW_TOKEN = "dev-review-token"

# ==================== 上传 ====================
# 注意：必须用 or 兜底。.env 里写 `UPLOAD_DIR=`（空串）时，os.getenv 的默认值
# 不会生效，Path("") 会解析成当前目录，图片就落到 backend/ 根目录、
# 而 /static/uploads 静态挂载读不到 —— 表现为上传成功但图片全部 404。
UPLOAD_DIR = Path(
    os.getenv("UPLOAD_DIR", "").strip() or str(BASE_DIR / "static" / "uploads")
)
UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
MAX_UPLOAD_MB = int(os.getenv("MAX_UPLOAD_MB", "20"))
# 像素上限（默认 60MP）。体积上限挡不住解压炸弹：20MB 的 PNG 可以解出上亿像素。
# 取 60MP 是因为产品自己有 50.33MP（6144×8192）的成片档位，卡 50MP 会把它自己挡住；
# 服务端自己生成的大图（200MP 超分）走 load_image(allow_huge=True) 显式豁免。
MAX_UPLOAD_PIXELS = int(os.getenv("MAX_UPLOAD_PIXELS", "60000000"))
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

# ==================== 图片生成 / 修图（火山方舟按量付费 · Seedream 5.5）====================
# 统一使用按量付费标准接口：{ARK_PLAN_BASE}/images/generations -> https://ark.cn-beijing.volces.com/api/v3/images/generations
# 同时兼容 ARK_BASE_URL 与旧变量名 ARK_PLAN_BASE。
ARK_PLAN_BASE = (
    os.getenv("ARK_BASE_URL")
    or os.getenv("ARK_PLAN_BASE")
    or "https://ark.cn-beijing.volces.com/api/v3"
).rstrip("/")
ARK_API_KEY = os.getenv("ARK_API_KEY", "")
# 全部生图与修图统一使用按量付费模型 doubao-seedream-5-5-261028
ARK_IMAGE_MODEL = os.getenv("ARK_IMAGE_MODEL", "doubao-seedream-5-5-261028")
ARK_IMAGE_MODEL_PRO = os.getenv("ARK_IMAGE_MODEL_PRO", "doubao-seedream-5-5-261028")
ARK_IMAGE_TIMEOUT = int(os.getenv("ARK_IMAGE_TIMEOUT", "300"))
ARK_ENABLED = bool(ARK_API_KEY)


# ==================== 出站代理 ====================
# 本机开着 Clash / FlClash 时，系统环境变量 HTTPS_PROXY 会指向 127.0.0.1:7890。
# 代理一关，requests 就会去连这个已经不存在的端口，报：
#   ProxyError('Unable to connect to proxy', ... 127.0.0.1:7890 ...)
# 调用方把它包装成「生图失败: 网络异常」，用户看到的是「AI 挂了 / Key 丢了」，
# 但真实原因是出站请求压根没发出去。DeepSeek 与火山方舟都在国内，直连最稳，
# 所以这里把 AI 域名从代理里摘掉（合并进 NO_PROXY，不覆盖已有的值）。
def _exclude_hosts_from_proxy(base_urls: list[str]) -> None:
    from urllib.parse import urlparse

    hosts: list[str] = []
    for raw in base_urls:
        if not raw:
            continue
        # 既接受完整 URL（https://api.deepseek.com/v1），也接受裸域名（volces.com）：
        # urlparse("volces.com").hostname 是 None，直接用它会把裸域名整条漏掉。
        host = urlparse(raw).hostname or raw.strip().strip("/").lower()
        if host and host not in hosts:
            hosts.append(host)
    if not hosts:
        return
    current = os.getenv("NO_PROXY") or os.getenv("no_proxy") or ""
    parts = [p.strip() for p in current.split(",") if p.strip()]
    for host in hosts:
        if host not in parts:
            parts.append(host)
    merged = ",".join(parts)
    os.environ["NO_PROXY"] = merged
    os.environ["no_proxy"] = merged


_exclude_hosts_from_proxy(
    [
        LLM_BASE_URL,
        ARK_PLAN_BASE,
        # 生图接口返回的是 TOS 对象存储的签名链接（ark-acg-cn-beijing.tos-cn-beijing.volces.com），
        # 下载结果图是第二个请求，同样必须绕开代理，所以按域名后缀一起豁免。
        "volces.com",
        "deepseek.com",
    ]
)


def network_hint(message: str) -> str:
    """把「连不上代理」翻译成人话，避免被误判成 API Key 失效。"""
    text = (message or "").lower()
    if "proxy" in text and "127.0.0.1" in text:
        return "（本机代理未开启：请求被转发到 127.0.0.1 的代理端口，请启动代理或清掉 HTTPS_PROXY）"
    if "timed out" in text or "timeout" in text:
        return "（请求超时：检查网络，或把该域名加入 NO_PROXY 直连）"
    return ""