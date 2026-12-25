"""AI / Agent 路由 (v3)

相比 v2 的改动：
  · /enhance 不再原样返回入参 —— 服务端做真实的图像增强（Pillow）并返回新图片 URL
  · /caption 接入视觉大模型；未配置时走确定性本地模板（可复现，不是 hash 随机）
  · /chat 接入对话模型；未配置时走本地规则
  · 新增 /plan 供 Agent 规划阶段使用
  · 每条记录写入 duration_ms，直接作为论文性能表的数据来源
"""
from __future__ import annotations

import asyncio
import json
import logging
import math
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Callable

from fastapi import APIRouter, Depends, File, Form, HTTPException, UploadFile
from fastapi.responses import StreamingResponse
from PIL import Image, ImageEnhance, ImageFilter
from sqlalchemy.orm import Session, sessionmaker
from starlette.concurrency import run_in_threadpool

from app.auth import get_current_user
from app.config import UPLOAD_DIR
from app.database import get_db
from app.models import AiProcessRecord, User
from app.schemas import (
    AiAgentRunReportRequest,
    AiCaptionRequest,
    AiCaptionResponse,
    AiChatRequest,
    AiChatResponse,
    AiEnhanceRequest,
    AiEnhanceResponse,
    AiPlanRequest,
    AiPlanResponse,
    AiRecommendFilterRequest,
    AiRecommendFilterResponse,
)
from app.schemas import (  # noqa: F811 —— 教练相关 schema
    AestheticRequest,
    AestheticResponse,
    CoachRequest,
    CoachResponse,
)
from app.schemas import (  # noqa: F811 —— 生图 / 修图
    AiEditRequest,
    AiGenerateRequest,
    AiImageResult,
)
from app.schemas import (  # noqa: F811 —— 自然语言编辑
    AgentEditRequest,
    AgentEditResponse,
)
from app.schemas import (  # noqa: F811 —— 多帧超分 & 端云夜景 RAW
    AiNightRawResult,
    AiSuperResJobStatus,
    AiSuperResRequest,
    AiSuperResResult,
)
from app.services import agent_edit
from app.services import coach as coach_service
from app.services import genimg, learned_sr, multiframe, photo_assistant, raw_night, style_guard
from app.services import llm
from app.services.images import save_bytes, store_bgr_fast, store_image

logger = logging.getLogger(__name__)

router = APIRouter(prefix="/api/ai", tags=["ai"])

# 50MP/200MP 高算力超分并发闸门与轻量异步任务表：
# 同一时刻仅允许 1 个超分作业执行，避免多并发触发 3~4GB 峰值内存 OOM。
_SR_SEMAPHORE = threading.Semaphore(1)
_SR_EXECUTOR = ThreadPoolExecutor(max_workers=1, thread_name_prefix="superres")
_SR_LOCK = threading.Lock()
_SR_JOBS: dict[str, dict] = {}
_SR_MAX_JOBS = 32

# enhance_type -> 中文说明，供前端 Agent 时间线展示
ENHANCE_NOTES = {
    "enhance": "自动增强：对比度 / 亮度 / 锐度",
    "upscale": "放大：Lanczos 重采样 + 轻锐化",
    "colorize": "色彩饱和度提升",
    "style": "按风格调色",
}

# 风格 -> 饱和度 / 对比度 / 亮度 调整系数（服务端兜底版本）
STYLE_PRESETS = {
    # 原图：不套任何影调，避免"用户选了原图，服务端兜底却又给它上色"
    "原图": (1.0, 1.0, 1.0),
    "日系": (0.85, 0.95, 1.08),
    "胶片": (0.90, 1.05, 1.02),
    "通透": (1.15, 1.12, 1.02),
    "电影": (0.95, 1.15, 0.98),
    "暗调": (0.75, 1.20, 0.92),
    "莱卡": (0.95, 1.18, 1.00),
    "富士": (1.18, 1.06, 1.03),
    "哈苏": (1.06, 1.08, 1.02),
}


def _load_local(image_url: str) -> Path:
    """只允许处理本服务上传目录里的图片，杜绝路径穿越与远程抓取。"""
    name = Path(image_url).name
    path = UPLOAD_DIR / name
    if not path.is_file():
        raise HTTPException(status_code=404, detail="图片不存在，请先调用 /api/upload 上传")
    return path


def _apply_enhance(img: Image.Image, enhance_type: str, style: str) -> tuple[Image.Image, list[str]]:
    """真正会改变像素的服务端增强（作为端侧算法的兜底与对比基线）。"""
    notes: list[str] = []

    if enhance_type == "upscale":
        w, h = img.size
        img = img.resize((w * 2, h * 2), Image.LANCZOS)
        img = img.filter(ImageFilter.UnsharpMask(radius=1.2, percent=80, threshold=3))
        notes.append(f"放大到 {img.width}×{img.height}")
        return img, notes

    if enhance_type == "colorize":
        img = ImageEnhance.Color(img).enhance(1.25)
        notes.append("饱和度 ×1.25")
        return img, notes

    if enhance_type == "style":
        sat, con, bri = STYLE_PRESETS.get(style, (1.0, 1.0, 1.0))
        img = ImageEnhance.Color(img).enhance(sat)
        img = ImageEnhance.Contrast(img).enhance(con)
        img = ImageEnhance.Brightness(img).enhance(bri)
        notes.append(f"套用风格「{style or '默认'}」")
        return img, notes

    # 默认 enhance：对比度 + 亮度 + USM 锐化
    img = ImageEnhance.Contrast(img).enhance(1.10)
    notes.append("对比度 ×1.10")
    img = ImageEnhance.Brightness(img).enhance(1.03)
    notes.append("亮度 ×1.03")
    img = img.filter(ImageFilter.UnsharpMask(radius=1.0, percent=110, threshold=3))
    notes.append("USM 锐化 110%")
    return img, notes


