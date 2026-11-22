"""大模型接入层 —— 任何 OpenAI 兼容端点都能用（DashScope / 智谱 / DeepSeek / Ollama）

设计原则：
  1. 云端是"锦上添花"，不是生命线。未配置 / 超时 / 报错 一律降级为本地规则，
     保证断网答辩现场也能跑完整个流程。
  2. 本地兜底必须是"确定性"的：同一张图任意次生成结果一致，
     否则论文里的实验无法复现（旧版 hash(str) 受 PYTHONHASHSEED 影响就是反例）。
  3. 对外只暴露三个语义化方法：chat / caption / plan，不泄露 HTTP 细节。
"""
from __future__ import annotations

import base64
import hashlib
import json
import logging
import re
from pathlib import Path

import requests

from app.config import (
    LLM_API_KEY,
    LLM_BASE_URL,
    LLM_CHAT_MODEL,
    LLM_ENABLED,
    LLM_DISABLE_REASONING,
    LLM_TIMEOUT,
    LLM_VISION_MODEL,
    UPLOAD_DIR,
)

logger = logging.getLogger(__name__)

PROVIDER = "dashscope" if "dashscope" in LLM_BASE_URL else ("remote" if LLM_BASE_URL else "local")


class LlmUnavailable(RuntimeError):
    """未配置或调用失败，调用方应降级。"""


# ==================== 基础调用 ====================

def is_available() -> bool:
    return LLM_ENABLED


def _post_chat(payload: dict, timeout: float | None = None) -> str:
    if not LLM_ENABLED:
        raise LlmUnavailable("LLM 未配置（LLM_BASE_URL / LLM_API_KEY 为空）")

    # 推理型模型（如 deepseek-flash）默认先输出思维链，正文会变成空串、
    # finish_reason=length。实时场景一律关掉思考，省延迟也省 token。
    model = str(payload.get("model", "")).lower()
    if LLM_DISABLE_REASONING and ("deepseek" in model or "reasoner" in model):
        payload.setdefault("reasoning_effort", "none")

    url = f"{LLM_BASE_URL}/chat/completions"
    headers = {
        "Authorization": f"Bearer {LLM_API_KEY}",
        "Content-Type": "application/json",
    }
    try:
        resp = requests.post(
            url, headers=headers, json=payload,
            timeout=timeout if timeout else LLM_TIMEOUT,
        )
    except requests.RequestException as exc:
        raise LlmUnavailable(f"网络异常: {exc}") from exc

    if resp.status_code >= 400:
        raise LlmUnavailable(f"HTTP {resp.status_code}: {resp.text[:200]}")

    try:
        data = resp.json()
        return data["choices"][0]["message"]["content"]
    except (ValueError, KeyError, IndexError) as exc:
        raise LlmUnavailable(f"响应格式异常: {resp.text[:200]}") from exc


def chat(messages: list[dict], model: str | None = None, temperature: float = 0.7) -> str:
    return _post_chat(
        {
            "model": model or LLM_CHAT_MODEL,
            "messages": messages,
            "temperature": temperature,
        }
    )


def chat_json(
    messages: list[dict],
    model: str | None = None,
    max_tokens: int = 400,
    temperature: float = 0.2,
    timeout: float | None = None,
) -> str:
    """要求模型直接输出 JSON。DeepSeek 的 json_object 模式要求 prompt 里出现 json 字样。"""
    return _post_chat(
        {
            "model": model or LLM_CHAT_MODEL,
            "messages": messages,
            "temperature": temperature,
            "max_tokens": max_tokens,
            "response_format": {"type": "json_object"},
        },
        timeout=timeout,
    )


def image_part(image_url: str) -> dict | None:
    """把服务端上传目录里的图片转成 data:image/jpeg;base64,... 供视觉模型使用。"""
    return _local_image_part(image_url)


def _local_image_part(image_url: str) -> dict | None:
    """把服务端本地图片转成 data:image/jpeg;base64,... 供视觉模型使用。"""
    if not image_url:
        return None
    name = Path(image_url).name
    path = UPLOAD_DIR / name
    if not path.is_file():
        return None
    try:
        raw = path.read_bytes()
    except OSError:
        return None
    if len(raw) > 6 * 1024 * 1024:
        return None
    b64 = base64.b64encode(raw).decode()
    return {"type": "image_url", "image_url": {"url": f"data:image/jpeg;base64,{b64}"}}


