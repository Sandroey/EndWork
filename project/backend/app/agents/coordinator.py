"""编排器：一次请求里让多个 agent 并行干活，再合并成一个可用的结果。

合并规则（都在 [base.merge_framing] 与这里）：
    · 取景框：云端只有"和端上一致"时才被采纳，否则回退端上（防跳框）
    · 风格：云端优先，失败用规则表
    · 提示：取景 agent 的 reason 与姿势/风格的提示合并，去重，最多 3 条
    · 任何一个 agent 失败都不影响整体返回（ok 字段里逐条说明）
"""
from __future__ import annotations

import time
from concurrent.futures import Future, ThreadPoolExecutor
from typing import Any

from app.agents import framing as framing_agent
from app.agents import stylist as stylist_agent
from app.agents.base import AgentOutcome, merge_framing, normalize_crop


def _outcome(task: Future, name: str) -> AgentOutcome:
    try:
        return task.result()
    except Exception as exc:  # 任何一个 Agent 出错都不能让其余结果一起丢失
        return AgentOutcome(name, False, note=type(exc).__name__)


def compose(
    image_b64: str,
    features: dict[str, Any] | None = None,
    scene: str = "",
    client_crop: list[float] | None = None,
    mode: str = "compose",
    pose_deltas: dict[str, float] | None = None,
    prefer: str = "balanced",
    subject_hint: list[float] | None = None,
) -> dict[str, Any]:
    """并行跑取景 / 风格（姿势模式额外跑姿势），返回合并结果。"""
    features = features or {}
    started = time.time()

    client_tuple = None
    if isinstance(client_crop, (tuple, list)) and len(client_crop) in (3, 4):
        client_tuple = normalize_crop([*client_crop[:3], client_crop[2]] if len(client_crop) == 3 else client_crop)

    outcomes: list[AgentOutcome] = []
    with ThreadPoolExecutor(max_workers=3) as pool:
        # 云端主导（prefer=cloud）：只发图，不传任何端上估计，避免把模型"锚"在我们的框上
        cloud_only = prefer == "cloud"
        framing_future = pool.submit(
            framing_agent.run,
            image_b64,
            None if cloud_only else {**features, "scene": scene},
            use_hints=not cloud_only,
            subject_hint=subject_hint,
        )
        style_future = pool.submit(stylist_agent.run_style, features, scene)
        pose_future = (
            pool.submit(stylist_agent.run_pose, pose_deltas or {})
            if mode in ("pose", "both")
            else None
        )

        framing_out = _outcome(framing_future, "framing")
        style_out = _outcome(style_future, "stylist")
        pose_out = _outcome(pose_future, "pose") if pose_future else None

    outcomes.append(framing_out)
    outcomes.append(style_out)
    if pose_out:
        outcomes.append(pose_out)

    # ---------- 取景框合并 ----------
    cloud_crop = normalize_crop(framing_out.data.get("crop")) if framing_out.ok else None
    # 合并策略由调用方指定：
    #   balanced（默认）→ 云端只能微调，IoU < 0.35 就回退端上（防跳框）
    #   cloud          → 云端主导，只要 crop 合法就用它；端上只做兜底
    if prefer == "cloud":
        if cloud_crop is not None:
            chosen, source = cloud_crop, "cloud"
        else:
            chosen, source = (client_tuple, "client-fallback") if client_tuple else (None, "none")
    else:
        chosen, source = merge_framing(client_tuple, cloud_crop)

    framing_payload: dict[str, Any] | None = None
    if chosen is not None:
        left, top, side = chosen
        zoom = round(1.0 / max(side, 0.01), 1)
        # 采纳云端时用它的 reason；否则用端上的框 + 中性描述
        reason = ""
        if source in ("cloud", "merged") and framing_out.ok:
            reason = str(framing_out.data.get("reason") or "")
        framing_payload = {
            "crop": [round(left, 4), round(top, 4), round(side, 4), round(side, 4)],
            "zoom": min(3.2, max(1.0, zoom)),
            "source": source,
            "reason": reason,
        }

    # ---------- 文字提示 ----------
    tips: list[str] = []
    if framing_payload and framing_payload["reason"]:
        tips.append(framing_payload["reason"])
    if pose_out and pose_out.ok:
        tips.extend(pose_out.data.get("tips") or [])
    dedup: list[str] = []
    for tip in tips:
        if tip and tip not in dedup:
            dedup.append(tip)

    return {
        "framing": framing_payload,
        # 注意：风格 agent 失败时会给出规则表兜底，那个值也要用——
        # ok 表示"云端答没答"，不等于"有没有结果"
        "style": (style_out.data.get("style") or ""),
        "tips": dedup[:3],
        "agents": [o.as_dict() for o in outcomes],
        "latency_ms": int((time.time() - started) * 1000),
        "provider": "remote" if any(o.provider == "remote" and o.ok for o in outcomes) else "local",
    }
