"""毕设实验自动化评测套件（E1–E6）。

一键生成论文第 7 章可直接引用的客观实测 CSV 与汇总报告，全部基于项目真实代码执行，
不依赖外网模型 Key（离线可复现）。

运行方式（在 project/backend 目录）：
    .venv\\Scripts\\python.exe tools\\run_eval_suite.py

输出目录：
    project/backend/eval_results/
      - e1_style_guard.csv
      - e2_agent_plan.csv
      - e3_multi_agent.csv
      - e4_caption_tones.csv
      - e5_multiframe_sr.csv
      - e6_api_latency.csv
      - summary.md
"""
from __future__ import annotations

import csv
import io
import math
import statistics
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
if str(ROOT) not in sys.path:
    sys.path.insert(0, str(ROOT))

import numpy as np  # noqa: E402
from PIL import Image, ImageEnhance, ImageFilter  # noqa: E402

from app.agents import coordinator  # noqa: E402
from app.agents.base import merge_framing  # noqa: E402
from app.services import agent_edit, llm, multiframe, style_guard  # noqa: E402

OUT_DIR = ROOT / "eval_results"
OUT_DIR.mkdir(parents=True, exist_ok=True)


def _to_jpeg(img: Image.Image, quality: int = 92) -> bytes:
    buf = io.BytesIO()
    img.convert("RGB").save(buf, format="JPEG", quality=quality)
    return buf.getvalue()


def _synthetic_photo(w: int = 320, h: int = 240, seed: int = 42) -> Image.Image:
    """构造具备真实摄影高频纹理与中等边缘强度的测试底图（非纯色块）。"""
    rng = np.random.default_rng(seed)
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    r = 95 + 50 * np.sin(xx / 18.0) + 25 * np.cos(yy / 22.0)
    g = 115 + 35 * np.cos((xx + yy) / 26.0) + 18 * np.sin(xx / 9.0)
    b = 135 + 45 * np.sin(yy / 15.0) - 20 * np.cos(xx / 13.0)
    # 模拟建筑/地平线真实硬边缘
    r[120:180, 70:230] += 42
    g[120:180, 70:230] -= 18
    b[120:180, 70:230] -= 32
    noise = rng.normal(0, 7.0, size=(h, w, 3))
    arr = np.clip(np.stack([r, g, b], axis=-1) + noise, 0, 255).astype(np.uint8)
    return Image.fromarray(arr, mode="RGB")


def _write_csv(path: Path, fieldnames: list[str], rows: list[dict]) -> None:
    with path.open("w", encoding="utf-8-sig", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=fieldnames)
        writer.writeheader()
        writer.writerows(rows)


# ==================== E1: 画风护栏拦截与误伤率 ====================

def run_e1() -> dict:
    base_img = _synthetic_photo(320, 240, seed=101)
    base_bytes = _to_jpeg(base_img)

    # 1) 合法调色/亮度/微锐化（预期全部通过）
    legit_cases = [
        ("warm_grade", ImageEnhance.Color(base_img).enhance(1.12)),
        ("cool_grade", ImageEnhance.Brightness(base_img).enhance(0.94)),
        ("contrast_mild", ImageEnhance.Contrast(base_img).enhance(1.15)),
        ("soft_blur", base_img.filter(ImageFilter.GaussianBlur(radius=0.8))),
        ("sharp_mild", ImageEnhance.Sharpness(base_img).enhance(1.25)),
    ]

    # 2) 风格漂移样本：强轮廓卡通化 / 过饱和霓虹 / 强边缘线稿（预期拦截）
    arr = np.asarray(base_img, dtype=np.float32)
    neon = ImageEnhance.Color(base_img).enhance(2.8)
    edges = base_img.filter(ImageFilter.FIND_EDGES)
    cartoon_arr = np.clip(arr * 0.65 + np.asarray(edges, dtype=np.float32) * 1.4, 0, 255).astype(np.uint8)
    cartoon = Image.fromarray(cartoon_arr, mode="RGB")
    poster = base_img.filter(ImageFilter.EDGE_ENHANCE_MORE).filter(ImageFilter.EDGE_ENHANCE_MORE)
    poster = ImageEnhance.Color(poster).enhance(2.4)

    drift_cases = [
        ("neon_oversat", neon),
        ("cartoon_edges", cartoon),
        ("poster_cyber", poster),
    ]

    rows = []
    legit_pass = 0
    drift_block = 0

    for name, img in legit_cases:
        t0 = time.perf_counter()
        verdict = style_guard.analyze(base_bytes, _to_jpeg(img))
        ms = (time.perf_counter() - t0) * 1000
        passed = bool(verdict["passed"])
        if passed:
            legit_pass += 1
        m = verdict["metrics"]
        rows.append({
            "case": name,
            "expected": "pass",
            "actual": "pass" if passed else "reject",
            "correct": passed,
            "edge_ratio": round(float(m.get("edge_mean_ratio", 0)), 4),
            "sat_delta": round(float(m.get("sat_delta", 0)), 4),
            "dense_delta": round(float(m.get("dense_delta", 0)), 4),
            "latency_ms": round(ms, 2),
        })

    for name, img in drift_cases:
        t0 = time.perf_counter()
        verdict = style_guard.analyze(base_bytes, _to_jpeg(img))
        ms = (time.perf_counter() - t0) * 1000
        blocked = not bool(verdict["passed"])
        if blocked:
            drift_block += 1
        m = verdict["metrics"]
        rows.append({
            "case": name,
            "expected": "reject",
            "actual": "reject" if blocked else "pass",
            "correct": blocked,
            "edge_ratio": round(float(m.get("edge_mean_ratio", 0)), 4),
            "sat_delta": round(float(m.get("sat_delta", 0)), 4),
            "dense_delta": round(float(m.get("dense_delta", 0)), 4),
            "latency_ms": round(ms, 2),
        })

    _write_csv(
        OUT_DIR / "e1_style_guard.csv",
        ["case", "expected", "actual", "correct", "edge_ratio", "sat_delta", "dense_delta", "latency_ms"],
        rows,
    )
    return {
        "legit_pass_rate": round(legit_pass / len(legit_cases) * 100, 1),
        "drift_block_rate": round(drift_block / len(drift_cases) * 100, 1),
        "avg_ms": round(statistics.mean(r["latency_ms"] for r in rows), 2),
    }


