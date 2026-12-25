"""画风护栏 —— 保证「只改内容和色调，不改画风」。

两层防线：

1. 意图层（硬拦，确定性，不依赖模型）：
   用户指令里出现"卡通 / 动漫 / 赛博朋克 / 油画 / 水彩 / 素描 / 插画化 …"这类
   要求改变渲染方式的词，直接拒绝，不调模型、不花钱。

2. 结果层（软检测，纯 Pillow 统计）：
   拿原图和输出图算边缘强度比、饱和度变化、强边缘密度变化，判断是否被"画"掉了。

阈值来自 2026-11-24 的真实照片标定（Test/scripts/test_style_drift2.py）：

    操作               edge_mean_ratio   sat_delta   dense_delta
    擦除                    1.125          -0.006       0.0088
    增加                    1.139          -0.017       0.0100
    局部换色                1.248           0.095       0.0183
    整体调色（青橙）        1.330           0.046       0.0252
    提高鲜艳度              1.345           0.063       0.0274
    ---------------- 合法上限 1.345 / 0.095 / 0.0274 ----------------
    卡通漫画                1.867          -0.041       0.0570
    水彩插画                1.840          -0.126       0.0689
    赛博朋克霓虹            1.953           0.441       0.0637

所以取 1.6 / 0.20 / 0.045 三个阈值：合法操作全部通过，三类真实漂移全部命中。

一个必要的适用条件（2026-11-24 实测补充）：
边缘比值是"输出边缘强度 / 原图边缘强度"，分母太小就没有意义。
实测原图本身的边缘强度：真实照片约 10.7、界面截图约 6.6、纯色块插画约 1.6。
所以当原图 edge_mean < 8 时（插画、截图、大面积纯色），边缘比值判据不适用，
只保留饱和度与强边缘密度两项——否则"把插画编辑得更写实"会被误判成画风漂移。

已知盲区：柔和上色的动画风（如新海诚式）统计特征与写实照片接近，靠第 1 层拦截；
实测中该风格模型本身也多半不会真的画化，属于可接受残余风险。
"""
from __future__ import annotations

import io

from PIL import Image, ImageFilter, ImageStat

# ---- 阈值（标定数据见模块 docstring）----
EDGE_RATIO_MAX = 1.6
SAT_DELTA_MAX = 0.20
DENSE_DELTA_MAX = 0.045

# 原图边缘强度低于此值时，边缘比值判据不可信（分母太小），跳过该项
MIN_REF_EDGE_FOR_RATIO = 8.0

ANALYSIS_LONG_EDGE = 768

# 要求"改画风/改画面材质"的词：命中即拒绝。只列改变渲染方式或脱离写实材质的，色调类词不在其中。
STYLE_BLOCKLIST = (
    # 画风 / 绘画媒介
    "卡通", "漫画", "动漫", "动画风", "二次元", "插画", "手绘", "绘画风",
    "油画", "国画", "水彩", "水墨", "素描", "线稿", "简笔画", "蜡笔",
    "彩铅", "粉彩", "水粉", "丙烯画", "工笔画", "版画", "木刻", "壁画风",
    "敦煌壁画", "厚涂", "板绘", "赛璐璐", "扁平化", "矢量风", "剪影画",
    "日漫", "美漫", "吉卜力", "宫崎骏", "新海诚", "皮克斯", "迪士尼",
    "像素风", "像素画", "像素化", "赛博朋克", "蒸汽朋克", "赛博", "霓虹风",
    "浮世绘", "波普", "波普艺术", "海报风", "游戏原画", "概念图", "壁纸风",
    "写意", "抽象画", "涂鸦", "超现实", "魔幻风", "奇幻插画",
    # 材质替换 / 非写实三维渲染
    "3d渲染", "3D渲染", "渲染图", "c4d", "C4D", "blender", "oc渲染", "虚幻引擎",
    "cg风", "模型感", "低多边形", "low poly", "低面数",
    "毛绒", "毛毡", "羊毛毡", "针织", "毛线风", "刺绣", "布艺风",
    "黏土", "粘土", "泥塑", "积木风", "乐高", "盲盒", "手办", "人偶化",
    "剪纸", "折纸", "纸艺", "马赛克风", "玻璃彩绘", "琉璃质感", "陶瓷质感",
    "瓷器化", "塑料感", "橡胶质感", "玻璃雕塑", "金属雕塑", "石膏像", "大理石雕",
    "木雕", "浮雕", "雕像化",
    # 常见英文风格/材质词
    "anime", "cartoon", "watercolor", "oil painting", "sketch", "cyberpunk",
    "pixel art", "3d render", "clay", "plush", "origami", "lego",
)

