"""取景 agent：看图给出"更好的取景框"。

这是整条链路里唯一需要**像素**的 agent。输入是客户端压好的锁定帧预览图，输出归一化方形框 + 倍率 + 一句理由。

为什么不让它直接给"像素坐标"：模型对绝对像素不敏感，
归一化 + 方形约束能把输出空间压到 3 个数，校验也简单（见 base.normalize_crop）。
"""
from __future__ import annotations

import json
import re
from typing import Any

from app.agents.base import AgentOutcome, Stopwatch, normalize_crop
from app.services import llm

# 云端主导：不给端上的任何数字，模型自己看、自己判断
SYSTEM_CLOUD = (
    "你是一名资深摄影指导。你会看到一张手机取景画面（竖幅）。"
    "请像真正的摄影师那样决定：这张照片应该怎么取景？"
    "只输出 JSON："
    '{"crop":[left,top,width,height],"zoom":数字,"score":0,"subject":"一句话",'
    '"rule":"thirds|center|negative-space","reason":"不超过24字"}'
    "要求："
    "1) crop 是归一化坐标(0~1)，表示你建议保留的画面区域；宽高可不相等，"
    "我会按它的中心与较长边做等比裁切；"
    "2) zoom 是相对当前视野的放大倍率（1.0~3.0），应约等于 1/较长边；"
    "3) 判断依据是画面本身：主体是什么、主体在哪、哪里的留白更好、哪些边缘该去掉；"
    "4) 如果当前构图已经很好、不需要调整，就返回接近整幅的 crop（较长边 ≥0.92）"
    "并在 reason 里说明为什么已经够好——不要为了裁而裁；"
    "5) score 是你对当前画面构图的评分（0~100）。"
)

# 端上主导：优先保护主体完整，允许模型建议保持原视野。
SYSTEM_BALANCED = (
    "你是手机摄影取景指导。会给你一张预览图和端上粗测的构图特征，"
    "请复核取景，保留完整主体和必要留白。只输出 JSON："
    '{"crop":[left,top,width,height],"zoom":数字,"score":0-100,"reason":"不超过20字"}'
    "crop 是画面内的归一化坐标（0~1），按中心与较长边等比例裁切，zoom = 1/较长边（1.0~2.5）。"
    "没有明显改进、主体不明确或裁切会切到重要内容时，返回 [0,0,1,1]。"
    "reason 只解释画面，不给出移动方向或具体倍率，由相机根据实时位置引导。"
)


def _strip(text: str) -> str:
    return re.sub(r"^```(?:json)?|```$", "", text.strip(), flags=re.MULTILINE).strip()


def run(
    image_b64: str,
    features: dict[str, Any] | None = None,
    timeout: float = 2.8,
    use_hints: bool = True,
    subject_hint: list[float] | None = None,
) -> AgentOutcome:
    """use_hints=False 表示"完全交给云端"：只发图，不发端上的任何数字。"""
    features = features or {}
    with Stopwatch() as sw:
        if not image_b64 or not llm.is_available():
            return AgentOutcome("framing", False, provider="local", note="未配置视觉模型或无图", latency_ms=sw.elapsed_ms)

        if use_hints:
            hint = {
                "subject_x": features.get("subject_x"),
                "subject_y": features.get("subject_y"),
                "tilt_degrees": features.get("tilt_degrees"),
                "score": features.get("score"),
            }
            system = SYSTEM_BALANCED
            if features.get("scene") == "人像":
                system += "人像构图需保留所有人的头部与头顶留白，合照保持原取景。不要推测关节角度。"
            text = "端上粗测：" + json.dumps(hint, ensure_ascii=False) + "\n请复核并给出取景框。"
        else:
            system = SYSTEM_CLOUD
            text = "请判断这张画面的最佳取景，并给出保留区域、放大倍率与理由。"

        # 主体参考点可能来自手选或本地人脸检测，不根据显著性推测肢体动作。
        if subject_hint and len(subject_hint) >= 2:
            try:
                sx, sy = float(subject_hint[0]), float(subject_hint[1])
                text += (
                    f"\n注意：主体参考点的归一化坐标约 ({sx:.2f}, {sy:.2f})。"
                    "请把这个主体作为构图核心：它必须完整保留，并放在三分点或中心附近。"
                )
            except (TypeError, ValueError):
                pass

        messages = [
            {"role": "system", "content": system},
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": text},
                    {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + image_b64}},
                ],
            },
        ]
        try:
            raw = llm.chat_json(
                messages, model=llm.LLM_VISION_MODEL, max_tokens=260, temperature=0.0, timeout=timeout
            )
            obj = json.loads(_strip(raw))
        except Exception as exc:  # noqa: BLE001 —— 模型问题一律降级
            return AgentOutcome("framing", False, provider="remote", note=f"调用失败: {exc}", latency_ms=sw.elapsed_ms)

        crop = normalize_crop(obj.get("crop")) if isinstance(obj, dict) else None
        if crop is None:
            return AgentOutcome("framing", False, provider="remote", note="crop 不合法", latency_ms=sw.elapsed_ms)

        left, top, side = crop
        zoom = round(1.0 / side, 1)
        try:
            score = int(round(float(obj.get("score", 0))))
        except (TypeError, ValueError, OverflowError):
            score = 0
        reason = str(obj.get("reason") or "").strip()[:40]

        return AgentOutcome(
            "framing",
            True,
            data={
                "crop": [left, top, side, side],
                "zoom": zoom,
                "score": max(0, min(100, score)),
                "reason": reason,
                "subject": str(obj.get("subject") or "")[:30],
                "rule": str(obj.get("rule") or "")[:20],
            },
            provider="remote",
            note="cloud",
            latency_ms=sw.elapsed_ms,
        )