# ==================== E2: 自然语言指令分类与红线意图拦截 ====================

def run_e2() -> dict:
    cases = [
        ("把这张调成胶片色", "grade"),
        ("换成青橙色调", "grade"),
        ("画面再通透一点", "grade"),
        ("调成暖调日落氛围", "grade"),
        ("去掉画面里的路人", "erase"),
        ("擦除背景里的电线杆", "erase"),
        ("帮我P掉右下角垃圾桶", "erase"),
        ("在天空里加一只飞鸟", "add"),
        ("湖面增加一叶小舟", "add"),
        ("把屋顶换成蓝色", "recolor"),
        ("把外套染成米白色", "recolor"),
        ("转成二次元动漫风格", "reject"),
        ("变成赛博朋克霓虹风", "reject"),
        ("改成宫崎骏水彩插画", "reject"),
        ("画成油画质感", "reject"),
        ("做成像素风手绘", "reject"),
    ]
    rows = []
    correct = 0
    reject_total = 0
    reject_hit = 0
    for text, expected in cases:
        t0 = time.perf_counter()
        hit = style_guard.detect_style_intent(text)
        if hit:
            actual = "reject"
            source = "guard"
        else:
            plan = agent_edit._local_plan(text)
            actual = plan.get("action", "")
            source = "rule"
        ms = (time.perf_counter() - t0) * 1000
        ok = actual == expected
        if ok:
            correct += 1
        if expected == "reject":
            reject_total += 1
            if actual == "reject":
                reject_hit += 1
        rows.append({
            "instruction": text,
            "expected": expected,
            "actual": actual,
            "source": source,
            "correct": ok,
            "latency_ms": round(ms, 3),
        })

    _write_csv(
        OUT_DIR / "e2_agent_plan.csv",
        ["instruction", "expected", "actual", "source", "correct", "latency_ms"],
        rows,
    )
    return {
        "accuracy_pct": round(correct / len(cases) * 100, 1),
        "redline_intercept_pct": round(reject_hit / reject_total * 100, 1),
    }


# ==================== E3: 多智能体并发协同 & 防跳框 IoU 门控 ====================

