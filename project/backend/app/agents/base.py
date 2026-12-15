"""agent 的公共契约：结果包装 + 取景框几何校验。

这些函数都是纯函数，方便单元测试——多 agent 系统里最容易出错的
不是"模型会不会答"，而是"答案能不能用"。
"""
from __future__ import annotations

import math
import time
from dataclasses import dataclass, field
from typing import Any


@dataclass
class AgentOutcome:
    """一个 agent 的一次执行结果。"""

    name: str
    ok: bool
    data: dict[str, Any] = field(default_factory=dict)
    provider: str = "local"
    note: str = ""
    latency_ms: int = 0

    def as_dict(self) -> dict[str, Any]:
        return {
            "agent": self.name,
            "ok": self.ok,
            "provider": self.provider,
            "note": self.note,
            "latency_ms": self.latency_ms,
        }


class Stopwatch:
    def __enter__(self) -> "Stopwatch":
        self._t0 = time.time()
        return self

    def __exit__(self, *exc: object) -> None:
        self.ms = self.elapsed_ms

    @property
    def elapsed_ms(self) -> int:
        # 注意：agent 往往在 with 块内部就 return 了，__exit__ 还没执行，
        # 所以这里必须实时算，不能读 __exit__ 写的字段
        return int((time.time() - getattr(self, "_t0", time.time())) * 1000)


# ==================== 取景框几何 ====================

# 我们的约定：取景框是"归一化正方形"（w == h），因为预览与照片同比例，
# 归一化坐标里同比例裁剪必然得到正方形。zoom = 1 / w。
MIN_SIDE = 0.34      # 太小等于数码变焦，画质会垮
MAX_SIDE = 1.0


def normalize_crop(raw: Any) -> tuple[float, float, float] | None:
    """把模型给的 crop 变成可用的 (left, top, side)，不合法就返回 None。"""
    if not isinstance(raw, (list, tuple)) or len(raw) != 4:
        return None
    if any(isinstance(v, bool) for v in raw):
        return None
    try:
        left, top, w, h = (float(v) for v in raw)
    except (TypeError, ValueError, OverflowError):
        return None
    if not all(math.isfinite(v) for v in (left, top, w, h)) or min(w, h) <= 0:
        return None
    # 兼容百分比，同时拒绝把像素、混合单位或非有限值变成可执行的取景框。
    if max(w, h) > 1.0:
        if min(w, h) < 2 or max(w, h) > 100:
            return None
        left, top, w, h = left / 100, top / 100, w / 100, h / 100
    if not (0 <= left < 1 and 0 <= top < 1):
        return None
    # 与提示词一致：保持原框中心，以较长边等比例扩展，避免裁掉原框上下或左右。
    side = max(MIN_SIDE, min(MAX_SIDE, max(w, h)))
    left = max(0.0, min(1.0 - side, left + (w - side) / 2))
    top = max(0.0, min(1.0 - side, top + (h - side) / 2))
    return left, top, side


def iou(a: tuple[float, float, float], b: tuple[float, float, float]) -> float:
    """两个归一化正方形取景框的交并比。"""
    ax0, ay0, aw = a
    bx0, by0, bw = b
    ax1, ay1 = ax0 + aw, ay0 + aw
    bx1, by1 = bx0 + bw, by0 + bw
    ix0, iy0 = max(ax0, bx0), max(ay0, by0)
    ix1, iy1 = min(ax1, bx1), min(ay1, by1)
    if ix1 <= ix0 or iy1 <= iy0:
        return 0.0
    inter = (ix1 - ix0) * (iy1 - iy0)
    union = aw * aw + bw * bw - inter
    return inter / union if union > 0 else 0.0


def merge_framing(
    client_crop: tuple[float, float, float] | None,
    cloud_crop: tuple[float, float, float] | None,
    min_iou: float = 0.35,
) -> tuple[tuple[float, float, float] | None, str]:
    """决定用谁的框。

    原则：**云端只能"确认或微调"端上的判断，不能凭空换一个完全不同的框**。
    实测 DeepSeek 同一张图连问三次，边长在 0.5~0.78 之间跳；
    如果直接采信，用户看到的就是"框一直在变"。所以：
      · 端上没有框 → 用云端的（总比没有强）
      · 两边都有但 IoU < min_iou → 用端上的（云端大概率在臆想）
      · 两边接近 → 用云端的（模型看的是像素，构图判断更细）
    """
    if client_crop is None and cloud_crop is None:
        return None, "none"
    if client_crop is None:
        return cloud_crop, "cloud"
    if cloud_crop is None:
        return client_crop, "client"
    # 已经找到具体主体时，全景式回答不应冲掉端上更聚焦的候选。
    if cloud_crop[2] >= 0.81 and client_crop[2] <= 0.72:
        return client_crop, "client-rejected-cloud"
    score = iou(client_crop, cloud_crop)
    if score >= min_iou:
        return cloud_crop, "merged"
    return client_crop, "client-rejected-cloud"
