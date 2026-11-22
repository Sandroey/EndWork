"""拍摄现场的 AI 教练：把"数字"翻译成"人话"。

为什么不直接把取景画面丢给视觉模型：
    1. 相机里 12fps 的引导必须 <100ms，云端往返 1.5–2.5s 根本跟不上；
    2. 每帧上传画面既费钱又涉隐私。

所以分工是：
    · 端上（Android）算特征：主体位置、倾角、五条规则分、姿态角度差；
    · 云端（DeepSeek）只看**结构化数字**，产出可执行的短句与风格建议；
    · 云挂了、断网了，[local_coach] 用同一套阈值出话术，功能不中断。

这里只落"话术与风格"，不落像素——渲染永远在端上，保证所见即所得。
"""
from __future__ import annotations

import hashlib
import json
import re
import time
from typing import Any

from app.services import llm

# ==================== 缓存 ====================
# 相机每 3 秒问一次，画面没变时不该重复花钱：按"量化后的特征"做键，短 TTL 命中即回。
_CACHE: dict[str, tuple[float, dict[str, Any]]] = {}
CACHE_TTL = 12.0
CACHE_MAX = 256


def _cache_key(prefix: str, payload: Any) -> str:
    raw = json.dumps(payload, sort_keys=True, ensure_ascii=False, default=str)
    return prefix + ":" + hashlib.sha1(raw.encode("utf-8")).hexdigest()[:16]


def _cache_get(key: str) -> dict[str, Any] | None:
    hit = _CACHE.get(key)
    if not hit:
        return None
    stamp, value = hit
    if time.time() - stamp > CACHE_TTL:
        _CACHE.pop(key, None)
        return None
    return value


