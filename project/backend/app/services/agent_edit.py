"""自然语言 → 操作计划 → 执行。

一条指令进来，先判断它属于哪一类：
    grade    色调调整（走本地确定性调色，不动内容，零画风风险）
    erase    擦除画面里的东西（走 Seedream 图生图）
    add      增加东西
    recolor  改某个物体的颜色
    reject   要求改画风 / 超出能力 → 直接拒绝

画风红线由 style_guard 把守两道：指令措辞（确定性拦截）+ 出图指标（漂移检测）。
大模型挂了就走关键词兜底，保证断网也能演示。
"""
from __future__ import annotations

import io
import json
import logging
import re
import time
from pathlib import Path

from PIL import Image

from app.config import UPLOAD_DIR
from app.services import color_grade, genimg, llm, style_guard

logger = logging.getLogger(__name__)

VALID_ACTIONS = {"grade", "erase", "add", "recolor", "enhance", "reject"}

# 本地兜底用：指令关键词 → 动作
_ERASE_WORDS = ("去掉", "删掉", "删除", "擦除", "移除", "抹掉", "去除", "消除", "p掉", "P掉")
_ADD_WORDS = ("加上", "添加", "加一个", "加一", "放一个", "放入", "补一个", "增加")
_COLOR_WORDS = ("换成", "变成", "染成", "改成", "调成")

_SYSTEM_PROMPT = """你是摄影社区 App 的照片编辑规划器。把用户的自然语言指令解析成一个 JSON 操作计划。

可选 action：
- "grade"   调整整张照片的色调/影调/色彩氛围（这类不生成新内容，只会套用调色预设）
- "erase"   擦除画面中已有的物体
- "add"     在画面中添加新物体
- "recolor" 改变画面中某个物体的颜色
- "reject"  无法执行，或用户要求改变画风

硬性规则（必须遵守）：
1. 绝不接受任何改变「画风」的请求，例如卡通、漫画、动漫、二次元、插画、油画、水彩、素描、像素风、
   赛博朋克、3D 渲染、黏土、波普等。这类一律返回 action="reject"，在 reason 里说明只能改内容和色调。
2. 允许的"风格"只有色调范畴：胶片、青橙、通透、暖调、冷调、高调、低调、人像。
3. edit_prompt 只描述内容改动本身，不要出现"改变画风""变成插画"这类说法。
4. grade 时给出 preset（从下面列表选）和 strength（0~1，默认 0.75）。

可用调色预设：
%s

只输出 JSON，不要任何额外文字：
{
  "action": "grade|erase|add|recolor|reject",
  "preset": "调色预设 key，仅 grade 需要",
  "strength": 0.75,
  "edit_prompt": "给图像编辑模型的指令，仅 erase/add/recolor 需要，中文，具体说明改哪里、改成什么",
  "target": "要改动的对象，仅 erase/add/recolor 需要",
  "reason": "仅 reject 需要，说明为什么不能做",
  "reply": "给用户看的一句话，中文，不超过 40 字"
}"""


class AgentEditError(RuntimeError):
    """规划或执行失败。code 决定路由层返回什么状态码。"""

    def __init__(
        self,
        message: str,
        *,
        plan: dict | None = None,
        detail: dict | None = None,
        code: str = "internal",
    ) -> None:
        super().__init__(message)
        self.plan = plan or {}
        self.detail = detail or {}
        self.code = code


def _preset_menu() -> str:
    return "\n".join(f"- {item['key']}：{item['label']}" for item in color_grade.describe_presets())


def _extract_json(text: str) -> dict | None:
    if not text:
        return None
    cleaned = re.sub(r"^```(?:json)?|```$", "", text.strip(), flags=re.MULTILINE).strip()
    try:
        data = json.loads(cleaned)
        return data if isinstance(data, dict) else None
    except ValueError:
        match = re.search(r"\{.*\}", cleaned, re.DOTALL)
        if not match:
            return None
        try:
            data = json.loads(match.group(0))
            return data if isinstance(data, dict) else None
        except ValueError:
            return None


