"""云端 AI 连通性自检（不写入任何密钥）

用途：换机器 / 换 Key / 答辩前，跑一次确认"云端那部分还是通的"。

用法（在 backend/ 目录下）：
    set DEEPSEEK_API_KEY=sk-xxxx
    set ARK_AGENT_PLAN_API_KEY=ark-xxxx
    python tools/probe_ai_keys.py
    python tools/probe_ai_keys.py --skip-image   # 不出图，只测文本与看图（省钱）

检查项：
    1. DeepSeek 文本（deepseek-flash）
    2. DeepSeek 看图 + JSON 输出（教练/评分要用）
    3. 方舟 Agent Plan 出图（doubao-seedream-5.0-pro）
    4. 白底剪影 → 透明 PNG 的 chroma key（姿势模板要用）

注意：
    · 方舟有两套 Key/端点，Agent Plan 的 Key 只能打 /api/plan/v3，打 /api/v3 会返回
      401 AuthenticationError —— 那是"套餐没这项权益"，不是 Key 写错了。
    · DeepSeek 默认会先生成思维链，实时场景必须显式关掉（reasoning_effort=none），
      否则 max_tokens 会被推理吃光，正文为空、finish_reason=length。
"""
from __future__ import annotations

import argparse
import base64
import io
import json
import os
import sys
import time
import urllib.error
import urllib.request

DS_URL = "https://api.deepseek.com/chat/completions"
ARK_PLAN_URL = "https://ark.cn-beijing.volces.com/api/plan/v3/images/generations"
DS_MODEL = "deepseek-flash"
ARK_MODEL = "doubao-seedream-5.0-pro"


def post(url: str, key: str, payload: dict, timeout: int = 240):
    body = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=body,
        headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"},
        method="POST",
    )
    started = time.time()
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8", "replace"), time.time() - started
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read().decode("utf-8", "replace"), time.time() - started
    except Exception as exc:  # noqa: BLE001
        return -1, repr(exc), time.time() - started


def tiny_jpeg_b64() -> str:
    """造一张 320×240 的小图：上天下地 + 一个暖色主体，够模型看出"风景照"。"""
    try:
        from PIL import Image, ImageDraw
    except ImportError:
        return ""
    img = Image.new("RGB", (320, 240), (128, 168, 208))
    draw = ImageDraw.Draw(img)
    draw.rectangle([0, 150, 320, 240], fill=(74, 96, 62))
    draw.ellipse([60, 120, 120, 165], fill=(205, 128, 64))
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=84)
    return base64.b64encode(buf.getvalue()).decode()


def check_text(key: str) -> bool:
    print("[1] DeepSeek 文本")
    code, text, cost = post(DS_URL, key, {
        "model": DS_MODEL,
        "messages": [{"role": "user", "content": "只回复两个字：可用"}],
        "max_tokens": 8,
        "reasoning_effort": "none",
        "stream": False,
    })
    print(f"    HTTP {code}  {cost:.2f}s")
    if code != 200:
        print("   ", text[:200])
        return False
    data = json.loads(text)
    print("    回复:", (data["choices"][0]["message"].get("content") or "").strip())
    return True


def check_vision(key: str) -> bool:
    print("[2] DeepSeek 看图 + JSON")
    b64 = tiny_jpeg_b64()
    if not b64:
        print("    跳过：没装 Pillow，无法造图")
        return False
    prompt = (
        "你是摄影指导。看这张照片给出构图评分与建议，只输出 JSON："
        '{"score":0-100,"tips":["..."],"style":"..."}'
    )
    code, text, cost = post(DS_URL, key, {
        "model": DS_MODEL,
        "messages": [{"role": "user", "content": [
            {"type": "text", "text": prompt},
            {"type": "image_url", "image_url": {"url": "data:image/jpeg;base64," + b64}},
        ]}],
        "max_tokens": 400,
        "response_format": {"type": "json_object"},
        "reasoning_effort": "none",
        "stream": False,
    })
    print(f"    HTTP {code}  {cost:.2f}s")
    if code != 200:
        print("   ", text[:200])
        return False
    data = json.loads(text)
    choice = data["choices"][0]
    content = (choice["message"].get("content") or "").strip()
    print("    finish:", choice.get("finish_reason"), "| usage:", data.get("usage"))
    try:
        obj = json.loads(content)
        print(f"    JSON 正常：score={obj.get('score')} tips={len(obj.get('tips') or [])} 条")
        return True
    except Exception as exc:  # noqa: BLE001
        print("    JSON 解析失败:", exc, "| 原文:", content[:160])
        return False