def _cache_put(key: str, value: dict[str, Any]) -> None:
    if len(_CACHE) >= CACHE_MAX:
        # 简单粗暴：清掉最早写入的一批，够用了
        for k in list(_CACHE.keys())[: CACHE_MAX // 4]:
            _CACHE.pop(k, None)
    _CACHE[key] = (time.time(), value)


def clear_cache() -> None:
    _CACHE.clear()


# ==================== 量化：让相邻帧命中同一个键 ====================
def quantize(features: dict[str, Any], mode: str, pose_deltas: dict[str, float]) -> dict[str, Any]:
    def r(value: Any, step: float) -> float:
        try:
            return round(float(value) / step) * step
        except (TypeError, ValueError):
            return 0.0

    rules = features.get("rules") or {}
    return {
        "mode": mode,
        # 主体位置量化到 5%、倾角到 0.5°、分数到 5 分：人眼分辨不出的差别不再重复请求
        "x": r(features.get("subject_x"), 0.05),
        "y": r(features.get("subject_y"), 0.05),
        "tilt": r(features.get("tilt_degrees"), 0.5),
        "score": int(r(features.get("score"), 5)),
        "rules": {k: int(r(v, 10)) for k, v in rules.items()},
        "pose": {k: round(float(v) / 10) * 10 for k, v in (pose_deltas or {}).items()},
    }


# ==================== 本地兜底 ====================
_STYLE_BY_SCENE = {
    "夜景": "夜色流光",
    "city": "城市线条",
    "城市": "城市线条",
    "portrait": "人像柔光",
    "人像": "人像柔光",
    "indoor": "室内静物",
    "室内": "室内静物",
    "landscape": "山河叙事",
    "风景": "山河叙事",
    "street": "电影街角",
    "街拍": "电影街角",
}


def local_coach(
    features: dict[str, Any],
    mode: str = "compose",
    scene: str = "",
    pose_deltas: dict[str, float] | None = None,
) -> dict[str, Any]:
    """不联网也能给出的建议：阈值与端上 `CompositionAnalyzer` 保持一致。"""
    tips: list[str] = []
    x = float(features.get("subject_x") or 0.5)
    y = float(features.get("subject_y") or 0.5)
    tilt = float(features.get("tilt_degrees") or 0.0)
    rules = features.get("rules") or {}

    def rule(name: str, default: int = 100) -> int:
        try:
            return int(rules.get(name, default))
        except (TypeError, ValueError):
            return default

    if mode == "pose" and pose_deltas:
        # 端上算好"与模板差多少度"，这里只负责说人话
        for joint, delta in sorted(pose_deltas.items(), key=lambda kv: -abs(kv[1])):
            if abs(delta) < 12:
                continue
            direction = "抬高" if delta > 0 else "放低"
            tips.append(f"{_joint_cn(joint)}再{direction}约 {abs(int(delta))}°")
            if len(tips) >= 2:
                break

    if abs(tilt) >= 0.8:
        side = "右边偏低" if tilt > 0 else "左边偏低"
        tips.append(f"地平线{side} {abs(tilt):.1f}°，{'逆' if tilt > 0 else '顺'}时针回正")

    if rule("thirds") < 70 and len(tips) < 3:
        target_x = "1/3" if x < 0.5 else "2/3"
        tips.append(f"主体在 {x * 100:.0f}%，往{target_x}交点挪一点")

    if rule("edge") < 60 and len(tips) < 3:
        tips.append("主体贴边了，退半步留出空间")

    if abs(float(features.get("balance") or 0.0)) > 0.28 and len(tips) < 3:
        balance = float(features.get("balance") or 0.0)
        tips.append("右侧偏重，左边补一点" if balance > 0 else "左侧偏重，右边补一点")

    if not tips:
        score = int(features.get("score") or 0)
        tips.append("构图稳，可以按快门了" if score >= 75 else "再找一下角度，把主体放交点上")

    style = _STYLE_BY_SCENE.get(scene.strip(), "") or (
        "夜色流光" if float(features.get("tilt_degrees") or 0) == 0 and rule("level") > 90 else "留白纪实"
    )
    return {
        "tips": tips[:3],
        "style": style,
        "confidence": 0.55,
        "provider": "local",
    }


def _joint_cn(name: str) -> str:
    table = {
        "left_arm": "左臂", "right_arm": "右臂",
        "left_elbow": "左肘", "right_elbow": "右肘",
        "left_leg": "左腿", "right_leg": "右腿",
        "head": "头部", "torso": "身体",
    }
    return table.get(name, name)


# ==================== 云端：结构化特征 → 短句 ====================
_COACH_SYSTEM = (
    "你是手机摄影现场教练。输入是相机实时算出的量化特征，不是照片。"
    "请只输出 JSON，字段："
    '{"tips":["最多3条、每条不超过22个汉字、必须是可执行动作"],"style":"风格名，不超过6个字","confidence":0到1的小数}'
    "要求：优先处理扣分最多的那一项；不要复述数字以外的废话；不要夸奖。"
)


def _strip_fence(text: str) -> str:
    text = text.strip()
    text = re.sub(r"^```(?:json)?|```$", "", text, flags=re.MULTILINE).strip()
    return text


def _sanitize(result: dict[str, Any]) -> dict[str, Any] | None:
    tips = result.get("tips")
    if not isinstance(tips, list):
        return None
    clean: list[str] = []
    for tip in tips:
        if not isinstance(tip, str):
            continue
        tip = tip.strip().strip("。；;")
        if not tip:
            continue
        if len(tip) > 40:
            tip = tip[:40]
        clean.append(tip)
        if len(clean) >= 3:
            break
    if not clean:
        return None
    style = str(result.get("style") or "").strip()[:12]
    try:
        confidence = float(result.get("confidence", 0.7))
    except (TypeError, ValueError):
        confidence = 0.7
    return {
        "tips": clean,
        "style": style,
        "confidence": max(0.0, min(1.0, confidence)),
    }


def coach(
    features: dict[str, Any],
    mode: str = "compose",
    scene: str = "",
    pose_deltas: dict[str, float] | None = None,
    timeout: float = 2.6,
) -> tuple[dict[str, Any], str, bool]:
    """返回 (结果, provider, 是否命中缓存)。

    超时或解析失败一律回落到 [local_coach]，绝不把异常抛给相机。
    """
    key = _cache_key("coach", quantize(features, mode, pose_deltas or {}))
    cached = _cache_get(key)
    if cached is not None:
        return cached, str(cached.get("provider") or "cache"), True

    local = local_coach(features, mode, scene, pose_deltas)
    if not llm.is_available():
        _cache_put(key, local)
        return local, "local", False

    payload = {
        "mode": mode,
        "scene": scene,
        "features": features,
        "pose_deltas": pose_deltas or {},
        "local_hint": local["tips"],
    }
    messages = [
        {"role": "system", "content": _COACH_SYSTEM},
        {"role": "user", "content": json.dumps(payload, ensure_ascii=False)},
    ]
    try:
        raw = llm.chat_json(messages, max_tokens=320, temperature=0.2, timeout=timeout)
        parsed = json.loads(_strip_fence(raw))
        sanitized = _sanitize(parsed)
        if sanitized is None:
            raise ValueError("空结果")
        result = {**sanitized, "provider": "remote"}
    except Exception:  # noqa: BLE001 —— 云端任何问题都不该影响拍摄
        result = local

    _cache_put(key, result)
    return result, str(result.get("provider") or "local"), False


# ==================== 云端：看图校准美学分 ====================
_AESTHETIC_SYSTEM = (
    "你是照片审美评分员。给你一张小图和一些构图量化特征，请只输出 JSON："
    '{"score":0到100的整数,"tips":["最多2条、每条不超过20字"],"style":"风格名，不超过6个字"}'
    "评分标准：主体明确、有重心、光影有层次给高分；歪、糊、杂乱、主体贴边扣分。"
    "不要因为题材不同而系统性抬高或压低分数。"
)


def aesthetic(
    image_url: str,
    features: dict[str, Any] | None = None,
    timeout: float = 8.0,
) -> tuple[dict[str, Any], str, bool]:
    """看图给分。端上已有即时分，这里只做"校准"，失败就退回端上分数。"""
    features = features or {}
    key = _cache_key("aesthetic", {"u": image_url, "f": quantize(features, "aesthetic", {})})
    cached = _cache_get(key)
    if cached is not None:
        return cached, str(cached.get("provider") or "cache"), True

    fallback_score = int(features.get("score") or 60)
    local = {
        "score": max(0, min(100, fallback_score)),
        "tips": local_coach(features)["tips"][:2],
        "style": local_coach(features)["style"],
        "provider": "local",
    }

    image_part = llm.image_part(image_url) if image_url else None
    if not llm.is_available() or image_part is None:
        _cache_put(key, local)
        return local, "local", False

    messages = [
        {"role": "system", "content": _AESTHETIC_SYSTEM},
        {
            "role": "user",
            "content": [
                {"type": "text", "text": "构图特征：" + json.dumps(features, ensure_ascii=False)},
                image_part,
            ],
        },
    ]
    try:
        raw = llm.chat_json(messages, max_tokens=300, temperature=0.1, timeout=timeout)
        parsed = json.loads(_strip_fence(raw))
        score = int(round(float(parsed.get("score", fallback_score))))
        tips = [str(t).strip() for t in (parsed.get("tips") or []) if str(t).strip()][:2]
        result = {
            "score": max(0, min(100, score)),
            "tips": tips or local["tips"],
            "style": str(parsed.get("style") or local["style"])[:12],
            "provider": "remote",
        }
    except Exception:  # noqa: BLE001
        result = local

    _cache_put(key, result)
    return result, str(result.get("provider") or "local"), False