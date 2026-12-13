# -*- coding: utf-8 -*-
"""
「留白 NEGATIVE SPACE」App 图标渲染器（v2 · 彩色丝带取景框 + AI 星光）
==========================================================================
从 `docs/brand/icon-source-2048.png` 精准抠出无白边 RGBA 前景，一次生成：
  - Android 自适应图标各密度前景层 `mipmap-*/ic_launcher_foreground.png`（108dp 画布，安全区 46.5%）
  - Android 传统/圆形图标 `mipmap-*/ic_launcher.png` 与 `ic_launcher_round.png`
  - Play Store 512 图标、1024 母版、圆/超椭圆蒙版预览、尺寸对照表、明暗版横版组合标
"""

from __future__ import annotations

import os
from collections import deque

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

# 108dp 自适应画布中前景标识占比（46.5% → 在 72dp 可视蒙版内占 ~70%，圆形/超椭圆都不裁角）
ADAPTIVE_FILL_RATIO = 0.465


def extract_clean_mark(source_path: str) -> Image.Image:
    """从白底高分辨率母版中抠出透明背景 RGBA 标识，边缘去白边抗锯齿。"""
    im = Image.open(source_path).convert("RGB")
    arr = np.array(im, dtype=np.float32)
    h, w, _ = arr.shape

    dist = np.linalg.norm(255.0 - arr, axis=2)
    is_white = dist < 16.0
    bg = np.zeros((h, w), dtype=bool)
    q: deque[tuple[int, int]] = deque()
    for sy, sx in ((0, 0), (0, w - 1), (h - 1, 0), (h - 1, w - 1), (h // 2, w // 2)):
        if is_white[sy, sx] and not bg[sy, sx]:
            bg[sy, sx] = True
            q.append((sy, sx))
    while q:
        y, x = q.popleft()
        for ny, nx in ((y - 1, x), (y + 1, x), (y, x - 1), (y, x + 1)):
            if 0 <= ny < h and 0 <= nx < w and not bg[ny, nx] and is_white[ny, nx]:
                bg[ny, nx] = True
                q.append((ny, nx))

    fg_bin = (~bg).astype(np.uint8) * 255
    bg_dilated = np.array(Image.fromarray(bg.astype(np.uint8) * 255).filter(ImageFilter.MaxFilter(7))) > 0
    fringe = bg_dilated & (~bg)

    alpha = np.where(bg, 0.0, 1.0).astype(np.float32)
    fringe_alpha = np.clip((dist - 6.0) / 36.0, 0.0, 1.0)
    alpha = np.where(fringe, np.minimum(alpha, fringe_alpha), alpha)

    outer_aa = bg & (np.array(Image.fromarray(fg_bin).filter(ImageFilter.MaxFilter(5))) > 0) & (dist > 7.5)
    alpha = np.where(outer_aa, np.clip((dist - 7.5) / 28.0, 0.0, 0.6), alpha)

    safe_a = np.maximum(alpha, 0.08)[..., None]
    rgb_clean = np.where(
        (alpha[..., None] > 0.01) & (alpha[..., None] < 0.995),
        np.clip((arr - (1.0 - alpha[..., None]) * 255.0) / safe_a, 0.0, 255.0),
        arr,
    )
    rgba = np.dstack([rgb_clean, alpha * 255.0]).astype(np.uint8)
    fg_img = Image.fromarray(rgba, "RGBA")

    ys, xs = np.where(alpha > 0.05)
    x0, x1, y0, y1 = int(xs.min()), int(xs.max()) + 1, int(ys.min()), int(ys.max()) + 1
    return fg_img.crop((x0, y0, x1, y1))


def make_background(size: int) -> Image.Image:
    """纯净瓷白底（#FFFFFF → #F5F7FA），与 ic_launcher_background.xml 一致。"""
    ys = np.linspace(0.0, 1.0, size, dtype=np.float32)[:, None]
    top = np.array([255.0, 255.0, 255.0], dtype=np.float32)
    mid = np.array([251.0, 252.0, 254.0], dtype=np.float32)
    bot = np.array([245.0, 247.0, 250.0], dtype=np.float32)
    t1 = np.clip(ys / 0.65, 0.0, 1.0)[..., None]
    t2 = np.clip((ys - 0.65) / 0.35, 0.0, 1.0)[..., None]
    rgb = np.where(ys[..., None] <= 0.65, top * (1 - t1) + mid * t1, mid * (1 - t2) + bot * t2)
    rgb = np.broadcast_to(rgb, (size, size, 3)).copy()
    return Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8), "RGB")


