"""批量裁掉截图底部 560px（开发期截玻璃效果用）。

用法：
    python crop_tool.py now frost-compact v2-frosted

默认在 D:\\EndWork\\docs\\screenshots\\lab 下读 <name>.png，
写出 <name>-crop.png；也可用 --dir 指定目录。
"""
from pathlib import Path
import sys

from PIL import Image

args = sys.argv[1:]
base = Path(r"D:\EndWork\docs\screenshots\lab")
if args and args[0] == "--dir":
    base = Path(args[1])
    args = args[2:]

for name in args:
    p = base / f"{name}.png"
    out = base / f"{name}-crop.png"
    im = Image.open(p)
    w, h = im.size
    im.crop((0, h - 560, w, h)).save(out)
    print(out, w, h)