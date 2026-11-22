# -*- coding: utf-8 -*-
"""
「留白 NEGATIVE SPACE」App 图标渲染器
==========================================================================
一次生成：Play Store 512 图标、自适应图标预览、各密度旧版图标、尺寸对照表。

设计说明
--------
一个"没有画满"的取景框：圆角方框在右上角**缺了一角**，一颗青色的太阳
正好从缺口里溢出去。框内留白，主体让位——这就是「留白」。

几何全部以 108×108 设计稿坐标书写（与
project/MPfor200/app/src/main/res/drawable/ic_launcher_foreground.xml
里的 pathData 一一对应），渲染时放大 4096 再降采样，保证边缘干净。

Google Play 规范：512×512、32-bit PNG、不带 alpha、不要自带圆角/阴影。
自适应图标：108dp 画布，内容全部落在中心 72dp 的安全区内。
"""

from __future__ import annotations

import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

# ---------------------------------------------------------------- 设计常量

UNIT = 108.0
FRAME_L, FRAME_T, FRAME_R_EDGE, FRAME_B = 30.0, 30.0, 78.0, 78.0
FRAME_RADIUS = 11.0
FRAME_STROKE = 5.6
# 缺口：顶边到 57 为止，右边到 51 为止；右上角整段圆弧不画
GAP_TOP_X = 57.0
GAP_RIGHT_Y = 51.0

SUN_CENTER = (70.0, 37.0)
SUN_RADIUS = 9.0

BG_TOP = (13, 15, 21)
BG_BOTTOM = (4, 5, 8)
GLOW_CENTER = (0.72, 0.28)
GLOW_RADIUS = 0.56
GLOW_RGB = (0, 210, 252)
GLOW_ALPHA = 48

FRAME_TOP_RGB = (255, 255, 255)
FRAME_BOTTOM_RGB = (196, 208, 220)
SUN_INNER = (168, 252, 255)
SUN_OUTER = (0, 172, 224)

SS = 4096


def lerp(c1, c2, t):
    return tuple(int(round(c1[i] + (c2[i] - c1[i]) * t)) for i in range(3))


def arc_points(cx, cy, r, a0, a1, steps=90):
    pts = []
    for i in range(steps + 1):
        a = math.radians(a0 + (a1 - a0) * i / steps)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts


def frame_path(scale):
    x0, y0, x1, y1 = (FRAME_L * scale, FRAME_T * scale,
                      FRAME_R_EDGE * scale, FRAME_B * scale)
    r = FRAME_RADIUS * scale
    pts = [(GAP_TOP_X * scale, y0), (x0 + r, y0)]
    pts += arc_points(x0 + r, y0 + r, r, 270, 180)
    pts.append((x0, y1 - r))
    pts += arc_points(x0 + r, y1 - r, r, 180, 90)
    pts.append((x1 - r, y1))
    pts += arc_points(x1 - r, y1 - r, r, 90, 0)
    pts.append((x1, GAP_RIGHT_Y * scale))
    # 去重（相邻点重合会让折线描边在连接处炸出细刺）
    out = [pts[0]]
    for p in pts[1:]:
        if abs(p[0] - out[-1][0]) > 1e-6 or abs(p[1] - out[-1][1]) > 1e-6:
            out.append(p)
    return out


def resample(pts, step):
    out = [pts[0]]
    for i in range(1, len(pts)):
        (x0, y0), (x1, y1) = pts[i - 1], pts[i]
        dist = math.hypot(x1 - x0, y1 - y0)
        n = max(1, int(math.ceil(dist / step)))
        for k in range(1, n + 1):
            t = k / n
            out.append((x0 + (x1 - x0) * t, y0 + (y1 - y0) * t))
    return out


def stroke(draw, pts, width, color_fn):
    """把折线画成"胶囊描边"：密集采样 + 圆点堆叠，任何角度都不会有接缝/毛刺。"""
    step = max(0.6, width / 4.0)
    dense = resample(pts, step)
    r = width / 2.0
    n = len(dense) - 1 or 1
    for i, (x, y) in enumerate(dense):
        color = color_fn(i / n)
        draw.ellipse([x - r, y - r, x + r, y + r], fill=color)