@router.post("/enhance", response_model=AiEnhanceResponse)
def enhance(
    body: AiEnhanceRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """服务端图像增强 —— 处理真实的本地图片并返回新 URL。"""
    start = time.time()
    path = _load_local(body.image_url)

    try:
        with Image.open(path) as raw:
            raw.load()
            img = raw.convert("RGB")
    except OSError as exc:
        raise HTTPException(status_code=400, detail="图片无法解析") from exc

    processed, notes = _apply_enhance(img, body.enhance_type, body.style)
    stored = store_image(processed)
    elapsed = int((time.time() - start) * 1000)

    record = AiProcessRecord(
        user_id=user.id,
        process_type=body.enhance_type,
        input_url=body.image_url,
        output_url=stored.url,
        params={"style": body.style, "notes": notes},
        api_provider="local-pillow",
        status="success",
        duration_ms=elapsed,
    )
    db.add(record)
    db.commit()
    db.refresh(record)

    return AiEnhanceResponse(
        output_url=stored.url,
        process_id=record.id,
        provider="local-pillow",
        notes=notes,
    )


def _persist_generated(
    raw: bytes,
    result: dict,
    *,
    user: User,
    db: Session,
    process_type: str,
    input_url: str,
    params: dict,
) -> AiImageResult:
    try:
        stored = save_bytes(raw)
    except ValueError as exc:
        raise HTTPException(status_code=502, detail=f"生成结果无法解析: {exc}") from exc

    record = AiProcessRecord(
        user_id=user.id,
        process_type=process_type,
        input_url=input_url,
        output_url=stored.url,
        params={**params, "usage": result.get("usage") or {}},
        api_provider=result["model"],
        status="success",
        duration_ms=result["elapsed_ms"],
    )
    db.add(record)
    db.commit()
    db.refresh(record)

    return AiImageResult(
        output_url=stored.url,
        thumbnail_url=stored.thumbnail_url,
        width=stored.width,
        height=stored.height,
        process_id=record.id,
        provider="volcengine-ark",
        model=result["model"],
        duration_ms=result["elapsed_ms"],
        usage=result.get("usage") or {},
        reference_count=result.get("reference_count", 0),
    )


@router.post("/generate", response_model=AiImageResult)
def generate_image(
    body: AiGenerateRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """生图：文本提示词 → 新图（火山方舟按量付费 · Seedream 5.5）。"""
    if not genimg.is_available():
        raise HTTPException(status_code=503, detail="图片生成未配置：.env 里缺少 ARK_API_KEY")

    try:
        result = genimg.generate(
            body.prompt,
            model=body.model,
            size=body.size,
            watermark=body.watermark,
            output_format=body.output_format,
        )
    except genimg.GenImgUnavailable as exc:
        raise HTTPException(status_code=502, detail=f"生图失败: {exc}") from exc

    return _persist_generated(
        result["raw"], result,
        user=user, db=db, process_type="generate", input_url="",
        params={
            "prompt": body.prompt,
            "model": result["model"],
            "size": body.size,
            "watermark": body.watermark,
        },
    )


@router.post("/edit", response_model=AiImageResult)
def edit_image(
    body: AiEditRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """修图：以已上传图为参考图做图生图（换背景 / 改风格 / 局部编辑 / 拆图层）。

    画风红线与 /agent/edit 一致：只改内容与色调。
    先查请求文本（命中即 422，不调模型、不花钱），出图后再做一次漂移检测。
    """
    blocked = style_guard.detect_style_intent(body.prompt)
    if blocked:
        raise HTTPException(
            status_code=422,
            detail=f"该描述会改变画风（命中「{blocked}」）；本应用只做写实照片的内容/色调编辑",
        )

    if not genimg.is_available():
        raise HTTPException(status_code=503, detail="图片编辑未配置：.env 里缺少 ARK_API_KEY")
    if len(body.extra_reference_urls) > 9:
        raise HTTPException(status_code=400, detail="参考图最多 10 张（含主图）")

    try:
        result = genimg.generate(
            body.prompt,
            model=body.model,
            size=body.size,
            image_url=body.image_url,
            extra_reference_urls=body.extra_reference_urls,
            watermark=body.watermark,
            output_format=body.output_format,
            background=body.background,
            layer_decomposition=body.layer_decomposition,
            optimize_prompt_mode=body.optimize_prompt_mode,
        )
    except genimg.GenImgUnavailable as exc:
        raise HTTPException(status_code=502, detail=f"修图失败: {exc}") from exc

    # 图生成之后仍要验一次：模型可能"擅自"把写实照片画成插画/赛博朋克。
    # 拆图层与透明背景的输出本来就带 alpha，统计判据不适用，跳过。
    if not body.layer_decomposition and body.background != "transparent":
        verdict = None
        try:
            verdict = style_guard.analyze(_load_local(body.image_url).read_bytes(), result["raw"])
        except HTTPException:
            # 参考图不在本机（外链或已被清理）时不影响主流程
            verdict = None
        except Exception as exc:  # noqa: BLE001
            logger.warning("画风漂移检测跳过：%s", exc)
        if verdict is not None and not verdict["passed"]:
            db.add(
                AiProcessRecord(
                    user_id=user.id,
                    process_type="edit",
                    input_url=body.image_url,
                    params={
                        "prompt": body.prompt,
                        "code": "style_drift",
                        "reasons": verdict["reasons"],
                        "metrics": verdict["metrics"],
                    },
                    api_provider=str(result.get("provider", "remote"))[:30],
                    status="rejected",
                    error_msg="；".join(verdict["reasons"])[:500] or "画风漂移已拦截",
                    duration_ms=int(result.get("duration_ms", 0) or 0),
                )
            )
            db.commit()
            raise HTTPException(
                status_code=422,
                detail={
                    "code": "style_drift",
                    "message": "生成结果画风漂移，已丢弃，请换一种描述再试",
                    "reasons": verdict["reasons"],
                    "metrics": verdict["metrics"],
                },
            )

    return _persist_generated(
        result["raw"], result,
        user=user, db=db, process_type="edit", input_url=body.image_url,
        params={
            "prompt": body.prompt,
            "model": result["model"],
            "size": body.size,
            "background": body.background,
            "layer_decomposition": body.layer_decomposition,
            "reference_count": result.get("reference_count", 0),
        },
    )


@router.post("/agent/edit", response_model=AgentEditResponse)
def agent_edit_endpoint(
    body: AgentEditRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """一句话自然语言 → agent 规划 → 调色或内容编辑。

    红线：只改内容和色调，任何改变画风的请求都会被拒绝（422），
    生成结果还会过一遍风格漂移检测，漂了就丢弃、不落盘。
    """
    started = time.time()
    try:
        result = agent_edit.run(
            body.instruction,
            body.image_url,
            model=body.model,
            engine=body.engine,
        )
    except agent_edit.AgentEditError as exc:
        elapsed = int((time.time() - started) * 1000)
        rec_status = "rejected" if exc.code in ("reject", "drift") else "failed"
        try:
            db.add(
                AiProcessRecord(
                    user_id=user.id,
                    process_type=f"agent_{exc.code}",
                    input_url=body.image_url,
                    params={
                        "instruction": body.instruction,
                        "engine": body.engine,
                        "code": exc.code,
                        "plan": exc.plan,
                        **(exc.detail or {}),
                    },
                    api_provider="guard" if exc.code in ("reject", "drift") else "local",
                    status=rec_status,
                    error_msg=str(exc)[:500],
                    duration_ms=elapsed,
                )
            )
            db.commit()
        except Exception:  # noqa: BLE001
            db.rollback()
        status = {
            "not_found": 404,
            "invalid": 400,
            "reject": 422,
            "drift": 422,
            "unavailable": 503,
        }.get(exc.code, 502)
        raise HTTPException(
            status_code=status,
            detail={"message": str(exc), "code": exc.code, "plan": exc.plan, **exc.detail},
        ) from exc
    except genimg.GenImgUnavailable as exc:
        elapsed = int((time.time() - started) * 1000)
        try:
            db.add(
                AiProcessRecord(
                    user_id=user.id,
                    process_type="agent_edit",
                    input_url=body.image_url,
                    params={"instruction": body.instruction, "model": body.model},
                    api_provider="remote",
                    status="failed",
                    error_msg=str(exc)[:500],
                    duration_ms=elapsed,
                )
            )
            db.commit()
        except Exception:  # noqa: BLE001
            db.rollback()
        raise HTTPException(status_code=502, detail=f"图像编辑失败: {exc}") from exc

    stored = save_bytes(result["raw"])
    plan = result["plan"]

    record = AiProcessRecord(
        user_id=user.id,
        process_type=result["process_type"],
        input_url=result["input_url"],
        output_url=stored.url,
        params={
            "instruction": body.instruction,
            "plan": plan,
            "notes": result["notes"],
            "style_check": result["style_check"],
            "retried": result["retried"],
        },
        api_provider=result["provider"],
        status="success",
        duration_ms=result["duration_ms"],
    )
    db.add(record)
    db.commit()
    db.refresh(record)

    return AgentEditResponse(
        action=plan["action"],
        reply=plan.get("reply", ""),
        plan=plan,
        output_url=stored.url,
        thumbnail_url=stored.thumbnail_url,
        width=stored.width,
        height=stored.height,
        process_id=record.id,
        provider=result["provider"],
        model=result["model"],
        duration_ms=result["duration_ms"],
        notes=result["notes"],
        style_check=result["style_check"],
        retried=result["retried"],
    )


@router.post("/caption", response_model=AiCaptionResponse)
def caption(
    body: AiCaptionRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    start = time.time()
    candidates, provider = llm.caption(
        image_url=body.image_url,
        location=body.location_name,
        style=body.style,
        tone=body.tone,
        seed=body.seed,
        count=body.count,
    )
    elapsed = int((time.time() - start) * 1000)

    record = AiProcessRecord(
        user_id=user.id,
        process_type="caption",
        input_url=body.image_url,
        result_text=candidates[0] if candidates else "",
        params={"candidates": candidates, "style": body.style, "tone": body.tone, "seed": body.seed},
        api_provider=provider,
        status="success",
        duration_ms=elapsed,
    )
    db.add(record)
    db.commit()

    return AiCaptionResponse(
        caption=candidates[0] if candidates else "",
        candidates=candidates,
        provider=provider,
    )


@router.post("/chat", response_model=AiChatResponse)
def chat(
    body: AiChatRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    return _run_chat(body, user.id, db)


@router.post("/chat/stream")
async def chat_stream(
    body: AiChatRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    # 流式请求复用普通对话的鉴权、处理和审计。工作线程独立持有会话，断开后不再发起下一轮工具调用。
    make_session = sessionmaker(bind=db.get_bind())
    user_id = user.id
    db.close()

    async def events():
        loop = asyncio.get_running_loop()
        queue = asyncio.Queue()
        stopped = threading.Event()

        def emit(kind: str, value):
            if stopped.is_set():
                raise InterruptedError("聊天已中止")
            loop.call_soon_threadsafe(queue.put_nowait, (kind, value))

        def run():
            try:
                with make_session() as session:
                    response = _run_chat(body, user_id, session, emit)
                    emit("done", response.model_dump())
            except InterruptedError:
                pass
            except Exception:
                logging.getLogger(__name__).exception("Dot streaming failed")
                if not stopped.is_set():
                    emit("error", "本次回答中断，请重试")

        task = asyncio.create_task(asyncio.to_thread(run))
        try:
            while True:
                try:
                    kind, value = await asyncio.wait_for(queue.get(), timeout=12)
                except asyncio.TimeoutError:
                    yield b"\n"
                    continue
                yield (json.dumps({"kind": kind, "value": value}, ensure_ascii=False) + "\n").encode()
                if kind in ("done", "error"):
                    break
        finally:
            stopped.set()
            task.cancel()

    return StreamingResponse(events(), media_type="application/x-ndjson",
                             headers={"Cache-Control": "no-cache, no-transform", "X-Accel-Buffering": "no"})


def _run_chat(body: AiChatRequest, user_id: int, db: Session, emit=None):
    start = time.time()
    result = photo_assistant.chat_with_dot(
        db=db,
        emit=emit,
        message=body.message,
        history=[item.model_dump() for item in body.history],
        context_summary=body.context_summary,
        latitude=body.latitude,
        longitude=body.longitude,
        location_name=body.location_name,
        local_date=body.local_date,
        image_url=body.image_url,
        location_attempted=body.location_attempted,
        location_error=body.location_error,
    )
    elapsed = int((time.time() - start) * 1000)

    # 仅在完成本轮回答（非中途请求客户端工具）时落库审计记录
    if not result.get("need_client_tool"):
        record = AiProcessRecord(
            user_id=user_id,
            process_type="chat",
            input_url=body.image_url,
            result_text=result["reply"][:1000],
            params={
                "compressed": result["compressed"],
                "refused_off_topic": result["refused_off_topic"],
                "actions": [a["target"] for a in result["actions"]],
                "tools_used": result.get("tools_used", []),
            },
            api_provider=result["provider"],
            status="success",
            duration_ms=elapsed,
        )
        db.add(record)
        db.commit()

    return AiChatResponse(**result)


@router.post("/plan", response_model=AiPlanResponse)
def plan(
    body: AiPlanRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """Agent 规划阶段：把端侧分析结果变成结构化处理计划。

    LLM 不可用时返回空 steps，端侧 AgentOrchestrator 会退回内置规则策略。
    """
    start = time.time()
    result, provider = llm.plan_edit(body.stats, body.scene, body.intent)
    elapsed = int((time.time() - start) * 1000)

    steps = result.get("steps", []) or []
    if body.allowed_tools:
        allowed = set(body.allowed_tools)
        steps = [s for s in steps if s.get("tool") in allowed]

    record = AiProcessRecord(
        user_id=user.id,
        process_type="plan",
        params={"intent": body.intent, "scene": body.scene, "stats": body.stats},
        result_text=str(result.get("expected", "")),
        api_provider=provider,
        status="success",
        duration_ms=elapsed,
    )
    db.add(record)
    db.commit()

    return AiPlanResponse(
        steps=steps,
        expected=result.get("expected", ""),
        provider=provider,
    )


@router.post("/recommend-filter", response_model=AiRecommendFilterResponse)
def recommend_filter_endpoint(
    body: AiRecommendFilterRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """缩略图自动滤镜筛选：交给 DeepSeek / 视觉模型判断最适合的滤镜并生成即梦微调提示词。"""
    start = time.time()
    result, provider = llm.recommend_filter(
        image_b64=body.image_b64,
        stats=body.stats,
        candidates=body.candidates,
        intent=body.intent,
    )
    elapsed = int((time.time() - start) * 1000)

    record = AiProcessRecord(
        user_id=user.id,
        process_type="recommend_filter",
        params={
            "look_id": result["look_id"],
            "look_label": result["look_label"],
            "has_image": bool((body.image_b64 or "").strip()),
        },
        result_text=f"{result['look_label']}：{result['reason']}"[:240],
        api_provider=provider,
        status="success",
        duration_ms=elapsed,
    )
    db.add(record)
    db.commit()

    return AiRecommendFilterResponse(
        look_id=result["look_id"],
        look_label=result["look_label"],
        reason=result["reason"],
        tweak_prompt=result["tweak_prompt"],
        provider=provider,
    )


# ==================== 现场教练 / 美学评分 ====================
#
# 这两条接口服务于"拍摄页实时引导"：相机每 3–5 秒调一次。
# 刻意**不写 ai_process_records**：一条 3 秒的调用会把记录表刷成噪音，
# 记录留给真正产出成品的操作（enhance / caption / plan）。

@router.post("/coach", response_model=CoachResponse)
def coach_endpoint(
    body: CoachRequest,
    user: User = Depends(get_current_user),
):
    """结构化特征 → 中文指导。端上不方便算的话术都放这里，云端挂了走本地阈值。"""
    started = time.time()
    result, provider, cached = coach_service.coach(
        features=body.features.model_dump(),
        mode=body.mode,
        scene=body.scene,
        pose_deltas=body.pose_deltas,
    )
    return CoachResponse(
        tips=result.get("tips", []),
        style=result.get("style", ""),
        confidence=float(result.get("confidence", 0.0)),
        provider=provider,
        cached=cached,
        duration_ms=int((time.time() - started) * 1000),
    )


@router.post("/aesthetic", response_model=AestheticResponse)
def aesthetic_endpoint(
    body: AestheticRequest,
    user: User = Depends(get_current_user),
):
    """看图校准美学分。端上已有即时分，这条只做"更聪明的裁判"。"""
    started = time.time()
    result, provider, cached = coach_service.aesthetic(
        image_url=body.image_url,
        features=body.features.model_dump(),
    )
    return AestheticResponse(
        score=int(result.get("score", 0)),
        tips=result.get("tips", []),
        style=result.get("style", ""),
        provider=provider,
        cached=cached,
        duration_ms=int((time.time() - started) * 1000),
    )


# 50MP/200MP 多帧超分完成后交给即梦（Seedream 5.5）做画质通透精修的固定提示词
HIRES_JIMENG_POLISH_PROMPT = (
    "在原图基础上只做画质优化：抑制暗部与纯色区域的噪点和彩色噪斑，"
    "去除灰雾与浑浊，让画面通透；轻微提升清晰度与层次，黑位扎实、白色干净、"
    "颜色不混浊。保持原构图、人物、物体位置、光线方向和色彩倾向，"
    "不重绘、不美化、不加颗粒、不加暗角。"
)


def _apply_jimeng_hires_polish(final_bgr, target_mp: int) -> dict:
    """将 50MP/200MP 多帧超分成片交给即梦（Seedream 5.5）做只做画质优化的精修，
    并采用分条带频域融合把即梦的去灰雾/去彩斑/扎实黑位回迁至完整 50MP/200MP 像素尺寸，
    既不丢失 50MP/200MP 光学分辨率，也不爆内存。
    """
    if not genimg.is_available():
        return {"applied": False, "reason": "ark_disabled"}
    cv2 = multiframe.cv2
    np = multiframe.np
    if cv2 is None or np is None:
        return {"applied": False, "reason": "no_cv2"}

    out_h, out_w = final_bgr.shape[:2]
    # 1) 生成长边 2048px 的无损比例参考图送给即梦（严格控制在 8MB 内）
    max_edge = max(out_h, out_w)
    scale = min(1.0, 2048.0 / float(max_edge))
    ref_w = max(64, int(round(out_w * scale)))
    ref_h = max(64, int(round(out_h * scale)))
    ref_bgr = cv2.resize(final_bgr, (ref_w, ref_h), interpolation=cv2.INTER_AREA)
    ok_enc, enc_buf = cv2.imencode(".jpg", ref_bgr, [int(cv2.IMWRITE_JPEG_QUALITY), 92])
    del ref_bgr
    if not ok_enc:
        return {"applied": False, "reason": "ref_encode_failed"}

    try:
        res = genimg.generate(
            HIRES_JIMENG_POLISH_PROMPT,
            model="auto",
            size="2k",
            reference_bytes=enc_buf.tobytes(),
            reference_mime="image/jpeg",
            watermark=False,
            output_format="jpeg",
        )
    except Exception as exc:  # noqa: BLE001
        logger.warning("50/200MP 即梦画质精修失败，保留原生超分成片: %s", exc)
        return {"applied": False, "reason": str(exc)[:160]}

    ai_arr = np.frombuffer(res["raw"], dtype=np.uint8)
    ai_bgr = cv2.imdecode(ai_arr, cv2.IMREAD_COLOR)
    if ai_bgr is None or ai_bgr.shape[0] < 64 or ai_bgr.shape[1] < 64:
        return {"applied": False, "reason": "ai_decode_failed"}

    # 校验纵横比未偏移，防止构图被改动
    orig_ratio = out_w / float(out_h)
    ai_h, ai_w = ai_bgr.shape[:2]
    ai_ratio = ai_w / float(ai_h)
    if abs(orig_ratio - ai_ratio) > 0.05:
        logger.warning("即梦返回纵横比偏差过大 (orig=%.3f ai=%.3f)，跳过融合", orig_ratio, ai_ratio)
        return {"applied": False, "reason": "aspect_mismatch"}

    # 2) 1024 行分条带频域回迁：
    #    - 色度 Cr/Cb 85% 取即梦去彩斑/通透结果，彻底压制暗部与纯色区彩噪；
    #    - 亮度 Y 取即梦通透基底 + 50MP/200MP 真实高信噪比边缘高频（噪声阈值屏蔽平坦区噪点）。
    band_rows = 1024
    for y0 in range(0, out_h, band_rows):
        y1 = min(out_h, y0 + band_rows)
        band_h = y1 - y0

        # 从 ai_bgr 对应位置切片并精确重采样到 (out_w, band_h)
        ay0 = max(0, int(np.floor(y0 * ai_h / float(out_h))) - 1)
        ay1 = min(ai_h, int(np.ceil(y1 * ai_h / float(out_h))) + 1)
        ai_slice = ai_bgr[ay0:ay1, :]
        # 计算切片精确对齐偏移后缩放到当前条带
        scale_y = out_h / float(ai_h)
        slice_target_h = max(band_h, int(round((ay1 - ay0) * scale_y)))
        ai_up_full = cv2.resize(ai_slice, (out_w, slice_target_h), interpolation=cv2.INTER_CUBIC)
        crop_top = max(0, int(round(y0 - ay0 * scale_y)))
        if crop_top + band_h > ai_up_full.shape[0]:
            crop_top = max(0, ai_up_full.shape[0] - band_h)
        ai_band = ai_up_full[crop_top:crop_top + band_h, :]
        if ai_band.shape[0] != band_h:
            ai_band = cv2.resize(ai_band, (out_w, band_h), interpolation=cv2.INTER_CUBIC)

        orig_ycrcb = cv2.cvtColor(final_bgr[y0:y1], cv2.COLOR_BGR2YCrCb).astype(np.float32)
        ai_ycrcb = cv2.cvtColor(ai_band, cv2.COLOR_BGR2YCrCb).astype(np.float32)

        orig_y = orig_ycrcb[:, :, 0]
        ai_y = ai_ycrcb[:, :, 0]
        orig_low = cv2.GaussianBlur(orig_y, (0, 0), sigmaX=1.6)
        hf_detail = orig_y - orig_low
        # 平坦暗部微小噪点(|hf|<3)不回灌，真实 50/200MP 锐利纹理按边缘置信度保真叠加
        edge_mask = np.clip((np.abs(hf_detail) - 3.0) / 10.0, 0.0, 1.0)
        detail_gain = 0.72 if target_mp > 60 else 0.78
        out_y = np.clip(ai_y + hf_detail * edge_mask * detail_gain, 0.0, 255.0)

        out_cr = np.clip(ai_ycrcb[:, :, 1] * 0.85 + orig_ycrcb[:, :, 1] * 0.15, 0.0, 255.0)
        out_cb = np.clip(ai_ycrcb[:, :, 2] * 0.85 + orig_ycrcb[:, :, 2] * 0.15, 0.0, 255.0)

        merged_ycrcb = np.stack([out_y, out_cr, out_cb], axis=2).astype(np.uint8)
        final_bgr[y0:y1] = cv2.cvtColor(merged_ycrcb, cv2.COLOR_YCrCb2BGR)

    return {
        "applied": True,
        "model": res.get("model", ""),
        "elapsed_ms": res.get("elapsed_ms", 0),
        "target_mp": target_mp,
    }


def _execute_superres(
    body: AiSuperResRequest,
    user_id: int,
    db: Session,
    on_stage: Callable[[str, int, str], None] | None = None,
) -> AiSuperResResult:
    """核心多帧融合 + 学习型超分执行器（同步/异步接口共享，由 _SR_SEMAPHORE 串行保护）。"""
    def _notify(stage: str, progress: int, message: str) -> None:
        if on_stage is not None:
            on_stage(stage, progress, message)

    if len(body.image_urls) < 1:
        raise HTTPException(status_code=400, detail="至少需要 1 帧")

    with _SR_SEMAPHORE:
        _notify("loading", 15, f"正在解码 {len(body.image_urls)} 帧图像…")
        paths = [_load_local(u) for u in body.image_urls]
        frames = []
        for p in paths:
            try:
                with Image.open(p) as raw:
                    raw.load()
                    frames.append(raw.convert("RGB").copy())
            except OSError as exc:
                raise HTTPException(status_code=400, detail=f"图片无法解析: {p.name}") from exc

        base_w, base_h = frames[0].size
        for i, f in enumerate(frames[1:], start=1):
            if f.size != (base_w, base_h):
                raise HTTPException(
                    status_code=400,
                    detail=f"第 {i + 1} 帧尺寸 {f.size} 与首帧 {base_w}x{base_h} 不一致",
                )

        start = time.time()

        # ---- 1/2. 锐度门控 + 两级金字塔仿射配准 + 锚定抗鬼影融合（单帧模式直接进入学习型超分）----
        use_fast_bgr = multiframe.cv2 is not None
        try:
            if len(frames) == 1:
                _notify("fusing", 32, "单帧即梦成片准备超清放大…")
                if use_fast_bgr:
                    single_bgr = multiframe.cv2.cvtColor(
                        multiframe.np.asarray(frames[0]), multiframe.cv2.COLOR_RGB2BGR
                    )
                    fused = {
                        "bgr": single_bgr,
                        "frames": 1,
                        "used_frames": 1,
                        "dropped_frames": 0,
                        "ref_index": 0,
                        "scale": 2,
                        "shifts": [(0.0, 0.0)],
                    }
                else:
                    fused = {
                        "image": frames[0].copy(),
                        "frames": 1,
                        "used_frames": 1,
                        "dropped_frames": 0,
                        "ref_index": 0,
                        "scale": 2,
                        "shifts": [(0.0, 0.0)],
                    }
            else:
                _notify("fusing", 32, "锐度优选 + 仿射配准与多帧抗鬼影融合中…")
                if use_fast_bgr:
                    fused = multiframe.fuse_to_bgr(
                        frames, base_w, base_h,
                        robust=body.robust,
                        sharpen=body.sharpen,
                    )
                else:
                    fused = multiframe.fuse(
                        frames, base_w, base_h,
                        robust=body.robust,
                        sharpen=body.sharpen,
                    )
        except multiframe.SuperResError as exc:
            raise HTTPException(status_code=400, detail=str(exc)) from exc
        finally:
            # 融合完成后立即释放多帧原始像素，为 50MP/200MP 放大腾出内存
            frames.clear()

        # ---- 3. 50MP / 200MP 清晰度优先放大管线 ----
        # 关键修正：200MP 必须「先在原生清晰融合图上跑 ESPCN×2 得锐利 50MP，
        # 再进行 Y 通道细节精修 + 二阶段 SIMD Lanczos4×2 + 边缘微锐化」，
        # 彻底摒弃旧版「先 Lanczos 变糊再慢跑 50MP ESPCN」的低效做法！
        _notify("upscaling", 62, f"正在执行 {body.target_mp}MP 并行学习型超分…")
        used_model = "classical"
        want_learned = bool(body.model and body.model.lower() not in ("none", "off", "classical"))

        if use_fast_bgr:
            cv2 = multiframe.cv2
            base_bgr = fused["bgr"]
            if want_learned:
                try:
                    up = learned_sr.upscale_bgr(base_bgr, body.model.lower())
                    sr50_bgr = up["bgr"]
                    used_model = up["model"]
                    del base_bgr
                except Exception as exc:  # noqa: BLE001
                    logger.warning("学习型放大失败，降级为 Lanczos4: %s", exc)
                    sr50_bgr = cv2.resize(
                        base_bgr, (base_w * 2, base_h * 2), interpolation=cv2.INTER_LANCZOS4
                    )
                    used_model = "lanczos(降级)"
                    del base_bgr
            else:
                sr50_bgr = cv2.resize(
                    base_bgr, (base_w * 2, base_h * 2), interpolation=cv2.INTER_LANCZOS4
                )
                del base_bgr

            # 亮度通道边缘自适应细节精修（零增噪、零色边、防白边晕环）
            _notify("refining", 80, "亮度通道多尺度边缘细节精修中…")
            if body.exact_target_mp:
                target_px = float(body.target_mp) * 1_000_000.0
                scale_to_target = max(1.0, math.sqrt(target_px / max(1.0, float(base_w * base_h))))
                dst_w = max(base_w, int(round(base_w * scale_to_target / 2.0)) * 2)
                dst_h = max(base_h, int(round(base_h * scale_to_target / 2.0)) * 2)
                sr50_bgr = multiframe.refine_luma_detail_bgr(
                    sr50_bgr, strength=0.45, radius=1.05, noise_floor=14.0, halo_limit=15.0
                )
                sr_h, sr_w = sr50_bgr.shape[:2]
                if (dst_w, dst_h) != (sr_w, sr_h):
                    _notify("upscaling_target", 86, f"精准放大至 {body.target_mp}MP（{dst_w}×{dst_h}）…")
                    final_bgr = cv2.resize(sr50_bgr, (dst_w, dst_h), interpolation=cv2.INTER_LANCZOS4)
                    del sr50_bgr
                    if dst_w * dst_h > 30_000_000:
                        final_bgr = multiframe.refine_luma_detail_bgr(
                            final_bgr,
                            strength=0.40,
                            radius=1.30,
                            noise_floor=16.0,
                            halo_limit=14.0,
                            band_rows=1024,
                        )
                else:
                    final_bgr = sr50_bgr
            elif body.target_mp > 60:
                sr50_bgr = multiframe.refine_luma_detail_bgr(
                    sr50_bgr, strength=0.45, radius=1.05, noise_floor=14.0, halo_limit=15.0
                )
                _notify("upscaling_200mp", 86, "二阶段 200MP 超清重建中…")
                final_bgr = cv2.resize(
                    sr50_bgr, (base_w * 4, base_h * 4), interpolation=cv2.INTER_LANCZOS4
                )
                del sr50_bgr
                final_bgr = multiframe.refine_luma_detail_bgr(
                    final_bgr,
                    strength=0.42,
                    radius=1.35,
                    noise_floor=16.0,
                    halo_limit=14.0,
                    band_rows=1024,
                )
            else:
                final_bgr = multiframe.refine_luma_detail_bgr(
                    sr50_bgr, strength=0.58, radius=1.10, noise_floor=14.0, halo_limit=16.0
                )
                del sr50_bgr

            out_h_px, out_w_px = final_bgr.shape[:2]
            if body.skip_polish:
                jimeng_info = {"applied": False, "reason": "skipped_by_caller"}
            else:
                _notify("ai_polish", 90, "即梦 AI 画质通透精修中…")
                jimeng_info = _apply_jimeng_hires_polish(final_bgr, body.target_mp)
                if jimeng_info.get("applied"):
                    used_model = f"{used_model}+jimeng"
            _notify("saving", 95, "高像素成片高速单次编码落盘中…")
            stored = store_bgr_fast(final_bgr, quality=body.quality)
            del final_bgr
        else:
            jimeng_info = {"applied": False, "reason": "pillow_fallback"}
            base_img = fused["image"]
            if body.exact_target_mp:
                scale_to_target = max(1.0, math.sqrt(float(body.target_mp) * 1_000_000.0 / max(1.0, float(base_img.width * base_img.height))))
                dst_w = max(base_img.width, int(round(base_img.width * scale_to_target / 2.0)) * 2)
                dst_h = max(base_img.height, int(round(base_img.height * scale_to_target / 2.0)) * 2)
                final_img = base_img.resize((dst_w, dst_h), Image.LANCZOS)
            else:
                factor = 4 if body.target_mp > 60 else 2
                final_img = base_img.resize(
                    (base_img.width * factor, base_img.height * factor), Image.LANCZOS
                )
            out_w_px, out_h_px = final_img.width, final_img.height
            _notify("saving", 92, "高像素成片编码与落盘中…")
            stored = save_bytes(
                multiframe.encode_jpeg(final_img, body.quality),
                long_edge=0,
                allow_huge=True,
            )
        elapsed = int((time.time() - start) * 1000)

        record = AiProcessRecord(
            user_id=user_id,
            process_type="superres",
            input_url=body.image_urls[0],
            output_url=stored.url,
            params={
                "frames": fused["frames"],
                "used_frames": fused.get("used_frames", fused["frames"]),
                "dropped_frames": fused.get("dropped_frames", 0),
                "ref_index": fused.get("ref_index", 0),
                "model": used_model,
                "robust": body.robust,
                "shifts": fused["shifts"],
                "jimeng_polish": jimeng_info,
            },
            api_provider=f"multiframe+{used_model}",
            status="success",
            duration_ms=elapsed,
        )
        db.add(record)
        db.commit()
        db.refresh(record)

        result = AiSuperResResult(
            output_url=stored.url,
            thumbnail_url=stored.thumbnail_url,
            width=out_w_px,
            height=out_h_px,
            megapixels=round(out_w_px * out_h_px / 1e6, 2),
            frames=fused["frames"],
            model=used_model,
            robust=body.robust,
            scale=fused["scale"],
            shifts=[[round(float(dy), 3), round(float(dx), 3)] for dy, dx in fused["shifts"]],
            base_width=base_w,
            base_height=base_h,
            elapsed_ms=elapsed,
            process_id=record.id,
        )
        _notify("done", 100, f"已完成 {result.megapixels}MP 超分")
        return result


@router.post("/superres", response_model=AiSuperResResult)
def superres(
    body: AiSuperResRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """同步多帧超分入口（保留兼容，内部由并发闸门保护）。"""
    return _execute_superres(body, user.id, db)


@router.post("/superres/jobs", response_model=AiSuperResJobStatus)
def submit_superres_job(
    body: AiSuperResRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """异步提交 50MP/200MP 多帧/单帧超分任务，立即返回 job_id，客户端轮询阶段进度。"""
    if len(body.image_urls) < 1:
        raise HTTPException(status_code=400, detail="至少需要 1 帧")

    job_id = uuid.uuid4().hex[:12]
    job_state = {
        "job_id": job_id,
        "user_id": user.id,
        "status": "queued",
        "stage": "queued",
        "progress": 5,
        "message": "任务已排队，等待算力槽位…",
        "result": None,
        "error": "",
    }
    with _SR_LOCK:
        if len(_SR_JOBS) >= _SR_MAX_JOBS:
            oldest = next(iter(_SR_JOBS))
            _SR_JOBS.pop(oldest, None)
        _SR_JOBS[job_id] = job_state

    # 绑定与当前请求相同的引擎，兼容生产 MySQL 与 pytest 测试库
    bind = db.get_bind()
    session_factory = sessionmaker(bind=bind, autoflush=False, expire_on_commit=False)
    user_id = user.id

    def _run_job() -> None:
        def _update(stage: str, progress: int, message: str) -> None:
            with _SR_LOCK:
                if job_id in _SR_JOBS:
                    _SR_JOBS[job_id]["status"] = "done" if stage == "done" else "running"
                    _SR_JOBS[job_id]["stage"] = stage
                    _SR_JOBS[job_id]["progress"] = progress
                    _SR_JOBS[job_id]["message"] = message

        worker_db = session_factory()
        try:
            _update("loading", 10, "正在启动多帧超分管线…")
            result = _execute_superres(body, user_id, worker_db, on_stage=_update)
            with _SR_LOCK:
                if job_id in _SR_JOBS:
                    _SR_JOBS[job_id]["status"] = "done"
                    _SR_JOBS[job_id]["stage"] = "done"
                    _SR_JOBS[job_id]["progress"] = 100
                    _SR_JOBS[job_id]["message"] = f"已完成 {result.megapixels}MP 超分"
                    _SR_JOBS[job_id]["result"] = result
        except Exception as exc:  # noqa: BLE001
            err_text = exc.detail if isinstance(exc, HTTPException) else str(exc)
            err_str = str(err_text)[:500]
            try:
                worker_db.add(
                    AiProcessRecord(
                        user_id=user_id,
                        process_type="superres",
                        input_url=body.image_urls[0] if body.image_urls else "",
                        params={"frames": len(body.image_urls), "target_mp": body.target_mp},
                        api_provider="multiframe",
                        status="failed",
                        error_msg=err_str,
                        duration_ms=0,
                    )
                )
                worker_db.commit()
            except Exception:  # noqa: BLE001
                worker_db.rollback()
            with _SR_LOCK:
                if job_id in _SR_JOBS:
                    _SR_JOBS[job_id]["status"] = "failed"
                    _SR_JOBS[job_id]["stage"] = "failed"
                    _SR_JOBS[job_id]["error"] = err_str
                    _SR_JOBS[job_id]["message"] = f"超分失败：{err_str}"
        finally:
            worker_db.close()

    _SR_EXECUTOR.submit(_run_job)
    return AiSuperResJobStatus(
        job_id=job_id,
        status="queued",
        stage="queued",
        progress=5,
        message="任务已排队，等待算力槽位…",
    )


@router.get("/superres/jobs/{job_id}", response_model=AiSuperResJobStatus)
def get_superres_job(
    job_id: str,
    user: User = Depends(get_current_user),
):
    """查询异步超分任务状态与成片结果。"""
    with _SR_LOCK:
        job = _SR_JOBS.get(job_id)
        if job is None or job["user_id"] != user.id:
            raise HTTPException(status_code=404, detail="超分任务不存在或已过期")
        return AiSuperResJobStatus(
            job_id=job["job_id"],
            status=job["status"],
            stage=job["stage"],
            progress=job["progress"],
            message=job["message"],
            result=job["result"],
            error=job["error"],
        )


@router.post("/agent/runs")
def report_agent_run(
    body: AiAgentRunReportRequest,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """端侧 Agent 执行轨迹回传：把完整步骤、耗时、反思自修正与作品关联写入审计表。"""
    record = AiProcessRecord(
        user_id=user.id,
        post_id=body.post_id,
        process_type="agent_run",
        input_url=body.input_url[:512],
        output_url=body.output_url[:512],
        params={
            "run_id": body.run_id,
            "planner_source": body.planner_source,
            "quality_before": body.quality_before,
            "quality_after": body.quality_after,
            "reflected": body.reflected,
            "steps": body.steps[:20],
        },
        api_provider=(body.planner_source or "rule")[:30],
        status=(body.status or "success")[:20],
        error_msg=(body.error_msg or "")[:500],
        duration_ms=max(0, int(body.duration_ms)),
    )
    db.add(record)
    db.commit()
    db.refresh(record)
    return {"id": record.id, "status": record.status}


@router.post("/night", response_model=AiNightRawResult)
async def ai_night_raw_enhance(
    file: UploadFile = File(...),
    mode: str = Form("night"),
    max_val: float = Form(2.0),
    frames_merged: int = Form(1),
    boost: float = Form(1.0),
    algo_version: str = Form("v2"),
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """端云协同 16-bit 线性 RAW 夜景 / HDR 增强端点。

    直接接收无损 16-bit 线性 RGB PNG（不经 8-bit JPEG 损毁），
    支持算法版本协商（默认 v2 先线性降彩噪再色调映射，保留 v1 基线对照），
    并将处理耗时与动态范围指标完整落库至 `ai_process_records`。
    """
    max_bytes = 35 * 1024 * 1024
    raw_bytes = await file.read(max_bytes + 1)
    if not raw_bytes:
        raise HTTPException(status_code=400, detail="上传的 RAW 图像为空")
    if len(raw_bytes) > max_bytes:
        raise HTTPException(status_code=413, detail="图像超过 35MB 上限")

    safe_mode = "hdr" if mode.lower() == "hdr" else "night"
    requested_version = algo_version.strip().lower()
    safe_ver = (requested_version if requested_version in raw_night.SUPPORTED_ALGO_VERSIONS
                else raw_night.LATEST_ALGO_VERSION)
    try:
        res = await run_in_threadpool(
            raw_night.enhance_linear_night_or_hdr,
            raw_bytes,
            mode=safe_mode,
            max_val=float(max_val),
            frames_merged=max(1, int(frames_merged)),
            boost=float(boost),
            algo_version=safe_ver,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except Exception as exc:
        logger.exception("端云夜景 RAW 增强失败 user=%s", user.id)
        raise HTTPException(status_code=500, detail=f"服务端夜景处理失败: {exc}") from exc

    stored = await run_in_threadpool(store_bgr_fast, res.bgr, quality=95)
    record = AiProcessRecord(
        user_id=user.id,
        process_type=f"{safe_mode}_raw",
        input_url=f"raw16:{file.filename or 'linear.png'}",
        output_url=stored.url,
        params={
            "mode": safe_mode,
            "algo_version": res.algo_version,
            "bit_depth": res.bit_depth,
            "frames_merged": max(1, int(frames_merged)),
            "ev_stops": res.ev_stops,
            "dynamic_range_stops": res.dynamic_range_stops,
            "metrics": res.metrics,
            "notes": res.notes,
        },
        api_provider=res.provider[:30],
        status="success",
        duration_ms=res.duration_ms,
    )
    db.add(record)
    db.commit()
    db.refresh(record)

    return AiNightRawResult(
        output_url=stored.url,
        thumbnail_url=stored.thumbnail_url,
        width=res.width,
        height=res.height,
        bit_depth=res.bit_depth,
        frames_merged=max(1, int(frames_merged)),
        ev_stops=res.ev_stops,
        dynamic_range_stops=res.dynamic_range_stops,
        duration_ms=res.duration_ms,
        process_id=record.id,
        provider=res.provider,
        algo_version=res.algo_version,
        metrics=res.metrics,
        notes=res.notes,
    )


@router.get("/records")
def my_records(
    limit: int = 20,
    user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
):
    """处理历史 —— 论文里"可追溯的智能处理流水线"的数据面。"""
    rows = (
        db.query(AiProcessRecord)
        .filter(AiProcessRecord.user_id == user.id)
        .order_by(AiProcessRecord.created_at.desc())
        .limit(min(limit, 100))
        .all()
    )
    return [
        {
            "id": r.id,
            "post_id": r.post_id,
            "process_type": r.process_type,
            "provider": r.api_provider,
            "status": r.status,
            "error_msg": r.error_msg or "",
            "duration_ms": r.duration_ms,
            "input_url": r.input_url,
            "output_url": r.output_url,
            "created_at": r.created_at.strftime("%Y-%m-%d %H:%M:%S") if r.created_at else "",
        }
        for r in rows
    ]
