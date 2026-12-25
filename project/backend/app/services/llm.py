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
from typing import Callable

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
    network_hint,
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
        raise LlmUnavailable(f"网络异常: {exc}{network_hint(str(exc))}") from exc

    if resp.status_code >= 400:
        raise LlmUnavailable(f"HTTP {resp.status_code}: {resp.text[:200]}")

    try:
        data = resp.json()
        content = data["choices"][0]["message"]["content"]
    except (ValueError, KeyError, IndexError) as exc:
        raise LlmUnavailable(f"响应格式异常: {resp.text[:200]}") from exc
    if not isinstance(content, str) or not content.strip():
        raise LlmUnavailable("模型返回空白内容")
    return content


def chat(
    messages: list[dict],
    model: str | None = None,
    temperature: float = 0.7,
    max_tokens: int | None = None,
) -> str:
    payload: dict = {
        "model": model or LLM_CHAT_MODEL,
        "messages": messages,
        "temperature": temperature,
    }
    if max_tokens is not None:
        payload["max_tokens"] = max_tokens
    return _post_chat(payload)


def _read_tool_stream(response: requests.Response, on_text: Callable[[str], None]) -> dict:
    """合并流中的工具参数。只转发正文，模型的内部推理字段不进入界面或记录。"""
    text = ""
    calls: dict[int, dict] = {}
    finished = False
    try:
        for raw in response.iter_lines(chunk_size=1):
            if not raw.startswith(b"data:"):
                continue
            data = raw[5:].strip()
            if data == b"[DONE]":
                finished = True
                break
            packet = json.loads(data)
            if packet.get("error"):
                raise LlmUnavailable("上游生成中断")
            choices = packet.get("choices") or []
            if not choices:
                continue
            choice = choices[0]
            delta = choice.get("delta") or {}
            finished |= bool(choice.get("finish_reason"))
            for item in delta.get("tool_calls") or []:
                entry = calls.setdefault(int(item.get("index", 0)), {
                    "type": "function", "id": "", "function": {"name": "", "arguments": ""}
                })
                if item.get("id"):
                    entry["id"] = item["id"]
                for key in ("name", "arguments"):
                    entry["function"][key] += (item.get("function") or {}).get(key) or ""
            if delta.get("content"):
                text += delta["content"]
                if not calls:
                    on_text(text)
    except (ValueError, TypeError, AttributeError, IndexError) as exc:
        raise LlmUnavailable("无法读取对话流") from exc
    if not finished or not (calls or text.strip()):
        raise LlmUnavailable("对话流未正常结束")
    return {"role": "assistant", "content": text, "tool_calls": [calls[i] for i in sorted(calls)]}


def chat_with_tools(
    messages: list[dict],
    tools: list[dict],
    model: str | None = None,
    temperature: float = 0.45,
    max_tokens: int = 850,
    timeout: float | None = None,
    on_text: Callable[[str], None] | None = None,
) -> dict:
    """调用支持 OpenAI-compatible Function Calling 的对话接口，返回完整 assistant message。"""
    if not LLM_ENABLED:
        raise LlmUnavailable("LLM 未配置（LLM_BASE_URL / LLM_API_KEY 为空）")

    chosen_model = model or LLM_CHAT_MODEL
    payload: dict = {
        "model": chosen_model,
        "messages": messages,
        "tools": tools,
        "temperature": temperature,
        "max_tokens": max_tokens,
    }
    if LLM_DISABLE_REASONING and ("deepseek" in chosen_model.lower() or "reasoner" in chosen_model.lower()):
        payload.setdefault("reasoning_effort", "none")

    url = f"{LLM_BASE_URL}/chat/completions"
    headers = {
        "Authorization": f"Bearer {LLM_API_KEY}",
        "Content-Type": "application/json",
    }
    try:
        if on_text is not None:
            with requests.post(url, headers=headers, json={**payload, "stream": True},
                               timeout=timeout or LLM_TIMEOUT, stream=True) as response:
                if response.ok:
                    if "application/json" in response.headers.get("content-type", "").lower():
                        try:
                            return response.json()["choices"][0]["message"]
                        except (ValueError, KeyError, IndexError) as exc:
                            raise LlmUnavailable("上游未返回有效消息") from exc
                    return _read_tool_stream(response, on_text)
                if response.status_code not in (400, 422):
                    raise LlmUnavailable(f"HTTP {response.status_code}")
        resp = requests.post(
            url, headers=headers, json=payload,
            timeout=timeout if timeout else LLM_TIMEOUT,
        )
    except requests.RequestException as exc:
        raise LlmUnavailable(f"网络异常: {exc}{network_hint(str(exc))}") from exc

    if resp.status_code >= 400:
        raise LlmUnavailable(f"HTTP {resp.status_code}: {resp.text[:200]}")

    try:
        data = resp.json()
        msg = data["choices"][0]["message"]
    except (ValueError, KeyError, IndexError) as exc:
        raise LlmUnavailable(f"响应格式异常: {resp.text[:200]}") from exc

    content = msg.get("content") or ""
    tool_calls = msg.get("tool_calls") or []
    if not tool_calls and (not isinstance(content, str) or not content.strip()):
        raise LlmUnavailable("模型返回空白内容")
    return msg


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
    "原图": "不加修饰的真实",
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