def make_background(size):
    ys, xs = np.mgrid[0:size, 0:size].astype(np.float32)
    t = (ys / max(1, size - 1))[..., None]
    base = np.array(BG_TOP, np.float32) * (1 - t) + np.array(BG_BOTTOM, np.float32) * t
    cx, cy = GLOW_CENTER[0] * size, GLOW_CENTER[1] * size
    d = np.sqrt((xs - cx) ** 2 + (ys - cy) ** 2) / (GLOW_RADIUS * size)
    k = (np.clip(1.0 - d, 0.0, 1.0) ** 2.4 * (GLOW_ALPHA / 255.0))[..., None]
    rgb = base * (1 - k) + np.array(GLOW_RGB, np.float32) * k
    return Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8), "RGB")


def draw_mark(img):
    size = img.width
    scale = size / UNIT
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    # 取景框：上亮下暗的白色，模拟"纸"的受光
    w = FRAME_STROKE * scale
    stroke(
        d,
        frame_path(scale),
        w,
        lambda t: lerp(FRAME_TOP_RGB, FRAME_BOTTOM_RGB, min(1.0, t * 1.15)) + (244,),
    )

    # 太阳：径向渐变 + 柔光
    scx, scy = SUN_CENTER[0] * scale, SUN_CENTER[1] * scale
    sr = SUN_RADIUS * scale
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gr = sr * 2.6
    gd.ellipse([scx - gr, scy - gr, scx + gr, scy + gr], fill=SUN_OUTER + (86,))
    glow = glow.filter(ImageFilter.GaussianBlur(sr * 0.62))
    layer = Image.alpha_composite(layer, glow)

    sun = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sun)
    steps = 160
    for i in range(steps, 0, -1):
        t = i / steps
        r = sr * t
        color = lerp(SUN_INNER, SUN_OUTER, min(1.0, t ** 0.8))
        sd.ellipse([scx - r, scy - r, scx + r, scy + r], fill=color + (255,))
    layer = Image.alpha_composite(layer, sun)

    return Image.alpha_composite(img.convert("RGBA"), layer)


def render(size):
    big = draw_mark(make_background(SS))
    # 4096 上描边由圆点堆叠而成，边缘会有 1px 级的锯齿；
    # 先轻微高斯再做 LANCZOS，缩小后边缘是干净的抗锯齿而不是毛边。
    big = big.filter(ImageFilter.GaussianBlur(SS / 1400.0))
    return big.resize((size, size), Image.LANCZOS)


def rounded_mask(size, radius_ratio):
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size * 4 - 1, size * 4 - 1], radius=size * 4 * radius_ratio, fill=255
    )
    return mask.resize((size, size), Image.LANCZOS)


def circle_mask(size):
    mask = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size * 4 - 1, size * 4 - 1], fill=255)
    return mask.resize((size, size), Image.LANCZOS)


def save(img, path, rgb=False):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    (img.convert("RGB") if rgb else img).save(path, "PNG", optimize=True)
    print("  ->", os.path.relpath(path))


