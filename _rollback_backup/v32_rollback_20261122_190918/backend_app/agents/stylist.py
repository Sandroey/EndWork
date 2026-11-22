"""风格 agent 与姿势 agent。

这两个都不需要像素：
  · 风格看的是"场景 + 构图分"，输出一句风格名，用于相机上的小标签；
  · 姿势看的是"端上算出的关节角度差"，输出一句人话提示。

拆开的好处是它们可以并行、可以各自降级，也不占视觉模型的额度。
"""
from __future__ import annotations

import json
from typing import Any

from app.agents.base import AgentOutcome, Stopwatch
from app.services import llm

# 场景 → 风格兜底表：模型不可用时用这张表，保证相机上永远有东西显示
STYLE_TABLE = {
    "夜景": "夜色流光",
    "城市": "城市线条",
    "街拍": "电影街角",
    "人像": "人像柔光",
    "室内": "室内静物",
    "风景": "山河叙事",
    "食物": "暖调食记",
}

_JOINT_CN = {
    "left_arm": "左臂", "right_arm": "右臂",
    "left_elbow": "左肘", "right_elbow": "右肘",
    "left_leg": "左腿", "right_leg": "右腿",
    "head": "头部", "torso": "身体",
}


def _local_style(features: dict[str, Any], scene: str) -> str:
    for key, value in STYLE_TABLE.items():
        if key and key in (scene or ""):
            return value
    score = int(features.get("score") or 0)
    return "留白纪实" if score >= 70 else "随手记录"


def run_style(features: dict[str, Any], scene: str = "", timeout: float = 3.0) -> AgentOutcome:
    with Stopwatch() as sw:
        fallback = _local_style(features, scene)
        if not llm.is_available():
            return AgentOutcome("stylist", False, {"style": fallback}, provider="local",
                                note="未配置模型，用规则表", latency_ms=sw.elapsed_ms)
        payload = {
            "scene": scene,
            "score": features.get("score"),
            "subject": [features.get("subject_x"), features.get("subject_y")],
            "rules": features.get("rules"),
        }
        messages = [
            {"role": "system", "content":
                '你是摄影风格顾问。只输出 JSON：{"style":"不超过6个汉字"}。不要解释。'},
            {"role": "user", "content": json.dumps(payload, ensure_ascii=False)},
        ]
        try:
            obj = json.loads(llm.chat_json(messages, max_tokens=40, temperature=0.3, timeout=timeout))
            style = str(obj.get("style") or "").strip()[:8]
        except Exception as exc:  # noqa: BLE001
            return AgentOutcome("stylist", False, {"style": fallback}, provider="remote",
                                note=f"失败: {exc}", latency_ms=sw.elapsed_ms)
        if not style:
            return AgentOutcome("stylist", False, {"style": fallback}, provider="remote",
                                note="空结果", latency_ms=sw.elapsed_ms)
        return AgentOutcome("stylist", True, {"style": style}, provider="remote",
                            note="cloud", latency_ms=sw.elapsed_ms)


def run_pose(pose_deltas: dict[str, float], timeout: float = 3.0) -> AgentOutcome:
    """关节角度差 → 一句人话。阈值 12°，太小的差别说了等于噪音。"""
    with Stopwatch() as sw:
        wants = {
            k: v for k, v in (pose_deltas or {}).items()
            if isinstance(v, (int, float)) and abs(float(v)) >= 12
        }
        if not wants:
            return AgentOutcome("pose", True, {"tips": [], "targets": pose_deltas or {}},
                                note="偏差在阈值内", latency_ms=sw.elapsed_ms)

        # 规则版：先给出"最该改的一个"，模型可用时再让它润色
        joint = max(wants.items(), key=lambda kv: abs(float(kv[1])))[0]
        delta = float(wants[joint])
        local_tip = f"{_JOINT_CN.get(joint, joint)}再{'抬高' if delta > 0 else '放低'}约 {abs(int(delta))}°"
        tips = [local_tip]
        provider = "local"
        if llm.is_available():
            payload = {"deltas": wants, "rule_hint": local_tip}
            messages = [
                {"role": "system", "content":
                    '你是拍照姿势指导。只输出 JSON：{"tips":["最多2条，每条不超过18字"]}。'},
                {"role": "user", "content": json.dumps(payload, ensure_ascii=False)},
            ]
            try:
                obj = json.loads(llm.chat_json(messages, max_tokens=120, temperature=0.4, timeout=timeout))
                cloud = [str(t).strip()[:24] for t in (obj.get("tips") or []) if str(t).strip()][:2]
                if cloud:
                    tips = cloud
                    provider = "remote"
            except Exception:  # noqa: BLE001 —— 保留规则版
                pass
        return AgentOutcome("pose", True, {"tips": tips, "targets": pose_deltas},
                            provider=provider, latency_ms=sw.elapsed_ms)