# ==================== 文案生成 ====================

_STYLE_WORDS = {
    "日系": "通透的空气感",
    "胶片": "颗粒感的老时光",
    "通透": "干净利落的光",
    "电影": "青橙分层的叙事感",
    "暗调": "克制的低照度",
    "莱卡": "扎实的黑场与暖高光",
    "富士": "鲜活的绿与青",
    "哈苏": "中画幅的层次",
}

_SCENE_WORDS = {
    "night": "夜色",
    "portrait": "人像",
    "landscape": "山野",
    "city": "城市",
    "macro": "细节",
    "food": "烟火气",
    "indoor": "室内",
    "unknown": "此刻",
}

_TEMPLATE_POOL = [
    "{place}的{scene}，{style}落在一瞬间。",
    "按下快门的那一秒，{scene}刚好{style}。",
    "在{place}，光把{scene}写得{style}。",
    "没有多余的东西，只有{scene}和{style}。",
    "{scene}被定格的时候，{place}安静了下来。",
    "这一帧{scene}，{style}，刚好够用。",
]


def _stable_seed(text: str) -> int:
    """确定性哈希 —— 与进程无关，同一输入永远同一结果。"""
    digest = hashlib.blake2b(text.encode("utf-8"), digest_size=8).digest()
    return int.from_bytes(digest, "big")


def local_captions(
    image_url: str,
    location: str = "",
    style: str = "",
    scene: str = "unknown",
    count: int = 3,
) -> list[str]:
    """无 LLM 时的确定性文案生成器。

    同一 (图片, 地点, 风格) 组合永远返回同一组文案，方便做 A/B 对比实验。
    """
    place = location or "这里"
    scene_word = _SCENE_WORDS.get(scene, _SCENE_WORDS["unknown"])
    style_word = _STYLE_WORDS.get(style, "刚刚好的光")

    seed = _stable_seed(f"{image_url}|{place}|{style}|{scene}")
    start = seed % len(_TEMPLATE_POOL)
    picks = [
        _TEMPLATE_POOL[(start + i) % len(_TEMPLATE_POOL)]
        for i in range(min(count, len(_TEMPLATE_POOL)))
    ]
    return [
        t.format(place=place, scene=scene_word, style=style_word) for t in picks
    ]


def caption(
    image_url: str,
    location: str = "",
    style: str = "",
    scene: str = "unknown",
    count: int = 3,
) -> tuple[list[str], str]:
    """返回 (候选文案列表, provider)。"""
    fallback = local_captions(image_url, location, style, scene, count)
    if not LLM_ENABLED:
        return fallback, "local"

    parts: list[dict] = [
        {
            "type": "text",
            "text": (
                "你是摄影社区的文案助手。请为这张照片写 "
                f"{count} 条中文短文案，每条不超过 24 字，风格克制、不浮夸、"
                "不使用 emoji，不要编号，每行一条。\n"
                f"已知信息：地点={location or '未知'}；滤镜风格={style or '未指定'}；场景={scene}。"
            ),
        }
    ]
    image_part = _local_image_part(image_url)
    if image_part:
        parts.append(image_part)

    try:
        text = chat(
            [{"role": "user", "content": parts}],
            model=LLM_VISION_MODEL if image_part else LLM_CHAT_MODEL,
            temperature=0.9,
        )
    except LlmUnavailable as exc:
        logger.warning("文案生成降级为本地规则: %s", exc)
        return fallback, "local"

    lines = [
        re.sub(r'^\s*[\d]+[.、)]\s*', "", ln).strip().strip('"“”')
        for ln in text.splitlines()
    ]
    lines = [ln for ln in lines if ln][:count]
    if not lines:
        return fallback, "local"
    return lines, PROVIDER


# ==================== 处理计划（Agent 规划） ====================