def _reject(reason: str, reply: str) -> dict:
    return {"action": "reject", "reason": reason, "reply": reply, "source": "guard"}


def _local_plan(instruction: str) -> dict:
    """大模型不可用时的关键词兜底，覆盖最常见的几类说法。"""
    text = instruction.strip()

    preset = color_grade.resolve_preset(text)
    if preset and not any(w in text for w in _ERASE_WORDS + _ADD_WORDS):
        label = color_grade.PRESETS[preset][0].split("：")[0]
        return {"action": "grade", "preset": preset, "strength": 0.75, "reply": f"按「{label}」色调处理"}

    if any(w in text for w in _ERASE_WORDS):
        return {
            "action": "erase",
            "edit_prompt": f"擦除{text}，用周围内容自然补齐，其余保持不变",
            "target": text,
            "reply": "擦除画面中的指定内容",
        }
    if any(w in text for w in _ADD_WORDS):
        return {
            "action": "add",
            "edit_prompt": f"{text}，光影与整体保持一致",
            "target": text,
            "reply": "在画面中添加指定内容",
        }
    if any(w in text for w in _COLOR_WORDS):
        return {
            "action": "recolor",
            "edit_prompt": f"{text}，保持材质与光影真实",
            "target": text,
            "reply": "改变指定物体的颜色",
        }

    # 认不出来就按最中性的整体调色处理，宁可不动内容
    return {
        "action": "grade",
        "preset": "clean",
        "strength": 0.6,
        "reply": "按「通透」做了基础色调调整（指令较模糊，未改动内容）",
    }


def make_plan(instruction: str) -> dict:
    """把自然语言解析成操作计划。先过画风红线，再问大模型，最后兜底。"""
    text = (instruction or "").strip()
    if not text:
        raise AgentEditError("instruction 不能为空")

    hit = style_guard.detect_style_intent(text)
    if hit:
        return _reject(
            f"指令包含「{hit}」，属于改变画风",
            f"只能调整内容和色调，「{hit}」这类画风转换不能做",
        )
    if len(text) > 1000:
        raise AgentEditError("指令过长（上限 1000 字）", code="invalid")

    raw = None
    if llm.is_available():
        try:
            raw = llm.chat_json(
                [
                    {"role": "system", "content": _SYSTEM_PROMPT % _preset_menu()},
                    {"role": "user", "content": text},
                ],
                max_tokens=500,
                temperature=0.1,
            )
        except llm.LlmUnavailable as exc:
            logger.warning("规划调用大模型失败，走本地兜底: %s", exc)

    plan = _extract_json(raw) if raw else None
    if not plan:
        plan = _local_plan(text)
        plan["source"] = "local"
    else:
        plan["source"] = "llm"

    return _normalize_plan(plan, text)


def _normalize_plan(plan: dict, instruction: str) -> dict:
    action = str(plan.get("action") or "").strip().lower()
    if action not in VALID_ACTIONS:
        logger.warning("模型给出的 action 非法: %r，退回本地兜底", action)
        fallback = _local_plan(instruction)
        fallback["source"] = "local"
        return fallback

    plan["action"] = action
    plan.setdefault("reply", "")

    if action == "grade":
        preset = color_grade.resolve_preset(str(plan.get("preset") or ""))
        if preset is None:
            preset = color_grade.resolve_preset(instruction) or "clean"
        plan["preset"] = preset
        try:
            strength = float(plan.get("strength", 0.75))
        except (TypeError, ValueError):
            strength = 0.75
        plan["strength"] = max(0.1, min(1.0, strength))
        return plan

    if action in {"erase", "add", "recolor"}:
        prompt = str(plan.get("edit_prompt") or "").strip() or instruction
        # 模型自己写的指令也要过滤，防止它偷偷加进画风要求
        leak = style_guard.detect_style_intent(prompt)
        if leak:
            return _reject(f"生成的编辑指令包含「{leak}」", "这条指令会改变画风，已拒绝执行")
        plan["edit_prompt"] = prompt
        return plan

    if not plan.get("reason"):
        plan["reason"] = "该请求超出「只改内容和色调」的范围"
    if not plan.get("reply"):
        plan["reply"] = "只能调整内容和色调，不能改变画风"
    return plan


