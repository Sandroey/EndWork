"""画风护栏 / 调色 / 自然语言规划的单元测试（全部本地，不联网）。

守的是这条产品红线：只允许改内容和色调，不允许把照片变成卡通、赛博朋克等画风。
"""
from __future__ import annotations

import io

import pytest
from PIL import Image, ImageDraw, ImageFilter, ImageOps

from app.services import agent_edit, color_grade, style_guard


def _photo() -> Image.Image:
    """造一张有天空/地面/建筑/云、带细颗粒的测试图（近似真实照片的纹理量）。"""
    img = Image.new("RGB", (480, 360), (118, 176, 226))
    d = ImageDraw.Draw(img)
    for y in range(0, 200):
        t = y / 200
        d.line([(0, y), (480, y)], fill=(int(110 + 40 * t), int(170 + 30 * t), int(230 - 20 * t)))
    d.rectangle([0, 232, 480, 360], fill=(88, 148, 74))
    d.rectangle([168, 150, 300, 232], fill=(186, 62, 52))
    d.polygon([(158, 150), (234, 104), (310, 150)], fill=(142, 44, 36))
    d.rectangle([214, 184, 250, 232], fill=(92, 62, 42))
    d.ellipse([350, 40, 420, 78], fill=(250, 250, 246))
    # 加细颗粒，让边缘强度达到真实照片量级（否则边缘比值判据不适用）
    noise = Image.effect_noise(img.size, 22).convert("L")
    return Image.blend(img, Image.merge("RGB", (noise, noise, noise)), 0.10)


def _flat_illustration() -> Image.Image:
    """纯色块插画：边缘强度很低，边缘比值判据应当被跳过。"""
    img = Image.new("RGB", (480, 360), (120, 180, 230))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 240, 480, 360], fill=(86, 150, 72))
    d.rectangle([170, 150, 310, 240], fill=(188, 62, 52))
    d.polygon([(160, 150), (240, 100), (320, 150)], fill=(140, 42, 36))
    return img


def _to_bytes(img: Image.Image, quality: int = 92) -> bytes:
    buf = io.BytesIO()
    img.save(buf, format="JPEG", quality=quality)
    return buf.getvalue()


class TestStyleIntent:
    """第一层：指令措辞的确定性拦截。"""

    @pytest.mark.parametrize("word", ["卡通", "漫画", "动漫", "赛博朋克", "水彩", "油画",
                                      "素描", "像素风", "3D渲染", "插画", "波普"])
    def test_blocks_style_change_words(self, word: str) -> None:
        assert style_guard.detect_style_intent(f"把这张照片变成{word}") is not None

    @pytest.mark.parametrize("text", ["把照片调成胶片色调", "想要青橙电影感", "提高通透感",
                                      "整体暖一点", "把屋顶换成蓝色", "去掉那朵云"])
    def test_allows_tonal_and_content_words(self, text: str) -> None:
        assert style_guard.detect_style_intent(text) is None


class TestAnalyze:
    """第二层：输出图的漂移检测。"""

    def test_identical_image_passes(self) -> None:
        raw = _to_bytes(_photo())
        result = style_guard.analyze(raw, raw)
        assert result["passed"] is True
        assert result["reasons"] == []

    def test_strong_color_shift_passes_because_tonal_change_is_legal(self) -> None:
        photo = _photo()
        graded, _ = color_grade.apply_preset(photo, "teal_orange", 1.0)
        assert style_guard.analyze(_to_bytes(photo), _to_bytes(graded))["passed"] is True

    def test_posterized_edgy_image_fails(self) -> None:
        """降低色阶 + 强化边缘 = 典型的"被画出来"，应当判为漂移。"""
        photo = _photo()
        cartoon = ImageOps.posterize(photo, 3).filter(ImageFilter.EDGE_ENHANCE_MORE)
        result = style_guard.analyze(_to_bytes(photo), _to_bytes(cartoon))
        assert result["passed"] is False
        assert result["reasons"]

    def test_oversaturated_image_fails(self) -> None:
        from PIL import ImageEnhance

        photo = _photo()
        vivid = ImageEnhance.Color(photo).enhance(3.2)
        result = style_guard.analyze(_to_bytes(photo), _to_bytes(vivid))
        assert result["passed"] is False

    def test_broken_bytes_do_not_raise(self) -> None:
        result = style_guard.analyze(b"not an image", b"still not an image")
        assert result["passed"] is False
        assert result["reasons"]

    def test_flat_reference_skips_edge_ratio(self) -> None:
        """纯色块插画当输入时，边缘比值不可信，应跳过该项而不是误杀。"""
        flat = _flat_illustration()
        richer = flat.filter(ImageFilter.EDGE_ENHANCE)
        result = style_guard.analyze(_to_bytes(flat), _to_bytes(richer))
        assert result["metrics"]["edge_check_applied"] is False