PLAN_SYSTEM_PROMPT = """你是移动端摄影处理规划器。根据给定的图像状态，输出一个 JSON 处理计划。

只能使用以下工具：
- auto_exposure  参数 {"target_luma": 0.35~0.55}
- auto_white_balance 参数 {}
- denoise        参数 {"level": 1~3}
- sharpen        参数 {"amount": 0.3~1.2}
- apply_filter   参数 {"style": 通透|胶片|电影|莱卡|富士|哈苏|暗调|日系, "strength": 0~1}
- upscale        参数 {"scale": 2}
- match_style    参数 {"strength": 0~1}

约束：
1. 步骤 3~6 个；
2. upscale 必须放在最后（在所有锐化之后）；
3. 每个步骤必须给 reason，用一句中文说明为什么这样做；
4. 只输出 JSON，不要 markdown 代码块，不要任何解释文字。

输出格式：
{"steps":[{"tool":"auto_exposure","args":{"target_luma":0.45},"reason":"..."}],"expected":"一句话预期效果"}"""


def plan_edit(
    stats: dict | None,
    scene: str = "",
    intent: str = "",
) -> tuple[dict, str]:
    """让 LLM 生成处理计划；不可用时返回空计划，由端侧规则引擎接手。"""
    if not LLM_ENABLED:
        return {"steps": [], "expected": ""}, "local"

    user_content = json.dumps(
        {"image_stats": stats or {}, "scene": scene, "user_intent": intent},
        ensure_ascii=False,
    )
    try:
        text = chat(
            [
                {"role": "system", "content": PLAN_SYSTEM_PROMPT},
                {"role": "user", "content": user_content},
            ],
            model=LLM_CHAT_MODEL,
            temperature=0.2,
        )
    except LlmUnavailable as exc:
        logger.warning("规划降级到端侧规则引擎: %s", exc)
        return {"steps": [], "expected": ""}, "local"

    plan = _extract_json(text)
    if not plan or not isinstance(plan.get("steps"), list):
        return {"steps": [], "expected": ""}, "local"
    return plan, PROVIDER


def _extract_json(text: str) -> dict | None:
    """容忍模型把 JSON 包在 ```json ... ``` 里。"""
    text = text.strip()
    text = re.sub(r"^```(?:json)?\s*|\s*```$", "", text, flags=re.MULTILINE).strip()
    try:
        return json.loads(text)
    except ValueError:
        match = re.search(r"\{.*\}", text, flags=re.DOTALL)
        if not match:
            return None
        try:
            return json.loads(match.group(0))
        except ValueError:
            return None


# ==================== 对话 ====================

CHAT_SYSTEM_PROMPT = """你是「留白」摄影社区的 AI 摄影助手。
你懂构图、曝光、色彩与镜头语言。回答要简短、具体、可执行，控制在 120 字内。
如果用户问到图片处理，优先建议使用 App 内的 Agent 一键处理流程。"""

_PROCESS_INTENT_KEYWORDS = (
    "处理", "修图", "美化", "增强", "调", "滤镜", "风格", "色调", "亮度", "曝光",
    "对比", "降噪", "锐化", "裁剪", "超分", "放大", "白平衡", "色彩", "饱和",
    "颗粒", "暗角", "胶片", "通透", "电影", "暗调", "莱卡", "富士", "哈苏", "日系",
    "变亮", "变暗", "提亮", "压暗", "转成", "变成", "改成", "优化", "清晰",
)


def is_processing_intent(message: str) -> bool:
    """消息是否在描述图片处理目标（决定 chat 是否附带处理计划）。"""
    return any(kw in (message or "") for kw in _PROCESS_INTENT_KEYWORDS)