def load_original(image_url: str) -> tuple[Path, bytes]:
    path = UPLOAD_DIR / Path(image_url).name
    if not path.is_file():
        raise AgentEditError("图片不存在，请先调用 /api/upload 上传", code="not_found")
    return path, path.read_bytes()


def _to_bytes(img: Image.Image) -> bytes:
    buf = io.BytesIO()
    img.save(buf, format="JPEG", quality=92)
    return buf.getvalue()


_JIMENG_OPTIMIZER_PROMPT = """你是摄影社区「留白」的写实摄影修图提示词工程师与合规审核员。
用户会提供一张真实照片（可能附带缩略图）和一句修改要求。你要完成两件事：

一、严格执行【写实摄影红线审核】：
- 任何涉及改变「画风」或「画面材质/媒介」从而脱离真实光学摄影风格的请求，必须判为不通过（action="reject"）：
  例如：卡通/动漫/漫画/二次元/插画/手绘/油画/水彩/水墨/素描/彩铅/版画/壁画/宫崎骏/吉卜力/皮克斯/新海诚/
  赛博朋克霓虹画风/像素风/低多边形/3D渲染/C4D/Blender/盲盒/手办/黏土/毛绒/毛毡/针织/刺绣/剪纸/折纸/乐高/
  把人物或物体变成陶瓷/塑料/木雕/石膏/大理石雕塑/玻璃雕塑等非真实材质。
- 允许的写实修改包括：
  1) 画面内容调整（擦除路人/杂物、自然添加真实元素、更换天空/云层、局部物体换色但保持原有真实材质）；
  2) 真实摄影光影与影调调整（提亮暗部、压低过曝、胶片色调、青橙影调、日落暖光、通透质感、去雾去噪、皮肤自然修饰、景深虚化等）。

二、通过审核后，自动生成一条高质量的【即梦（Seedream）中文修图提示词】：
- 具体、可执行、保留原图主体结构与视角；
- 明确说明改动区域、目标效果、光影方向一致、边缘自然过渡、真实材质纹理与相机光学质感；
- 长度 40~140 字，不要出现任何会诱发插画化或风格化的词汇。

只输出 JSON，不要 markdown 代码块或额外说明：
{
  "action": "erase|add|recolor|grade|enhance|reject",
  "target": "改动的对象或区域（如：背景路人 / 天空与整体光影）",
  "edit_prompt": "仅非 reject 时填写：优化后的即梦中文修图提示词",
  "reason": "仅 reject 时填写：明确说明涉及何种材质或画风变化、为何脱离写实风格",
  "reply": "给用户看的一句话自然回复，中文，不超过 45 字"
}"""


