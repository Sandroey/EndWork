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
    "2) zoom 是相对当前视野的放大倍率（1.1~2.9），应约等于 1/较长边；"
    "3) 判断依据是画面本身：主体是什么、主体在哪、哪里的留白更好、哪些边缘该去掉；"
    "4) 选一个具体且值得拉近的主体，优先 1.5~2.4 倍，主体占满或没有明确焦点才轻裁，较长边最多 0.909；"
    "5) score 是你对当前画面构图的评分（0~100）。"
)

# 端上主导：优先保护主体完整，最少轻裁到 1.1 倍。
SYSTEM_BALANCED = (
    "你是手机摄影取景指导。会给你一张预览图和端上粗测的构图特征，"
    "请复核取景，保留完整主体和必要留白。只输出 JSON："
    '{"crop":[left,top,width,height],"zoom":数字,"score":0-100,"reason":"不超过20字"}'
    "crop 是画面内的归一化坐标（0~1），按中心与较长边等比例裁切，zoom = 1/较长边（1.1~2.5）。"
    "先找一个清楚可辨的视觉中心，如单个物件、建筑局部、远处景物或光影交汇处。"
    "以它为中心去掉两侧干扰，优先 1.5~2.4 倍，主体宜占取景框约六成。"
    "只有主体已占满或无明确焦点才轻裁，较长边最多 0.909。"
    "reason 点名所选主体，不给出移动方向或具体倍率，由相机根据实时位置引导。"
)


def _strip(text: str) -> str:
    return re.sub(r"^```(?:json)?|```$", "", text.strip(), flags=re.MULTILINE).strip()


def _standing_area(value: Any) -> dict[str, Any] | None:
    """仅接受近处可到达的连续地面。不把无纹理区域、桌面或未知类别当成地面。"""
    if not isinstance(value, dict) or value.get("surface") not in ("floor", "path", "grass", "sand"):
        return None
    zone = value.get("zone")
    if not isinstance(zone, list) or len(zone) != 4 or value.get("clear") is not True:
        return None
    height = value.get("height")
    if any(type(v) not in (int, float) or not 0 <= v <= 1 for v in [*zone, height]):
        return None
    left, top, right, bottom = zone
    if right - left < 0.16 or bottom - top < 0.055 or bottom < 0.64 or top > 0.90:
        return None
    if not 0.28 <= height <= 0.86 or bottom - height < 0.055:
        return None
    return {"surface": value["surface"], "zone": zone, "height": height}


def _vision(image_b64: str, system: str, text: str, timeout: float) -> dict:
    messages = [
        {"role": "system", "content": system},
        {"role": "user", "content": [
            {"type": "text", "text": text},
            {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + image_b64}},
        ]},
    ]
    raw = llm.chat_json(messages, model=llm.LLM_VISION_MODEL, max_tokens=260, temperature=0.0, timeout=timeout)
    result = json.loads(_strip(raw))
    return result if isinstance(result, dict) else {}


def portrait(image_b64: str, options: list[str], has_person: bool) -> AgentOutcome:
    """一次视觉推断只决定动作和落脚点。有人时位置由锁定帧的真实骨骼决定。"""
    with Stopwatch() as sw:
        if not image_b64 or not options or not llm.is_available():
            return AgentOutcome("portrait", False, note="使用本地动作")
        system = (
            "你是人像摄影师。先在当前实景中预想人物入镜后的效果，结合光线、景深、空间和动作幅度，"
            "从给定候选中选一个自然可行的动作，照抄原名。保持机位和整个原画面。仅输出 JSON "
            '{"name":"动作名","x":0.5,"ground":null}。坐标均为原图左上角起的 0~1 比例。'
        )
        if has_person:
            system += "人物已经入镜，保持原位，优先选择四肢方向、肩胯角度、景别最接近的动作。ground 必须为 null。"
        else:
            system += (
                "空景默认 ground 为 null。地面必须可从前景走到、平整、清晰可见。禁止墙面、玻璃、家具、"
                "桌床椅、水面、车道、斜坡、栏杆外、遮挡处和远处无法到达的空白。"
                "根据周围物体和透视估计身高，检查头顶留白、身体两侧空间和双脚支撑。"
                "只有整个站立区域无障碍且双脚在同一片可见地面上才给出 "
                '"ground":{"surface":"floor|path|grass|sand","clear":true,"reachable":true,'
                '"zone":[左,上,右,下],"feet_y":鞋底纵坐标,"height":人物高度}。'
                "zone 四角与内部均须为地面，x 是双脚中心横坐标，须在 0.30~0.70，双脚离区域边缘留有余量。"
                "空间不足时仍选一个动作，ground 为 null。"
            )
        try:
            obj = _vision(image_b64, system, "候选动作 " + json.dumps(options, ensure_ascii=False), 2.8)
        except Exception as exc:
            return AgentOutcome("portrait", False, provider="remote", note=type(exc).__name__, latency_ms=sw.elapsed_ms)
        if obj.get("name") not in options:
            return AgentOutcome("portrait", False, provider="remote", note="无有效候选", latency_ms=sw.elapsed_ms)
        pose = {"name": obj["name"], "x": 0.5}
        x, raw = obj.get("x"), obj.get("ground")
        if not has_person and type(x) in (int, float) and 0.30 <= x <= 0.70:
            pose["x"] = x
            site = _standing_area(raw)
            if site and raw.get("reachable") is True:
                left, top, right, bottom = site["zone"]
                y = raw.get("feet_y")
                if (type(y) in (int, float) and left + 0.04 <= x <= right - 0.04
                        and max(0.62, top + 0.015, site["height"] + 0.045) <= y <= min(0.95, bottom - 0.015)):
                    pose["ground"] = {**site, "feet_y": y}
        return AgentOutcome("portrait", True, {"pose": pose}, provider="remote", latency_ms=sw.elapsed_ms)


