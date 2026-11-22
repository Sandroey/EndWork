"""把 StudioActivity 里的调色盘面板迁到 screens/studio/GradePanel.kt。

做法：按大括号配平定位三个函数（GradePanel / PresetChip / ParamSlider）
并整段删除；再补一个 import。全程 UTF-8 显式读写 + 健全性检查。

⚠️ 不要用 PowerShell 的 Get-Content/Set-Content 改这种含中文的 Kotlin 文件：
   它会按 ANSI 误读 UTF-8，把全部中文字符串写成乱码（本仓库踩过一次）。
"""
from __future__ import annotations

import sys
from pathlib import Path

TARGET = Path(
    r"D:\EndWork\project\MPfor200\app\src\main\java\com\example\mpfor200\screens\StudioActivity.kt"
)

# 要删除的函数（新实现已搬到 screens/studio/GradePanel.kt）
TO_REMOVE = [
    "private fun GradePanel(",
    "private fun PresetChip(",
    "private fun ParamSlider(",
]


def find_block(lines: list[str], marker: str) -> tuple[int, int]:
    start = None
    for i, line in enumerate(lines):
        if marker in line:
            start = i
            break
    if start is None:
        raise SystemExit(f"找不到: {marker}")

    depth = 0
    seen = False
    for i in range(start, len(lines)):
        for ch in lines[i]:
            if ch == "{":
                depth += 1
                seen = True
            elif ch == "}":
                depth -= 1
                if seen and depth == 0:
                    return start, i
    raise SystemExit(f"括号不配平: {marker}")


def main() -> None:
    text = TARGET.read_text(encoding="utf-8")
    lines = text.splitlines(keepends=True)

    ranges: list[tuple[int, int]] = []
    for marker in TO_REMOVE:
        s, e = find_block(lines, marker)
        # 往上吞掉紧邻的 @Composable 与空行
        j = s - 1
        while j >= 0 and (lines[j].strip() == "" or lines[j].strip() == "@Composable"):
            j -= 1
        ranges.append((j + 1, e))

    ranges.sort(reverse=True)
    for s, e in ranges:
        del lines[s:e + 1]

    result = "".join(lines)

    # 补 import（新的 GradePanel 在 screens.studio 包里）
    need_import = "import com.example.mpfor200.screens.studio.GradePanel"
    if need_import not in result:
        anchor = "import com.example.mpfor200.imaging.GradeParams\n"
        if anchor not in result:
            raise SystemExit("找不到 import 锚点")
        result = result.replace(anchor, anchor + need_import + "\n", 1)

    # GradeParams 现在只在调用处出现，检查还在
    for keep in ["GradePanel(", "GradeParams()", "ColorGrader.", "HueRing(", "ComposePanel("]:
        if keep not in result:
            raise SystemExit(f"检查失败，丢了: {keep}")
    for gone in ["private fun GradePanel(", "private fun PresetChip(", "private fun ParamSlider("]:
        if gone in result:
            raise SystemExit(f"没删干净: {gone}")

    TARGET.write_text(result, encoding="utf-8")
    print(f"OK 删除 {len(ranges)} 个函数，剩余 {len(result.splitlines())} 行")


if __name__ == "__main__":
    sys.exit(main())