def make_jimeng_plan(instruction: str, image_url: str = "") -> dict:
    """任务模式专用：严格审核画风/材质红线 + 自动生成优化后的即梦修图提示词。"""
    text = (instruction or "").strip()
    if not text:
        raise AgentEditError("instruction 不能为空", code="invalid")

    hit = style_guard.detect_style_intent(text)
    if hit:
        return _reject(
            f"请求涉及画面材质或画风变化（命中「{hit}」），已脱离写实摄影风格",
            f"审核不通过：「{hit}」涉及画面材质或画风变化，脱离写实摄影风格，无法执行",
        )
    if len(text) > 1000:
        raise AgentEditError("指令过长（上限 1000 字）", code="invalid")

    raw = None
    if llm.is_available():
        try:
            user_parts: list[dict] = [{"type": "text", "text": f"用户修改要求：{text}"}]
            img_part = llm.image_part(image_url) if image_url else None
            if img_part:
                user_parts.append(img_part)
            raw = llm.chat_json(
                [
                    {"role": "system", "content": _JIMENG_OPTIMIZER_PROMPT},
                    {"role": "user", "content": user_parts if img_part else f"用户修改要求：{text}"},
                ],
                model=llm.LLM_VISION_MODEL if img_part else llm.LLM_CHAT_MODEL,
                max_tokens=550,
                temperature=0.15,
            )
        except llm.LlmUnavailable as exc:
            logger.warning("即梦提示词优化调用大模型失败，走本地优化兜底: %s", exc)

    plan = _extract_json(raw) if raw else None
    if not plan:
        plan = _local_jimeng_plan(text)
        plan["source"] = "local"
    else:
        plan["source"] = "llm"

    return _normalize_jimeng_plan(plan, text)


def _local_jimeng_plan(instruction: str) -> dict:
    """无 LLM 时的确定性即梦提示词优化兜底。"""
    text = instruction.strip()
    if any(w in text for w in _ERASE_WORDS):
        return {
            "action": "erase",
            "target": text,
            "edit_prompt": (
                f"依据真实照片执行局部无痕消除：{text}。用周边真实环境纹理、透视线条与自然光影无缝补齐被消除区域，"
                "保持画面其余主体、构图、景深与原始摄影质感完全不变"
            ),
            "reply": "已优化消除提示词，交由即梦无痕处理中",
        }
    if any(w in text for w in _ADD_WORDS):
        return {
            "action": "add",
            "target": text,
            "edit_prompt": (
                f"在原始真实照片中自然融合新增内容：{text}。保证新增物体的比例透视、受光方向、阴影软硬程度、色温与镜头景深"
                "和原图完全统一，保持真实光学摄影质感"
            ),
            "reply": "已优化融合提示词，交由即梦写实生成中",
        }
    if any(w in text for w in _COLOR_WORDS):
        return {
            "action": "recolor",
            "target": text,
            "edit_prompt": (
                f"在原始真实照片上进行自然写实的色彩调整：{text}。保留物体原有材质纹理、高光反射与暗部层次，"
                "颜色过渡真实自然，不破坏其他区域色彩与整体摄影质感"
            ),
            "reply": "已优化调色提示词，交由即梦写实处理中",
        }
    return {
        "action": "enhance",
        "target": "整体画面与光影",
        "edit_prompt": (
            f"在原始真实照片基础上按要求进行写实摄影精修：{text}。保留原构图、人物五官、物体材质与空间关系，"
            "优化曝光层次、色彩通透度与光影质感，保持自然真实的相机直出观感"
        ),
        "reply": "已自动生成优化提示词并交由即梦处理",
    }


def _normalize_jimeng_plan(plan: dict, instruction: str) -> dict:
    action = str(plan.get("action") or "").strip().lower()
    if action not in VALID_ACTIONS:
        action = "enhance"

    if action == "reject":
        reason = str(plan.get("reason") or "").strip() or "该请求涉及画面材质或画风变化，脱离写实摄影风格"
        reply = str(plan.get("reply") or "").strip() or f"审核不通过：{reason}"
        return {
            "action": "reject",
            "reason": reason,
            "reply": reply,
            "source": plan.get("source", "llm"),
        }

    prompt = str(plan.get("edit_prompt") or "").strip()
    if not prompt:
        prompt = _local_jimeng_plan(instruction)["edit_prompt"]

    leak = style_guard.detect_style_intent(prompt)
    if leak:
        return _reject(
            f"生成的编辑指令夹带非写实材质/画风词「{leak}」",
            "审核不通过：该改动涉及画面材质或画风变化，脱离写实风格，已拒绝执行",
        )

    return {
        "action": action,
        "target": str(plan.get("target") or "").strip() or "画面局部与光影",
        "edit_prompt": prompt,
        "preset": str(plan.get("preset") or ""),
        "strength": float(plan.get("strength", 0.0) or 0.0),
        "reason": "",
        "reply": str(plan.get("reply") or "").strip() or "已生成优化提示词并完成即梦写实精修",
        "source": plan.get("source", "llm"),
    }