def render_foreground(mark: Image.Image, size: int, fill_ratio: float = ADAPTIVE_FILL_RATIO) -> Image.Image:
    """生成透明背景的 108dp 自适应前景 PNG。"""
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    mw = int(round(size * fill_ratio))
    mh = int(round(mw * mark.height / mark.width))
    scaled = mark.resize((mw, mh), Image.LANCZOS)
    canvas.alpha_composite(scaled, ((size - mw) // 2, (size - mh) // 2))
    return canvas


def render_adaptive_full(mark: Image.Image, size: int) -> Image.Image:
    """完整 108dp 自适应画布（背景 + 前景）。"""
    bg = make_background(size).convert("RGBA")
    fg = render_foreground(mark, size, ADAPTIVE_FILL_RATIO)
    return Image.alpha_composite(bg, fg)


def render_visible_icon(mark: Image.Image, size: int) -> Image.Image:
    """生成 72dp 可视区裁切后的完整图标（供商店图、旧版桌面图标与文档使用）。"""
    full_sz = max(size * 3, 1080)
    full = render_adaptive_full(mark, full_sz)
    inset = full_sz // 6  # 18 / 108 = 1/6，中心正好是 72 / 108
    vis = full.crop((inset, inset, full_sz - inset, full_sz - inset))
    return vis.resize((size, size), Image.LANCZOS)


def rounded_mask(size: int, radius_ratio: float) -> Image.Image:
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size * 4 - 1, size * 4 - 1], radius=size * 4 * radius_ratio, fill=255
    )
    return mask.resize((size, size), Image.LANCZOS)


def circle_mask(size: int) -> Image.Image:
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size * 4 - 1, size * 4 - 1], fill=255)
    return mask.resize((size, size), Image.LANCZOS)


def save(img: Image.Image, path: str, rgb: bool = False) -> None:
    os.makedirs(os.path.dirname(path), exist_ok=True)
    (img.convert("RGB") if rgb else img).save(path, "PNG", optimize=True)
    print("  ->", os.path.relpath(path))


