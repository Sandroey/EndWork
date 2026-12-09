"""图像调色 —— 确定性色调调整，不经过生成模型。

为什么调色不交给 Seedream：
  用户要的是"色调风格"（胶片、青橙、冷暖、通透），这是像素级的色彩映射；
  交给生成式模型既慢（10~80 秒）、又不确定，还可能顺手把画风改掉。
  这里用 LUT + 蒙版分离调色，同一输入永远得到同一输出，方便论文里做对比实验。

所有预设都只改色彩分布，不改内容、不加纹理、不改变渲染方式。
"""
from __future__ import annotations

from PIL import Image, ImageChops, ImageEnhance, ImageFilter

# 预设名 -> (中文说明, 别名)
PRESETS: dict[str, tuple[str, tuple[str, ...]]] = {
    "none": ("原图：不做任何调色，保持原始色彩", ("原图", "不调色", "无")),
    "film": ("胶片：提亮暗部、轻微降饱和、暖调高光", ("胶片", "菲林", "复古")),
    "teal_orange": ("青橙：暗部压青、高光偏橙，电影常用", ("青橙", "电影感", "电影色调")),
    "clean": ("通透：提对比、加清晰度、轻提饱和", ("通透", "清新", "干净")),
    "warm": ("暖调：整体偏暖，适合日落与人像", ("暖调", "暖色", "温暖")),
    "cool": ("冷调：整体偏冷，适合雪景与清晨", ("冷调", "冷色", "清冷")),
    "bright": ("高调：整体提亮、低对比，空气感", ("高调", "明亮", "空气感")),
    "moody": ("低调：压暗、加深暗部，氛围感", ("低调", "暗调", "氛围")),
    "portrait": ("人像：轻微暖调 + 暗部提亮，肤色友好", ("人像", "人像调色", "肤色")),
}


def _clamp(value: float) -> int:
    return 0 if value < 0 else (255 if value > 255 else int(round(value)))


def _lut(func) -> list[int]:
    return [_clamp(func(i)) for i in range(256)]


def _curve(contrast: float = 0.0, lift: float = 0.0, gamma: float = 1.0) -> list[int]:
    """生成一条影调曲线：对比度（S 形）、暗部抬升、gamma。"""
    table = []
    for i in range(256):
        x = i / 255.0
        if contrast:
            x = 0.5 + (x - 0.5) * (1.0 + contrast)
        if gamma != 1.0:
            x = max(x, 0.0) ** gamma
        if lift:
            x = x * (1.0 - lift) + lift
        table.append(_clamp(x * 255))
    return table


def _offset_by_mask(channel: Image.Image, mask: Image.Image, delta: float) -> Image.Image:
    """channel 按 mask 强度加上（或减去）delta 级色阶。只改色彩不动结构。"""
    if not delta:
        return channel
    amount = mask.point(lambda v: _clamp(abs(delta) * v / 255))
    return ImageChops.add(channel, amount) if delta > 0 else ImageChops.subtract(channel, amount)


def _split_tone(
    img: Image.Image, shadow_rgb: tuple[float, float, float],
    highlight_rgb: tuple[float, float, float],
) -> Image.Image:
    """暗部压一种色、高光压另一种色（色阶偏移，不替换像素，保留原有层次）。"""
    luma = img.convert("L")
    sh_mask = Image.eval(luma, lambda v: int((255 - v) * 0.45 / 255 * 255))
    hl_mask = Image.eval(luma, lambda v: int(v * 0.45))
    channels = list(img.split())
    for i in range(3):
        channels[i] = _offset_by_mask(channels[i], sh_mask, shadow_rgb[i])
        channels[i] = _offset_by_mask(channels[i], hl_mask, highlight_rgb[i])
    return Image.merge("RGB", channels)


def _blend_tint(img: Image.Image, delta: tuple[int, int, int], amount: float) -> Image.Image:
    """整幅加色偏：按 amount 比例把每个通道整体推 delta 级色阶。"""
    channels = list(img.split())
    for i in range(3):
        shift = delta[i] * amount
        channels[i] = channels[i].point(lambda v, s=shift: _clamp(v + s))
    return Image.merge("RGB", channels)


def apply_preset(img: Image.Image, preset: str, strength: float = 1.0) -> tuple[Image.Image, list[str]]:
    """返回 (处理后的图, 操作说明)。strength 0~1 用于和原图混合。"""
    key = resolve_preset(preset)
    if key is None:
        raise ValueError(f"未知调色预设: {preset}")

    base = img.convert("RGB")
    notes: list[str] = []

    if key == "none":
        work = base
        notes += ["保持原图，不做调色"]
    elif key == "film":
        work = base.point(_curve(contrast=0.10, lift=0.045, gamma=1.02) * 3)
        work = ImageEnhance.Color(work).enhance(0.94)
        work = _blend_tint(work, (12, 4, -10), 0.18)
        notes += ["S 曲线 +10%", "暗部抬升 4.5%", "降饱和 6%", "高光偏暖"]
    elif key == "teal_orange":
        work = base.point(_curve(contrast=0.12) * 3)
        work = _split_tone(work, shadow_rgb=(-14, 6, 16), highlight_rgb=(16, 6, -14))
        work = ImageEnhance.Color(work).enhance(1.05)
        notes += ["对比 +12%", "阴影压青", "高光偏橙", "饱和 +5%"]
    elif key == "clean":
        work = base.point(_curve(contrast=0.16, lift=0.02) * 3)
        work = work.filter(ImageFilter.UnsharpMask(radius=1.4, percent=70, threshold=4))
        work = ImageEnhance.Color(work).enhance(1.08)
        notes += ["对比 +16%", "USM 清晰度 70%", "饱和 +8%"]
    elif key == "warm":
        work = _blend_tint(base.point(_curve(contrast=0.06) * 3), (18, 4, -18), 0.35)
        notes += ["对比 +6%", "整体偏暖"]
    elif key == "cool":
        work = _blend_tint(base.point(_curve(contrast=0.06) * 3), (-16, 2, 20), 0.35)
        notes += ["对比 +6%", "整体偏冷"]
    elif key == "bright":
        work = base.point(_curve(contrast=-0.10, lift=0.10, gamma=0.94) * 3)
        notes += ["对比 -10%", "暗部抬升 10%", "整体提亮"]
    elif key == "moody":
        work = base.point(_curve(contrast=0.18, gamma=1.10) * 3)
        work = ImageEnhance.Brightness(work).enhance(0.90)
        notes += ["对比 +18%", "gamma 1.10", "亮度 -10%"]
    elif key == "portrait":
        work = base.point(_curve(contrast=0.05, lift=0.06) * 3)
        work = _blend_tint(work, (10, 4, -6), 0.20)
        work = ImageEnhance.Color(work).enhance(1.02)
        notes += ["对比 +5%", "暗部抬升 6%", "轻微暖调"]
    else:  # pragma: no cover
        work = base

    if strength < 1.0:
        strength = max(0.0, min(1.0, strength))
        work = Image.blend(base, work, strength)
        notes.append(f"强度 {int(strength * 100)}%")

    return work, notes


def resolve_preset(name: str) -> str | None:
    """支持英文 key 和中文别名，返回规范 key。"""
    if not name:
        return None
    raw = name.strip()
    lowered = raw.lower()
    if lowered in PRESETS:
        return lowered
    for key, (_, aliases) in PRESETS.items():
        if raw in aliases or any(a in raw for a in aliases):
            return key
    return None


def describe_presets() -> list[dict]:
    return [
        {"key": key, "label": label, "aliases": list(aliases)}
        for key, (label, aliases) in PRESETS.items()
    ]