class TestColorGrade:
    """调色预设：确定性、不动内容、不触发漂移。"""

    @pytest.mark.parametrize("preset", [item["key"] for item in color_grade.describe_presets()])
    def test_every_preset_keeps_size_and_passes_guard(self, preset: str) -> None:
        photo = _photo()
        graded, notes = color_grade.apply_preset(photo, preset)
        assert graded.size == photo.size
        assert graded.mode == "RGB"
        assert notes
        assert style_guard.analyze(_to_bytes(photo), _to_bytes(graded))["passed"] is True

    @pytest.mark.parametrize(
        ("alias", "expected"),
        [("胶片", "film"), ("菲林", "film"), ("青橙", "teal_orange"), ("电影感", "teal_orange"),
         ("通透", "clean"), ("暖调", "warm"), ("冷调", "cool"), ("人像", "portrait")],
    )
    def test_resolve_chinese_alias(self, alias: str, expected: str) -> None:
        assert color_grade.resolve_preset(alias) == expected

    def test_unknown_preset_rejected(self) -> None:
        assert color_grade.resolve_preset("赛博朋克") is None
        with pytest.raises(ValueError):
            color_grade.apply_preset(_photo(), "不存在")

    def test_strength_blends_toward_original(self) -> None:
        photo = _photo()
        full, _ = color_grade.apply_preset(photo, "moody", 1.0)
        weak, _ = color_grade.apply_preset(photo, "moody", 0.2)
        diff_full = sum(abs(a - b) for a, b in zip(full.tobytes()[:3000], photo.tobytes()[:3000]))
        diff_weak = sum(abs(a - b) for a, b in zip(weak.tobytes()[:3000], photo.tobytes()[:3000]))
        assert diff_weak < diff_full


class TestPlan:
    """规划层：分类正确、该拒的拒、兜底不越界。"""

    def test_style_request_is_rejected_without_calling_model(self) -> None:
        plan = agent_edit.make_plan("把这张照片变成赛博朋克霓虹画风")
        assert plan["action"] == "reject"
        assert plan["source"] == "guard"
        assert "赛博朋克" in plan["reason"]

    def test_to_grade_maps_to_preset(self) -> None:
        plan = agent_edit.make_plan("把照片调成胶片色调")
        assert plan["action"] == "grade"
        assert plan["preset"] == "film"
        assert 0.1 <= plan["strength"] <= 1.0

    def test_erase_and_add_and_recolor(self) -> None:
        assert agent_edit.make_plan("去掉天空里的那朵云")["action"] == "erase"
        assert agent_edit.make_plan("在草地上加一棵小树")["action"] == "add"
        assert agent_edit.make_plan("把屋顶换成蓝色")["action"] == "recolor"

    def test_vague_request_falls_back_to_safe_grade(self) -> None:
        plan = agent_edit.make_plan("帮我弄得好看一点")
        assert plan["action"] == "grade"
        assert plan["preset"] == "clean"

    def test_empty_instruction_rejected(self) -> None:
        with pytest.raises(agent_edit.AgentEditError):
            agent_edit.make_plan("   ")

    def test_style_leak_inside_edit_prompt_is_blocked(self) -> None:
        """模型自己写的 edit_prompt 若夹带画风要求，也要拦下来。"""
        plan = agent_edit._normalize_plan(
            {"action": "erase", "edit_prompt": "擦掉这棵树，并把整张图变成水彩插画"},
            "去掉这棵树",
        )
        assert plan["action"] == "reject"

    def test_extract_json_tolerates_fences_and_noise(self) -> None:
        assert agent_edit._extract_json('```json\n{"action":"grade"}\n```') == {"action": "grade"}
        assert agent_edit._extract_json('随便说一句 {"action":"add"} 结尾') == {"action": "add"}
        assert agent_edit._extract_json("完全不是 JSON") is None