# 每次生成都要追加的保真约束。实测带这句时擦除/增加/换色/调色都守住了写实。
PRESERVE_SUFFIX = (
    "严格保持原始照片的真实摄影质感：保留真实光影、原有物体材质纹理、镜头景深与自然噪点，"
    "不改变画面材质与画风，不做插画化、绘画化、卡通化、雕塑化或风格化处理"
)

# 漂移后的加固重试指令
STRICT_SUFFIX = (
    "这是真实照片的写实编辑任务。必须输出与原图完全一致的真实光学摄影质感与原有材质，"
    "只改动被指定的内容或光影色调；严禁任何插画、绘画、卡通、毛绒、黏土、3D渲染或风格化处理"
)


class StyleDrift(RuntimeError):
    """输出被判定为画风漂移。"""

    def __init__(self, message: str, detail: dict | None = None) -> None:
        super().__init__(message)
        self.detail = detail or {}


def detect_style_intent(text: str) -> str | None:
    """命中返回对应词，否则 None。"""
    if not text:
        return None
    lowered = text.lower()
    for word in STYLE_BLOCKLIST:
        if word.lower() in lowered:
            return word
    return None


def _small(img: Image.Image) -> Image.Image:
    im = img.copy()
    im.thumbnail((ANALYSIS_LONG_EDGE, ANALYSIS_LONG_EDGE), Image.LANCZOS)
    return im.convert("RGB")


def _edge_state(img: Image.Image) -> tuple[float, float, int]:
    edges = img.convert("L").filter(ImageFilter.FIND_EDGES)
    hist = edges.histogram()
    npx = img.width * img.height
    mean = sum(i * c for i, c in enumerate(hist)) / npx
    dense = sum(hist[40:]) / npx
    return mean, dense, npx


def analyze(reference: bytes, output: bytes) -> dict:
    """对比原图与输出图，返回指标与是否通过。"""
    try:
        ref = _small(Image.open(io.BytesIO(reference)))
        out = _small(Image.open(io.BytesIO(output)))
    except Exception as exc:  # noqa: BLE001 —— 解析失败按不通过处理
        return {"passed": False, "reasons": [f"图像无法解析: {exc}"], "metrics": {}}

    w, h = min(ref.width, out.width), min(ref.height, out.height)
    ref, out = ref.crop((0, 0, w, h)), out.crop((0, 0, w, h))

    sat_ref = ImageStat.Stat(ref.convert("HSV")).mean[1]
    sat_out = ImageStat.Stat(out.convert("HSV")).mean[1]
    edge_ref, dense_ref, _ = _edge_state(ref)
    edge_out, dense_out, _ = _edge_state(out)

    edge_applicable = edge_ref >= MIN_REF_EDGE_FOR_RATIO
    metrics = {
        "edge_mean_ratio": round(edge_out / max(edge_ref, 1e-6), 3),
        "edge_check_applied": edge_applicable,
        "sat_delta": round((sat_out - sat_ref) / 255, 3),
        "dense_delta": round(dense_out - dense_ref, 4),
    }

    reasons: list[str] = []
    if edge_applicable and metrics["edge_mean_ratio"] > EDGE_RATIO_MAX:
        reasons.append(f"边缘强度升到原图 {metrics['edge_mean_ratio']} 倍，疑似被插画化")
    if abs(metrics["sat_delta"]) > SAT_DELTA_MAX:
        reasons.append(f"饱和度偏移 {metrics['sat_delta']}，疑似被风格化重上色")
    if metrics["dense_delta"] > DENSE_DELTA_MAX:
        reasons.append(f"强边缘密度增加 {metrics['dense_delta']}，疑似线条化")

    return {"passed": not reasons, "reasons": reasons, "metrics": metrics}