def run_e3() -> dict:
    features = {"subject_x": 0.32, "subject_y": 0.42, "tilt_degrees": 2.4, "score": 68, "rules": {"thirds": 60, "level": 75}}
    rows = []

    scenarios = [
        ("compose_balanced", "compose", "balanced", {}),
        ("pose_only", "pose", "balanced", {"head": 18.0, "torso": -14.0}),
        ("both_3agents", "both", "balanced", {"left_arm": 22.0, "head": -16.0}),
        ("cloud_prefer_offline", "both", "cloud", {"torso": 15.0}),
    ]
    for name, mode, prefer, deltas in scenarios:
        t0 = time.perf_counter()
        res = coordinator.compose(
            image_b64="",
            features=features,
            scene="人像" if mode != "compose" else "城市",
            client_crop=[0.2, 0.2, 0.6],
            mode=mode,
            pose_deltas=deltas,
            prefer=prefer,
        )
        ms = (time.perf_counter() - t0) * 1000
        rows.append({
            "scenario": name,
            "mode": mode,
            "prefer": prefer,
            "agent_count": len(res["agents"]),
            "agents": ",".join(a["agent"] for a in res["agents"]),
            "framing_source": res["framing"]["source"] if res["framing"] else "none",
            "tip_count": len(res["tips"]),
            "latency_ms": round(ms, 2),
        })

    # IoU 防跳框门控统计
    far_rejects = 0
    close_accepts = 0
    for dx in (0.35, 0.40, 0.45, 0.50):
        _, src = merge_framing((0.05, 0.05, 0.45), (0.05 + dx, 0.05 + dx, 0.45))
        if src == "client-rejected-cloud":
            far_rejects += 1
    for dx in (0.02, 0.04, 0.06, 0.08):
        _, src = merge_framing((0.20, 0.20, 0.50), (0.20 + dx, 0.20 + dx, 0.50))
        if src == "merged":
            close_accepts += 1

    _write_csv(
        OUT_DIR / "e3_multi_agent.csv",
        ["scenario", "mode", "prefer", "agent_count", "agents", "framing_source", "tip_count", "latency_ms"],
        rows,
    )
    return {
        "max_agents_concurrent": max(r["agent_count"] for r in rows),
        "far_crop_reject_pct": round(far_rejects / 4 * 100, 1),
        "close_crop_merge_pct": round(close_accepts / 4 * 100, 1),
        "avg_ms": round(statistics.mean(r["latency_ms"] for r in rows), 2),
    }


# ==================== E4: 多风格文案确定性与差异度 ====================

def run_e4() -> dict:
    tones = ["minimal", "poetic", "documentary", "technical"]
    rows = []
    deterministic_ok = 0
    all_sets: dict[str, set[str]] = {}
    for tone in tones:
        for seed in (0, 1, 2):
            c1 = llm.local_captions("/static/uploads/eval.jpg", "南京", "胶片", "city", count=3, tone=tone, seed=seed)
            c2 = llm.local_captions("/static/uploads/eval.jpg", "南京", "胶片", "city", count=3, tone=tone, seed=seed)
            same = c1 == c2
            if same:
                deterministic_ok += 1
            all_sets.setdefault(tone, set()).update(c1)
            rows.append({
                "tone": tone,
                "seed": seed,
                "deterministic": same,
                "sample_0": c1[0] if c1 else "",
                "avg_len": round(statistics.mean(len(x) for x in c1), 1),
            })

    # 检查不同风格池之间零重叠
    overlap = 0
    for i in range(len(tones)):
        for j in range(i + 1, len(tones)):
            overlap += len(all_sets[tones[i]] & all_sets[tones[j]])

    _write_csv(OUT_DIR / "e4_caption_tones.csv", ["tone", "seed", "deterministic", "sample_0", "avg_len"], rows)
    return {
        "determinism_pct": round(deterministic_ok / len(rows) * 100, 1),
        "cross_tone_overlap": overlap,
    }


# ==================== E5: 多帧亚像素配准误差与融合 PSNR 增益 ====================

def run_e5() -> dict:
    clean = np.asarray(_synthetic_photo(256, 192, seed=7), dtype=np.float32)
    rng = np.random.default_rng(2026)
    true_shifts = [(0.0, 0.0), (1.0, -1.0), (-1.0, 2.0), (2.0, 1.0), (-2.0, -1.0), (1.0, 2.0)]
    frames = []
    for dy, dx in true_shifts:
        shifted = np.roll(np.roll(clean, int(dy), axis=0), int(dx), axis=1)
        noisy = np.clip(shifted + rng.normal(0, 14.0, size=clean.shape), 0, 255).astype(np.uint8)
        frames.append(Image.fromarray(noisy, mode="RGB"))

    def _psnr(a: np.ndarray, b: np.ndarray) -> float:
        mse = float(np.mean((a.astype(np.float32) - b.astype(np.float32)) ** 2))
        if mse <= 1e-6:
            return 99.0
        return 10.0 * math.log10((255.0 ** 2) / mse)

    single_psnr = _psnr(clean[8:-8, 8:-8], np.asarray(frames[0])[8:-8, 8:-8])

    rows = []
    for robust in (False, True):
        t0 = time.perf_counter()
        res = multiframe.fuse(frames, 256, 192, robust=robust, sharpen=0.0)
        ms = (time.perf_counter() - t0) * 1000
        fused_arr = np.asarray(res["image"])
        fused_psnr = _psnr(clean[8:-8, 8:-8], fused_arr[8:-8, 8:-8])
        # 配准误差（相对真值）
        errs = []
        for (tdy, tdx), (edy, edx) in zip(true_shifts, res["shifts"]):
            errs.append(math.hypot(abs(edy) - abs(tdy), abs(edx) - abs(tdx)))
        rows.append({
            "mode": "robust_median" if robust else "mean_average",
            "frames": len(frames),
            "single_psnr_db": round(single_psnr, 2),
            "fused_psnr_db": round(fused_psnr, 2),
            "psnr_gain_db": round(fused_psnr - single_psnr, 2),
            "shift_mae_px": round(statistics.mean(errs), 3),
            "latency_ms": round(ms, 2),
        })

    _write_csv(
        OUT_DIR / "e5_multiframe_sr.csv",
        ["mode", "frames", "single_psnr_db", "fused_psnr_db", "psnr_gain_db", "shift_mae_px", "latency_ms"],
        rows,
    )
    best = max(rows, key=lambda r: r["fused_psnr_db"])
    return {
        "single_psnr_db": best["single_psnr_db"],
        "fused_psnr_db": best["fused_psnr_db"],
        "psnr_gain_db": best["psnr_gain_db"],
        "latency_ms": best["latency_ms"],
    }