_TONE_ALIASES = {
    "minimal": "minimal",
    "极简留白": "minimal",
    "留白极简": "minimal",
    "poetic": "poetic",
    "胶片诗意": "poetic",
    "诗意胶片": "poetic",
    "documentary": "documentary",
    "城市纪实": "documentary",
    "纪实": "documentary",
    "technical": "technical",
    "专业参数": "technical",
    "摄影解说": "technical",
}

_TONE_POOLS = {
    "minimal": [
        "{place}，留白。",
        "一束光，{place}的{scene}。",
        "少即是多，{scene}刚好。",
        "{place}此刻，只有光影和呼吸。",
        "安静的{scene}，不必多言。",
        "删繁就简，留下{style}。",
    ],
    "poetic": [
        "风经过{place}时，把{scene}染成{style}。",
        "时间在{place}慢了半拍，光影替记忆落款。",
        "一卷未完的胶片，收下{place}温柔的{scene}。",
        "把{scene}折进光里，{style}像一封旧信。",
        "黄昏与微风路过{place}，留下{style}的注脚。",
        "光在{scene}上短暂停泊，世界安静得像首诗。",
    ],
    "documentary": [
        "{place}现场记录：{scene}与流动的日常。",
        "街角的一瞬，{place}以{style}呈现真实。",
        "不摆拍，只记录{place}此刻正在发生的{scene}。",
        "穿过人群按下快门，{place}的{scene}自有温度。",
        "纪实切片：{place}，光影与生活秩序交错。",
        "把镜头对准日常，{scene}里藏着城市的呼吸。",
    ],
    "technical": [
        "控制高光过渡，以{style}凸显{place}{scene}的层次。",
        "明暗反差克制，保留暗部细节与{scene}的空气透视。",
        "冷暖分离色调勾勒纵深，{place}的{scene}立体通透。",
        "依托三分构图收束视线，{style}强化主体质感。",
        "中灰阶过渡细腻，{scene}的光比与色彩张力均衡。",
        "低噪点纯净影调，忠实还原{place}现场的光线方向。",
    ],
}

_TONE_PROMPTS = {
    "minimal": "文风要求：极简留白，短句克制，留有呼吸感，每条 8~16 字。",
    "poetic": "文风要求：胶片诗意，温柔含蓄，注重光影与时间意象，每条 14~24 字。",
    "documentary": "文风要求：城市纪实，冷静真实、有现场观察感，不煽情，每条 14~24 字。",
    "technical": "文风要求：专业摄影解说，结合光影层次、影调、构图或色彩关系简评，每条 16~26 字。",
}