def draw_lockup(path, dark: bool):
    """
    横向组合标（图标 + 中文名 + 英文名 + 标语）。
    图标是主资产；这里是给启动页 / 关于页 / 文档用的版式示例，不是商店图标。
    """
    from PIL import ImageFont

    W, H = 1600, 620
    bg = (250, 250, 251) if not dark else (7, 8, 11)
    fg = (17, 19, 24) if not dark else (244, 245, 247)
    sub = (108, 114, 124) if not dark else (150, 156, 166)

    try:
        f_cjk = ImageFont.truetype(r"C:\Windows\Fonts\msyhbd.ttc", 132)
        f_latin = ImageFont.truetype(r"C:\Windows\Fonts\msyh.ttc", 40)
        f_slogan = ImageFont.truetype(r"C:\Windows\Fonts\msyh.ttc", 40)
    except OSError:
        print("  (skip lockup: 缺少中文字体)")
        return

    canvas = Image.new("RGB", (W, H), bg)
    icon = render(380)
    icon.putalpha(rounded_mask(380, 0.22))
    canvas.paste(icon, (110, (H - 380) // 2), icon)
    if dark:
        # 深底上的深色图标会糊进背景，补一圈极淡的描边把它"托"起来
        ImageDraw.Draw(canvas).rounded_rectangle(
            [110, (H - 380) // 2, 110 + 380, (H - 380) // 2 + 380],
            radius=380 * 0.22, outline=(255, 255, 255, 26), width=2
        )

    d = ImageDraw.Draw(canvas)
    x = 110 + 380 + 76
    d.text((x, 148), "留白", font=f_cjk, fill=fg)

    # 英文名逐字拉开字距，和中文名的重量形成对比
    y = 330
    for ch in "NEGATIVE SPACE":
        d.text((x, y), ch, font=f_latin, fill=sub)
        x += d.textlength(ch, font=f_latin) + (18 if ch != " " else 8)

    d.text((113 + 380 + 78, 402), "记录每一束光", font=f_slogan, fill=sub)
    save(canvas, path, rgb=True)


def main():
    root = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
    brand = os.path.join(root, "docs", "brand")
    res = os.path.join(root, "project", "MPfor200", "app", "src", "main", "res")

    print("master…")
    save(render(1024), os.path.join(brand, "icon-master-1024.png"), rgb=True)

    print("play store 512…")
    save(render(512), os.path.join(brand, "play-store-icon-512.png"), rgb=True)

    print("masks…")
    r = render(512)
    r.putalpha(circle_mask(512))
    save(r, os.path.join(brand, "icon-round-512.png"))
    s = render(512)
    s.putalpha(rounded_mask(512, 0.22))
    save(s, os.path.join(brand, "icon-squircle-512.png"))

    print("legacy densities…")
    for name, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96,
                     "xxhdpi": 144, "xxxhdpi": 192}.items():
        sq = render(px)
        sq.putalpha(rounded_mask(px, 0.20))
        save(sq, os.path.join(res, f"mipmap-{name}", "ic_launcher.png"))
        rd = render(px)
        rd.putalpha(circle_mask(px))
        save(rd, os.path.join(res, f"mipmap-{name}", "ic_launcher_round.png"))

    print("size sheet…")
    sizes = [512, 192, 96, 48, 32, 24]
    pad = 48
    sheet = Image.new("RGB", (sum(sizes) + pad * (len(sizes) + 1),
                              max(sizes) + pad * 2 + 44), (238, 240, 243))
    d = ImageDraw.Draw(sheet)
    x = pad
    for size in sizes:
        icon = render(size)
        icon.putalpha(rounded_mask(size, 0.22))
        sheet.paste(icon, (x, pad + (max(sizes) - size) // 2), icon)
        d.text((x, pad + max(sizes) + 12), f"{size}px", fill=(90, 96, 104))
        x += size + pad
    save(sheet, os.path.join(brand, "icon-size-sheet.png"), rgb=True)

    print("adaptive preview…")
    canvas = Image.new("RGB", (1180, 460), (238, 240, 243))
    base = render(1080)
    labels = ["full-bleed 108dp", "circle mask", "squircle mask"]
    for i, label in enumerate(labels):
        tile = base.copy()
        if i == 1:
            tile.putalpha(circle_mask(1080))
        elif i == 2:
            tile.putalpha(rounded_mask(1080, 0.26))
        tile = tile.resize((360, 360), Image.LANCZOS)
        canvas.paste(tile, (60 + i * 380, 40), tile)
        ImageDraw.Draw(canvas).text((60 + i * 380, 418), label, fill=(90, 96, 104))
    save(canvas, os.path.join(brand, "icon-adaptive-preview.png"), rgb=True)

    print("lockup…")
    draw_lockup(os.path.join(brand, "logo-lockup-light.png"), dark=False)
    draw_lockup(os.path.join(brand, "logo-lockup-dark.png"), dark=True)


if __name__ == "__main__":
    main()