def check_image(key: str, save_to: str | None) -> bool:
    print("[3] 方舟 Agent Plan 出图")
    code, text, cost = post(ARK_PLAN_URL, key, {
        "model": ARK_MODEL,
        "prompt": "纯黑剪影，女性站立，右臂上举，左手叉腰，纯白背景，无文字，全身，正面平视，极简",
        "size": "1024x1024",
        "response_format": "url",
        "watermark": False,
    })
    print(f"    HTTP {code}  {cost:.2f}s（生成一张通常 15–40s）")
    if code != 200:
        print("   ", text[:260])
        return False
    data = json.loads(text)
    url = data["data"][0]["url"]
    print("    URL:", url[:96])
    print("    usage:", data.get("usage"))
    if save_to:
        raw = urllib.request.urlopen(url, timeout=120).read()
        with open(save_to, "wb") as fh:
            fh.write(raw)
        print(f"    已保存 {save_to}（{len(raw) / 1024:.0f} KB）")
    return True


def check_chroma(path: str) -> bool:
    print("[4] 白底剪影 → 透明 PNG")
    try:
        import numpy as np
        from PIL import Image
    except ImportError:
        print("    跳过：需要 Pillow + numpy")
        return False
    if not os.path.exists(path):
        print("    跳过：没有上一步的图片")
        return False
    src = Image.open(path).convert("RGB")
    arr = np.asarray(src).astype(np.float32)
    luma = 0.299 * arr[:, :, 0] + 0.587 * arr[:, :, 1] + 0.114 * arr[:, :, 2]
    alpha = (np.clip((255.0 - luma) / 255.0, 0, 1) ** 0.75 * 255).astype(np.uint8)
    rgba = np.dstack([
        np.full_like(alpha, 255), np.full_like(alpha, 255),
        np.full_like(alpha, 255), alpha,
    ])
    root, _ = os.path.splitext(path)
    out = root + "-alpha.png"
    Image.fromarray(rgba, "RGBA").save(out)
    print(f"    已生成 {out}，不透明像素占比 {(alpha > 32).mean():.1%}")
    return True


def main() -> int:
    # Windows 控制台默认 GBK，直接 print 特殊字符会 UnicodeEncodeError
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    except Exception:  # noqa: BLE001
        pass

    parser = argparse.ArgumentParser()
    parser.add_argument("--skip-image", action="store_true", help="跳过出图检查（省钱）")
    parser.add_argument("--out", default="", help="出图保存路径")
    args = parser.parse_args()

    ds_key = os.getenv("DEEPSEEK_API_KEY", "").strip()
    ark_key = os.getenv("ARK_AGENT_PLAN_API_KEY", "").strip()
    if not ds_key and not ark_key:
        print("请先设置 DEEPSEEK_API_KEY / ARK_AGENT_PLAN_API_KEY 环境变量")
        return 2

    results = {}
    if ds_key:
        results["文本"] = check_text(ds_key)
        results["看图"] = check_vision(ds_key)
    else:
        print("（未提供 DEEPSEEK_API_KEY，跳过 1、2）")

    if ark_key and not args.skip_image:
        ok = check_image(ark_key, args.out or None)
        results["出图"] = ok
        if ok and args.out:
            results["透明化"] = check_chroma(args.out)
    elif not ark_key:
        print("（未提供 ARK_AGENT_PLAN_API_KEY，跳过 3、4）")

    print("\n汇总：")
    for name, ok in results.items():
        print(f"  {name}: {'[OK] 通过' if ok else '[FAIL] 失败'}")
    return 0 if all(results.values()) else 1


if __name__ == "__main__":
    sys.exit(main())