def local_plan(message: str) -> list[dict]:
    """无 LLM 时的确定性处理计划：关键词 → 工具步骤。

    与 [local_reply] 同一原则 —— 断网也给出可执行的答案，且同一条指令
    任意次调用结果完全一致（论文实验可复现的要求）。
    """
    text = (message or "").strip()
    steps: list[dict] = []

    def has(*kws: str) -> bool:
        return any(k in text for k in kws)

    if has("提亮", "太暗", "变亮", "曝光不足"):
        steps.append({"tool": "auto_exposure", "args": {"target_luma": 0.45}, "reason": "画面偏暗，先整体提亮"})
    elif has("压暗", "太亮", "过曝", "变暗"):
        steps.append({"tool": "auto_exposure", "args": {"target_luma": 0.32}, "reason": "画面偏亮，先压一档曝光"})
    if has("色偏", "白平衡", "偏黄", "偏蓝", "偏色"):
        steps.append({"tool": "auto_white_balance", "args": {}, "reason": "校正色偏，恢复中性白平衡"})
    if has("降噪", "噪点", "干净"):
        steps.append({"tool": "denoise", "args": {"level": 2}, "reason": "中等强度降噪，抹平噪点"})
    if has("锐化", "清晰", "更锐"):
        steps.append({"tool": "sharpen", "args": {"amount": 0.7}, "reason": "补回高频细节，让主体更清晰"})
    style = next((s for s in ("胶片", "暗调", "通透", "电影", "莱卡", "富士", "哈苏", "日系") if s in text), None)
    if has("滤镜", "风格", "调色") and style is None:
        style = "通透"
    if style:
        steps.append({"tool": "apply_filter", "args": {"style": style, "strength": 0.65}, "reason": f"按你的要求套用「{style}」影调"})
    if has("超分", "放大", "分辨率"):
        steps.append({"tool": "upscale", "args": {"scale": 2}, "reason": "2× 超分放最后，避免放大前面步骤的残留缺陷"})
    # 排量上限与端侧 sanitize 一致：最多 6 步，且 upscale 一定在末尾
    return steps[:6]


def reply(message: str, history: list[dict] | None = None, image_url: str = "") -> tuple[str, str]:
    """Agent 对话；不可用时返回本地规则回复。"""
    if not LLM_ENABLED:
        return local_reply(message), "local"

    parts: list[dict] = [
        {
            "type": "text",
            "text": message,
        }
    ]
    image_part = _local_image_part(image_url) if image_url else None
    if image_part:
        parts.append(image_part)

    messages = [{"role": "system", "content": CHAT_SYSTEM_PROMPT}]
    for item in (history or [])[-6:]:
        role = item.get("role")
        content = item.get("content")
        if role in ("user", "assistant") and content:
            messages.append({"role": role, "content": content})
    messages.append({"role": "user", "content": parts})

    try:
        text = chat(
            messages,
            model=LLM_VISION_MODEL if image_part else LLM_CHAT_MODEL,
        )
    except LlmUnavailable as exc:
        logger.warning("对话降级为本地规则: %s", exc)
        return local_reply(message), "local"

    return text.strip() or local_reply(message), PROVIDER


_LOCAL_RULES: list[tuple[tuple[str, ...], str]] = [
    (
        ("文案", "配文", "描述", "起个名"),
        "可以直接让 Agent 用「生成文案」这一步，它会同时看图和地点。想手动调，"
        "在作品详情页点编辑即可。",
    ),
    (
        ("增强", "美化", "清晰", "锐化", "修图"),
        "建议走 Agent 一键处理：分析画面 → 自动曝光/白平衡 → 降噪 → 锐化 → 滤镜。"
        "每一步都会显示改动前后的指标。",
    ),
    (
        ("滤镜", "风格", "色调", "调色"),
        "内置 8 种影调：日系、胶片、通透、电影、暗调、莱卡、富士、哈苏。"
        "也可以用「风格参考」，把出片调子对齐到一张参考照片。",
    ),
    (
        ("构图", "拍摄", "怎么拍", "角度"),
        "三个立刻能用的小技巧：1) 把主体放在三分线交点上；"
        "2) 打开水平仪，让地平线真正水平；3) 给画面留白，别把主体撑满。",
    ),
    (
        ("超分", "分辨率", "放大", "像素"),
        "Agent 最后一步可以做 2× 超分，输出分辨率翻倍。原图越清晰，超分收益越明显。",
    ),
]


def local_reply(message: str) -> str:
    text = (message or "").strip()
    if not text:
        return "你好，我是「留白」的 AI 摄影助手。可以问我构图、曝光、调色，或让我帮你走一遍自动处理。"
    for keywords, answer in _LOCAL_RULES:
        if any(kw in text for kw in keywords):
            return answer
    return (
        "我是摄影助手。可以问我：构图建议、曝光与白平衡、滤镜风格怎么选、"
        "或者让我帮你把这张图自动处理一遍。"
    )