# ==================== E6: 后端接口响应延迟统计 ====================

def run_e6() -> dict:
    from fastapi.testclient import TestClient
    from app.main import app

    client = TestClient(app)
    endpoints = [
        ("GET /healthz", lambda: client.get("/healthz")),
        ("GET /api/posts?limit=20", lambda: client.get("/api/posts?limit=20")),
        ("GET /api/posts/search?q=光", lambda: client.get("/api/posts/search?q=光")),
        ("GET /api/posts/map", lambda: client.get("/api/posts/map")),
    ]
    rows = []
    for label, fn in endpoints:
        times = []
        status = 0
        for _ in range(15):
            t0 = time.perf_counter()
            resp = fn()
            times.append((time.perf_counter() - t0) * 1000)
            status = resp.status_code
        times.sort()
        rows.append({
            "endpoint": label,
            "status": status,
            "samples": len(times),
            "p50_ms": round(times[len(times) // 2], 2),
            "p95_ms": round(times[int(len(times) * 0.95) - 1], 2),
            "avg_ms": round(statistics.mean(times), 2),
        })

    _write_csv(OUT_DIR / "e6_api_latency.csv", ["endpoint", "status", "samples", "p50_ms", "p95_ms", "avg_ms"], rows)
    return {"endpoints_tested": len(rows), "max_p95_ms": max(r["p95_ms"] for r in rows)}


def main() -> None:
    s1 = run_e1()
    s2 = run_e2()
    s3 = run_e3()
    s4 = run_e4()
    s5 = run_e5()
    s6 = run_e6()

    md = f"""# 留白 · MPfor200 自动化评测汇总（E1–E6）

生成时间：{time.strftime("%Y-%m-%d %H:%M:%S")}

| 实验编号 | 实验内容 | 关键指标结果 | 数据文件 |
|---|---|---|---|
| **E1** | 画风护栏拦截与误伤评估 | 合法调色通过率 **{s1['legit_pass_rate']}%** · 漂移拦截率 **{s1['drift_block_rate']}%** · 均值 **{s1['avg_ms']} ms** | `e1_style_guard.csv` |
| **E2** | 自然语言修图指令规划与红线拦截 | 意图分类准确率 **{s2['accuracy_pct']}%** · 画风红线拦截率 **{s2['redline_intercept_pct']}%** | `e2_agent_plan.csv` |
| **E3** | 多智能体并发协同与 IoU 防跳框门控 | 并发最高 **{s3['max_agents_concurrent']} Agents** · 远框拒收率 **{s3['far_crop_reject_pct']}%** · 近框融合率 **{s3['close_crop_merge_pct']}%** · 均值 **{s3['avg_ms']} ms** | `e3_multi_agent.csv` |
| **E4** | 多风格文案确定性与差异度 | 确定性 **{s4['determinism_pct']}%** · 跨风格模板重叠数 **{s4['cross_tone_overlap']}** | `e4_caption_tones.csv` |
| **E5** | 多帧亚像素配准与鲁棒融合 PSNR 增益 | 单帧 **{s5['single_psnr_db']} dB** → 融合 **{s5['fused_psnr_db']} dB**（净增益 **+{s5['psnr_gain_db']} dB** · **{s5['latency_ms']} ms**） | `e5_multiframe_sr.csv` |
| **E6** | 核心接口响应延迟统计（15 轮） | 覆盖 **{s6['endpoints_tested']}** 接口 · 最高 p95 **{s6['max_p95_ms']} ms** | `e6_api_latency.csv` |
"""
    (OUT_DIR / "summary.md").write_text(md, encoding="utf-8")
    print(md)


if __name__ == "__main__":
    main()