def run(
    image_b64: str,
    features: dict[str, Any] | None = None,
    timeout: float = 4.5,
    use_hints: bool = True,
    subject_hint: list[float] | None = None,
    pose_options: list[str] | None = None,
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
                system += "人像构图需保留所有人的头部与头顶留白，尽量保留可见四肢，合照只轻裁。"
            text = "端上粗测：" + json.dumps(hint, ensure_ascii=False) + "\n请复核并给出取景框。"
        else:
            system = SYSTEM_CLOUD
            text = "请判断这张画面的最佳取景，并给出保留区域、放大倍率与理由。"

        if pose_options:
            system += (
                '在同一个 JSON 增加 "pose":{"name":"候选动作原名","x":0.5}。'
                "优先匹配现有人物姿态和景别。有人时 x 是建议裁切后的人物横坐标，尽量保持其原位。"
            )
            if not subject_hint:
                system += (
                    "空景中先判断人是否真的能站在这里。x 改指原图中双脚中心的横坐标，范围 0.30 到 0.70。"
                    "默认 pose.ground 为 null。墙、柜子、桌椅、床、台面、水面、玻璃、车道、陡坡、"
                    "远景和被遮挡的地面都不能站人，留白不能作为站立依据。"
                    "只有明确看得到与前景相通的平坦地面、双脚可落地、整个人有足够空间且无遮挡时才返回"
                    ' pose.ground={"surface":"floor|path|grass|sand","clear":true,'
                    '"zone":[左,上,右,下],"height":人物高度}。'
                    "zone 是原图中完全位于可站立地面内的矩形，四个角都必须在同一地面。"
                    "坐标和人物高度均以裁切前的预览图归一化，根据透视估计身高。"
                    "不确定时仍推荐动作，但 ground 必须为 null。"
                )
            text += "\n已按骨骼和景别筛选的候选动作：" + json.dumps(pose_options, ensure_ascii=False)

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

        try:
            obj = _vision(image_b64, system, text, timeout)
        except Exception as exc:  # noqa: BLE001 —— 模型问题一律降级
            return AgentOutcome("framing", False, provider="remote", note=f"调用失败: {exc}", latency_ms=sw.elapsed_ms)

        pose = obj.get("pose") if isinstance(obj, dict) else None
        recommendation = None
        if isinstance(pose, dict) and pose_options and pose.get("name") in pose_options:
            x = pose.get("x")
            if isinstance(x, (int, float)) and 0.30 <= x <= 0.70:
                recommendation = {"name": pose["name"], "x": round(x, 3)}
                if not subject_hint and (ground := _standing_area(pose.get("ground"))) is not None:
                    recommendation["ground"] = ground
        crop = normalize_crop(obj.get("crop")) if isinstance(obj, dict) else None
        if crop is None:
            return AgentOutcome("framing", False, {"pose": recommendation}, provider="remote",
                                note="crop 不合法", latency_ms=sw.elapsed_ms)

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
                "pose": recommendation,
            },
            provider="remote",
            note="cloud",
            latency_ms=sw.elapsed_ms,
        )