def draw_lockup(mark: Image.Image, path: str, dark: bool) -> None:
    """横向组合标（图标 + 留白 + NEGATIVE SPACE + 标语）。"""
    from PIL import ImageFont

    w, h = 1600, 620
    bg = (250, 250, 251) if not dark else (14, 16, 20)
    fg = (17, 19, 24) if not dark else (244, 245, 247)
    sub = (108, 114, 124) if not dark else (150, 156, 166)

    try:
        f_cjk = ImageFont.truetype(r"C:\Windows\Fonts\msyhbd.ttc", 132)
        f_latin = ImageFont.truetype(r"C:\Windows\Fonts\msyh.ttc", 40)
        f_slogan = ImageFont.truetype(r"C:\Windows\Fonts\msyh.ttc", 40)
    except OSError:
        print("  (skip lockup: 缺少中文字体)")
        return

    canvas = Image.new("RGB", (w, h), bg)
    icon = render_visible_icon(mark, 380)
    icon.putalpha(rounded_mask(380, 0.22))
    canvas.paste(icon, (110, (h - 380) // 2), icon)
    if not dark:
        ImageDraw.Draw(canvas).rounded_rectangle(
            [110, (h - 380) // 2, 110 + 380, (h - 380) // 2 + 380],
            radius=380 * 0.22,
            outline=(226, 230, 236),
            width=2,
        )

    d = ImageDraw.Draw(canvas)
    x = 110 + 380 + 76
    d.text((x, 148), "留白", font=f_cjk, fill=fg)

    y = 330
    for ch in "NEGATIVE SPACE":
        d.text((x, y), ch, font=f_latin, fill=sub)
        x += d.textlength(ch, font=f_latin) + (18 if ch != " " else 8)

    d.text((113 + 380 + 78, 402), "记录每一束光", font=f_slogan, fill=sub)
    save(canvas, path, rgb=True)


def main() -> None:
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    brand = os.path.join(root, "docs", "brand")
    res = os.path.join(root, "project", "MPfor200", "app", "src", "main", "res")
    src = os.path.join(brand, "icon-source-2048.png")

    print("extracting mark from", src)
    mark = extract_clean_mark(src)

    print("adaptive foreground densities…")
    for name, px in {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}.items():
        save(render_foreground(mark, px), os.path.join(res, f"mipmap-{name}", "ic_launcher_foreground.png"))

    print("legacy & round densities…")
    for name, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
        sq = render_visible_icon(mark, px)
        sq.putalpha(rounded_mask(px, 0.22))
        save(sq, os.path.join(res, f"mipmap-{name}", "ic_launcher.png"))
        rd = render_visible_icon(mark, px)
        rd.putalpha(circle_mask(px))
        save(rd, os.path.join(res, f"mipmap-{name}", "ic_launcher_round.png"))

    print("brand master & store…")
    save(render_visible_icon(mark, 1024), os.path.join(brand, "icon-master-1024.png"), rgb=True)
    save(render_visible_icon(mark, 512), os.path.join(brand, "play-store-icon-512.png"), rgb=True)

    r = render_visible_icon(mark, 512)
    r.putalpha(circle_mask(512))
    save(r, os.path.join(brand, "icon-round-512.png"))

    s = render_visible_icon(mark, 512)
    s.putalpha(rounded_mask(512, 0.24))
    save(s, os.path.join(brand, "icon-squircle-512.png"))

    print("size sheet…")
    sizes = [512, 192, 96, 48, 32, 24]
    pad = 48
    sheet = Image.new("RGB", (sum(sizes) + pad * (len(sizes) + 1), max(sizes) + pad * 2 + 44), (235, 238, 242))
    d = ImageDraw.Draw(sheet)
    x = pad
    for sz in sizes:
        icon = render_visible_icon(mark, sz)
        icon.putalpha(rounded_mask(sz, 0.22))
        sheet.paste(icon, (x, pad + (max(sizes) - sz) // 2), icon)
        d.text((x, pad + max(sizes) + 12), f"{sz}px", fill=(90, 96, 104))
        x += sz + pad
    save(sheet, os.path.join(brand, "icon-size-sheet.png"), rgb=True)

    print("adaptive preview…")
    canvas = Image.new("RGB", (1180, 460), (235, 238, 242))
    full_1080 = render_adaptive_full(mark, 1080)
    vis_720 = render_visible_icon(mark, 720)
    labels = ["full-bleed 108dp", "circle mask", "squircle mask"]
    for i, label in enumerate(labels):
        if i == 0:
            tile = full_1080.resize((360, 360), Image.LANCZOS)
        elif i == 1:
            tile = vis_720.copy()
            tile.putalpha(circle_mask(720))
            tile = tile.resize((360, 360), Image.LANCZOS)
        else:
            tile = vis_720.copy()
            tile.putalpha(rounded_mask(720, 0.26))
            tile = tile.resize((360, 360), Image.LANCZOS)
        canvas.paste(tile, (60 + i * 380, 40), tile)
        ImageDraw.Draw(canvas).text((60 + i * 380, 418), label, fill=(90, 96, 104))
    save(canvas, os.path.join(brand, "icon-adaptive-preview.png"), rgb=True)

    print("lockup…")
    draw_lockup(mark, os.path.join(brand, "logo-lockup-light.png"), dark=False)
    draw_lockup(mark, os.path.join(brand, "logo-lockup-dark.png"), dark=True)


if __name__ == "__main__":
    main()