def _normalize_tone(tone: str) -> str:
    return _TONE_ALIASES.get((tone or "").strip().lower(), _TONE_ALIASES.get((tone or "").strip(), ""))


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
    tone: str = "",
    seed: int = 0,
) -> list[str]:
    """无 LLM 时的确定性文案生成器。

    同一 (图片, 地点, 风格, 语气, 批次) 组合永远返回同一组文案，方便做 A/B 对比实验。
    """
    place = location or "这里"
    scene_word = _SCENE_WORDS.get(scene, _SCENE_WORDS["unknown"])
    style_word = _STYLE_WORDS.get(style, "刚刚好的光")
    norm_tone = _normalize_tone(tone)
    pool = _TONE_POOLS.get(norm_tone, _TEMPLATE_POOL)

    base_key = f"{image_url}|{place}|{style}|{scene}"
    if norm_tone:
        base_key += f"|{norm_tone}"
    base_seed = _stable_seed(base_key)
    start = (base_seed + max(0, int(seed)) * count) % len(pool)
    picks = [
        pool[(start + i) % len(pool)]
        for i in range(min(count, len(pool)))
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
    tone: str = "",
    seed: int = 0,
) -> tuple[list[str], str]:
    """返回 (候选文案列表, provider)。"""
    fallback = local_captions(image_url, location, style, scene, count, tone=tone, seed=seed)
    if not LLM_ENABLED:
        return fallback, "local"

    norm_tone = _normalize_tone(tone)
    tone_hint = _TONE_PROMPTS.get(norm_tone, "风格克制、不浮夸，每条不超过 24 字。")
    retry_hint = f"\n这是第 {seed + 1} 批生成，请换一个全新观察角度，避免与常见套话重复。" if seed > 0 else ""

    parts: list[dict] = [
        {
            "type": "text",
            "text": (
                "你是摄影社区「留白」的文案助手。请为这张照片写 "
                f"{count} 条中文短文案，不使用 emoji，不要编号，每行一条。\n"
                f"{tone_hint}\n"
                f"已知信息：地点={location or '未知'}；滤镜风格={style or '未指定'}；场景={scene}。"
                f"{retry_hint}"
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
- apply_filter   参数 {"style": 原图|通透|胶片|电影|莱卡|富士|哈苏|暗调|日系, "strength": 0~1}
                 （style=原图 表示用户明确不要滤镜，此时不要输出这一步）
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
        "默认是「原图」不套滤镜；想上色时有 8 种影调：日系、胶片、通透、电影、暗调、莱卡、富士、哈苏。"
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


# ==================== 自动滤镜筛选 + 即梦微调提示词（DeepSeek / 视觉模型） ====================

_DEFAULT_FILTER_CANDIDATES: list[dict[str, str]] = [
    {"id": "S01", "label": "原图", "desc": "保留原始色彩"},
    {"id": "S02", "label": "电影青灰", "desc": "冷青灰阴影 · 凝实黑位"},
    {"id": "S03", "label": "电影暖调", "desc": "暖色高光 · 冷色阴影"},
    {"id": "S04", "label": "日系清新", "desc": "明亮低反差 · 青白清爽"},
    {"id": "S05", "label": "韩系柔和", "desc": "柔和米白 · 明亮肤色"},
    {"id": "S06", "label": "暗黑胶片", "desc": "低曝光 · 深黑与单色颗粒"},
    {"id": "S07", "label": "复古胶片", "desc": "暖黄褪色 · 抬黑与胶片颗粒"},
    {"id": "S08", "label": "富士胶片", "desc": "青绿层次 · 克制蓝色"},
    {"id": "S09", "label": "港风夜景", "desc": "浓郁朱红 · 蓝影暖灯"},
    {"id": "S10", "label": "黑金质感", "desc": "深黑背景 · 暖金高光"},
    {"id": "S14", "label": "清透日光", "desc": "明亮清透 · 自然暖光"},
    {"id": "S15", "label": "森系青绿", "desc": "蓝绿森林 · 克制冷色"},
    {"id": "S16", "label": "暖金夕阳", "desc": "暖金高光 · 橙黄通透"},
    {"id": "S17", "label": "黑白经典", "desc": "中性灰阶 · 扎实黑位"},
    {"id": "F-01", "label": "Leica 人像质感", "desc": "自然肤色 · 柔亮微反差"},
    {"id": "P-05", "label": "胶片 250D", "desc": "青灰天空 · 蜂蜜金高光"},
    {"id": "P-09", "label": "经典铬", "desc": "纪实冷青灰 · 橄榄绿"},
    {"id": "P-10", "label": "蓝调时刻", "desc": "深蓝环境 · 保留已有暖光"},
]

FILTER_RECOMMEND_SYSTEM_PROMPT = """你是资深摄影后期调色总监。请仔细观察用户提供的照片缩略图与画面统计特征，从给定候选滤镜列表中选出最契合当前场景光影、主体和氛围的唯一一款滤镜，并写出给即梦 5.5 摄影精修的针对性微调提示词。
只输出严格 JSON：
{"look_id":"候选中的id","reason":"不超过22字中文说明为何适合此画面","tweak_prompt":"20~55字中文微调要求，聚焦明暗、高光、阴影、噪点、局部色温与肤色/材质保护"}
硬性要求：
1) look_id 必须严格来自候选列表；若画面本身色彩与光影已极佳或需要纯写实记录，可选 S14 或 S01；
2) tweak_prompt 只能做写实摄影后期微调（曝光、反差、高光压制、暗部细节、去灰雾、克制色温），严禁出现动漫、油画、水彩、插画、赛博朋克、重绘、添加物体、换背景等改画风或改构图词语。"""


def _local_recommend_filter(
    stats: dict | None,
    candidates: list[dict[str, str]],
) -> dict[str, str]:
    s = stats or {}
    luma = float(s.get("mean_luma") or 0.45)
    contrast = float(s.get("contrast") or 0.22)
    noise = float(s.get("noise") or 0.015)
    by_id = {c["id"]: c for c in candidates}

    def pick(preferred_id: str, reason: str, tweak: str) -> dict[str, str]:
        chosen = by_id.get(preferred_id) or (candidates[0] if candidates else {"id": "S14", "label": "清透日光"})
        return {
            "look_id": chosen["id"],
            "look_label": chosen["label"],
            "reason": reason,
            "tweak_prompt": tweak,
        }

    if luma < 0.26:
        return pick(
            "P-10" if "P-10" in by_id else "S09",
            "暗光夜色层次丰富，适合冷蓝暗部与暖灯分离",
            "抑制暗部彩噪与灰雾，保留灯光高光层次，黑位扎实不死黑。",
        )
    if luma > 0.66 and contrast < 0.22:
        return pick(
            "S04",
            "画面明亮柔和，适合日系清新通透影调",
            "轻微压住亮部防过曝，拉开中灰与细节层次，保持干净通透。",
        )
    if contrast > 0.30:
        return pick(
            "S02" if noise > 0.03 else "P-05",
            "画面光比鲜明，适合电影感层次收束高光",
            "柔和收住高光肩部并打开暗部轮廓，减少硬反差与暗处杂色。",
        )
    return pick(
        "S14",
        "光线均衡自然，适合清透日光增强通透与质感",
        "去除轻微灰雾，适度提升画面通透度与立体层次，保持原色自然准确。",
    )


def recommend_filter(
    image_b64: str = "",
    stats: dict | None = None,
    candidates: list[dict] | None = None,
    intent: str = "",
) -> tuple[dict[str, str], str]:
    """用缩略图 + 画面指标调用 DeepSeek / 视觉模型筛选最合适滤镜与微调提示词。"""
    normalized: list[dict[str, str]] = []
    for item in (candidates or []):
        cid = str(item.get("id") or "").strip()
        label = str(item.get("label") or "").strip()
        desc = str(item.get("desc") or "").strip()
        if cid and label:
            normalized.append({"id": cid, "label": label, "desc": desc})
    if not normalized:
        normalized = list(_DEFAULT_FILTER_CANDIDATES)

    by_id = {c["id"]: c for c in normalized}
    by_label = {c["label"]: c for c in normalized}
    fallback = _local_recommend_filter(stats, normalized)

    if not LLM_ENABLED:
        return fallback, "local"

    catalog_text = "\n".join(
        f"- {c['id']} | {c['label']}：{c['desc']}" for c in normalized
    )
    user_text = (
        f"画面统计指标：{json.dumps(stats or {}, ensure_ascii=False)}\n"
        + (f"用户补充意图：{intent.strip()}\n" if intent and intent.strip() else "")
        + f"候选滤镜列表：\n{catalog_text}\n"
        + "请根据图片实际内容返回 JSON。"
    )

    clean_b64 = (image_b64 or "").strip()
    if clean_b64.startswith("data:"):
        clean_b64 = clean_b64.split(",", 1)[-1]

    raw = ""
    used_provider = PROVIDER
    try:
        if clean_b64:
            messages = [
                {"role": "system", "content": FILTER_RECOMMEND_SYSTEM_PROMPT},
                {
                    "role": "user",
                    "content": [
                        {"type": "text", "text": user_text},
                        {"type": "image_url", "image_url": {"url": f"data:image/jpeg;base64,{clean_b64}"}},
                    ],
                },
            ]
            raw = chat_json(
                messages,
                model=LLM_VISION_MODEL,
                max_tokens=260,
                temperature=0.2,
                timeout=12.0,
            )
    except LlmUnavailable as exc:
        logger.warning("视觉模型滤镜筛选不可用，尝试文本模型：%s", exc)
        raw = ""

    if not raw:
        try:
            messages = [
                {"role": "system", "content": FILTER_RECOMMEND_SYSTEM_PROMPT},
                {"role": "user", "content": user_text},
            ]
            raw = chat_json(
                messages,
                model=LLM_CHAT_MODEL,
                max_tokens=240,
                temperature=0.2,
                timeout=10.0,
            )
        except LlmUnavailable as exc:
            logger.warning("滤镜筛选降级为本地规则：%s", exc)
            return fallback, "local"

    parsed = _extract_json(raw)
    if not isinstance(parsed, dict):
        return fallback, "local"

    raw_id = str(parsed.get("look_id") or parsed.get("id") or "").strip()
    raw_label = str(parsed.get("look_label") or parsed.get("label") or "").strip()
    matched = by_id.get(raw_id) or by_label.get(raw_label)
    if not matched:
        return fallback, "local"

    reason = str(parsed.get("reason") or "").strip()[:48] or fallback["reason"]
    tweak = str(parsed.get("tweak_prompt") or "").strip()[:140]
    # 防止大模型输出触碰即梦画风红线的词
    try:
        from app.services import style_guard

        if tweak and style_guard.detect_style_intent(tweak):
            tweak = fallback["tweak_prompt"]
    except Exception:  # noqa: BLE001
        pass

    return {
        "look_id": matched["id"],
        "look_label": matched["label"],
        "reason": reason,
        "tweak_prompt": tweak or fallback["tweak_prompt"],
    }, used_provider