def run(instruction: str, image_url: str, *, model: str = "auto", engine: str = "auto") -> dict:
    """执行一条自然语言编辑指令，返回结果与过程信息。

    engine="jimeng"（任务模式）：所有通过写实审核的请求一律自动生成优化提示词交由即梦（Seedream）处理；
    engine="auto"（兼容旧行为）：调色走本地确定性 LUT，内容改动走即梦。
    """
    if not image_url:
        raise AgentEditError("image_url 不能为空", code="invalid")

    path, ref_bytes = load_original(image_url)
    use_jimeng_only = str(engine or "auto").strip().lower() == "jimeng"
    plan = make_jimeng_plan(instruction, image_url) if use_jimeng_only else make_plan(instruction)

    if plan["action"] == "reject":
        raise AgentEditError(plan.get("reason", "审核不通过：该请求脱离写实摄影风格"), plan=plan, code="reject")

    started = time.time()

    # ---------- 兼容旧模式：调色走本地确定性处理 ----------
    if not use_jimeng_only and plan["action"] == "grade":
        with Image.open(path) as raw:
            raw.load()
            original = raw.convert("RGB")

        graded, notes = color_grade.apply_preset(original, plan["preset"], plan["strength"])
        out_bytes = _to_bytes(graded)
        return {
            "plan": plan,
            "image": graded,
            "raw": out_bytes,
            "notes": notes,
            "provider": "local-color-grade",
            "model": "pillow-lut",
            "duration_ms": int((time.time() - started) * 1000),
            "style_check": style_guard.analyze(ref_bytes, out_bytes),
            "retried": False,
            "process_type": "agent_grade",
            "input_url": image_url,
        }

    # ---------- 任务模式 / 内容编辑：优化提示词交由即梦（Seedream）处理 ----------
    if not genimg.is_available():
        raise AgentEditError("即梦图像服务未配置（缺少 ARK_API_KEY）", plan=plan, code="unavailable")

    prompt = f"{plan['edit_prompt']}；{style_guard.PRESERVE_SUFFIX}"
    result = genimg.generate(prompt, model=model, image_url=image_url)

    check = style_guard.analyze(ref_bytes, result["raw"])
    retried = False

    if not check["passed"]:
        logger.warning("首次出图判定画风/材质漂移，用加固写实指令重试一次: %s", check["reasons"])
        retried = True
        strict_prompt = f"{plan['edit_prompt']}；{style_guard.STRICT_SUFFIX}"
        result = genimg.generate(strict_prompt, model=model, image_url=image_url)
        check = style_guard.analyze(ref_bytes, result["raw"])

    if not check["passed"]:
        raise AgentEditError(
            "审核不通过：生成结果偏离真实摄影材质/画风，已自动拦截",
            plan=plan,
            detail={"style_check": check, "retried": retried},
            code="drift",
        )

    with Image.open(io.BytesIO(result["raw"])) as im:
        im.load()
        generated = im.convert("RGB")

    notes = [f"即梦优化提示词：{plan['edit_prompt']}"] if use_jimeng_only else []

    return {
        "plan": plan,
        "image": generated,
        "raw": result["raw"],
        "notes": notes,
        "provider": "volcengine-ark",
        "model": result["model"],
        "duration_ms": int((time.time() - started) * 1000),
        "style_check": check,
        "retried": retried,
        "process_type": f"agent_{plan['action']}",
        "input_url": image_url,
    }