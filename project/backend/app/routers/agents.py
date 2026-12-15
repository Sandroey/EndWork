"""多 agent 编排接口。

和 `/api/ai/coach` 的区别：
  · coach 是"一段文字建议"，纯文本，便宜；
  · 这里是"一次协作"：取景 agent 看图给框、风格 agent 给风格、姿势 agent 给动作，
    编排器合并后返回一个可以直接驱动界面的结果。
"""
from __future__ import annotations

from typing import Annotated

from fastapi import APIRouter, Depends
from pydantic import BaseModel, Field
from sqlalchemy.orm import Session

from app.agents import coordinator
from app.auth import get_current_user
from app.database import get_db
from app.models import AiProcessRecord, User

router = APIRouter(prefix="/api/agent", tags=["agent"])


class Features(BaseModel):
    subject_x: float = 0.5
    subject_y: float = 0.5
    tilt_degrees: float = 0.0
    score: int = 0
    rules: dict[str, int] = Field(default_factory=dict)


class ComposeRequest(BaseModel):
    image_b64: str = ""
    features: Features = Field(default_factory=Features)
    scene: str = ""
    client_crop: list[float] | None = None
    mode: str = "compose"
    pose_deltas: dict[str, float] = Field(default_factory=dict)
    pose_options: list[Annotated[str, Field(min_length=1, max_length=20)]] = Field(
        default_factory=list, max_length=12
    )
    # balanced = 端上主导（云端只微调）；cloud = 云端主导
    prefer: str = "balanced"
    # 用户点选的主体位置（归一化），有值时云端构图要围绕它
    subject_hint: list[float] | None = None


class Framing(BaseModel):
    crop: list[float] = Field(default_factory=list)
    zoom: float = 1.0
    source: str = "none"
    reason: str = ""


class StandingArea(BaseModel):
    surface: str
    zone: list[float]
    height: float
    feet_y: float | None = None


class PoseSuggestion(BaseModel):
    name: str
    x: float = Field(ge=0.30, le=0.70)
    ground: StandingArea | None = None


class ComposeResponse(BaseModel):
    framing: Framing | None = None
    pose: PoseSuggestion | None = None
    style: str = ""
    tips: list[str] = Field(default_factory=list)
    agents: list[dict] = Field(default_factory=list)
    latency_ms: int = 0
    provider: str = "local"


@router.post("/compose", response_model=ComposeResponse)
def compose(
    body: ComposeRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    result = coordinator.compose(
        image_b64=body.image_b64,
        features=body.features.model_dump(),
        scene=body.scene,
        client_crop=body.client_crop,
        mode=body.mode,
        pose_deltas=body.pose_deltas,
        pose_options=body.pose_options,
        prefer=body.prefer,
        subject_hint=body.subject_hint,
    )
    framing = result.get("framing")
    tips = result.get("tips", [])
    # 多智能体协同审计落库（不影响实时取景响应）
    try:
        db.add(
            AiProcessRecord(
                user_id=user.id,
                process_type="agent_compose",
                params={
                    "mode": body.mode,
                    "prefer": body.prefer,
                    "scene": body.scene,
                    "agents": result.get("agents", []),
                    "framing_source": framing.get("source", "") if isinstance(framing, dict) else "",
                },
                result_text="；".join(tips[:2]) if tips else result.get("style", ""),
                api_provider=str(result.get("provider", "local"))[:30],
                status="success",
                duration_ms=int(result.get("latency_ms", 0) or 0),
            )
        )
        db.commit()
    except Exception:  # noqa: BLE001
        db.rollback()

    return ComposeResponse(
        framing=Framing(**framing) if framing else None,
        pose=result.get("pose"),
        style=result.get("style", ""),
        tips=tips,
        agents=result.get("agents", []),
        latency_ms=result.get("latency_ms", 0),
        provider=result.get("provider", "local"),
    )
