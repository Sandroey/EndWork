"""「留白」AI 聊天助手（参考 GPT Dot 单窗连续对话 + 自动上下文压缩）。

核心能力：
  1. 单窗口连续对话与自动上下文压缩（超过窗口阈值自动把早期对话压缩进滚动记忆摘要）；
  2. 拍摄计划、路线规划与附近社区打卡地分析（结合 GPS 坐标 / 城市 + MySQL 社区作品）；
  3. 真实天文推算：基于 NOAA 太阳位置公式计算当日日出/日落/黄金时刻/蓝调时刻/日落方位角、
     月相盈亏，以及 2025–2028 年真实月食/日食与年度大流星雨预报，并匹配附近最佳观测打卡地；
  4. 摄影器材参数、参考价格与搭配选购建议；
  5. 「留白」App 设置与功能详细教程 + 端内页面直达跳转动作；
  6. 领域边界守护：非摄影 / 非「留白」软件相关问题委婉拒绝，不越界回答。
"""
from __future__ import annotations

import datetime as dt
import json
import logging
import math
import re
from collections import Counter, defaultdict
from typing import Callable

from sqlalchemy.orm import Session

from app.models import Post
from app.services import llm, places

logger = logging.getLogger(__name__)

# 自动上下文压缩阈值：超过 8 条消息（4 轮）或总字数超过 1800 字即自动压缩早期对话
COMPRESS_TRIGGER_MESSAGES = 8
COMPRESS_TRIGGER_CHARS = 1800
KEEP_RECENT_MESSAGES = 4

# ── 2025–2028 真实日月食年历（含中国可见性说明）──
_ECLIPSES: tuple[dict, ...] = (
    {
        "date": "2025-03-14",
        "kind": "月全食",
        "name": "月全食（血月）",
        "china_vis": "美洲为主，中国东北极少数地区仅见微弱半影",
        "tip": "国内观赏条件较弱，建议关注当年 9 月全境可见的月全食。",
    },
    {
        "date": "2025-09-07",
        "kind": "月全食",
        "name": "月全食（血月）",
        "china_vis": "中国全境可见完整红月亮过程（9月7日晚至8日凌晨）",
        "tip": "用 200mm 以上长焦 + 三脚架，选西南方向无遮挡高地或湖畔，可拍地景叠月。",
    },
    {
        "date": "2026-03-03",
        "kind": "月全食",
        "name": "元宵夜月全食（带食月出）",
        "china_vis": "中国大部可见，东部沿海可见精彩带食月出与红月亮",
        "tip": "傍晚面向东偏北低空，找地标建筑或海岸线配合 200-400mm 长焦拍摄。",
    },
    {
        "date": "2026-08-12",
        "kind": "日全食",
        "name": "日全食",
        "china_vis": "格陵兰、冰岛、西班牙可见全食，中国境内不可见",
        "tip": "国内无法直拍；如计划出境追食需提前准备巴德膜滤镜与赤道仪。",
    },
    {
        "date": "2026-08-28",
        "kind": "月偏食",
        "name": "高食分月偏食",
        "china_vis": "美洲、欧洲与非洲可见，中国境内不可见",
        "tip": "国内不可见，可转为拍摄前后几日的满月升起城市地景。",
    },
    {
        "date": "2027-02-06",
        "kind": "日环食",
        "name": "日环食",
        "china_vis": "南美洲、大西洋与西非可见，中国境内不可见",
        "tip": "国内不可见，拍摄太阳常规题材务必使用 ND100000 或巴德膜护眼与护传感器。",
    },
    {
        "date": "2027-02-20",
        "kind": "月食",
        "name": "半影月食",
        "china_vis": "中国大部凌晨可见（月面边缘略微变暗）",
        "tip": "半影月食亮度变化温和，用 300mm+ 长焦固定曝光对比拍摄最易看出层次。",
    },
    {
        "date": "2027-08-02",
        "kind": "日全食",
        "name": "超级日全食（全食超 6 分钟）",
        "china_vis": "北非、埃及、西班牙南部可见极长日全食；中国西部傍晚仅极微弱偏食",
        "tip": "本世纪最长日全食之一；拍摄偏食或日食必须全程加装巴德膜太阳滤镜。",
    },
    {
        "date": "2027-08-17",
        "kind": "月食",
        "name": "半影月食",
        "china_vis": "美洲与太平洋为主，中国不可见",
        "tip": "8 月中旬更推荐拍摄英仙座流星雨。",
    },
    {
        "date": "2028-01-12",
        "kind": "月偏食",
        "name": "月偏食",
        "china_vis": "美洲、欧洲与非洲可见，中国不可见",
        "tip": "冬季可重点拍象限仪座流星雨与雪景冷暖对比。",
    },
    {
        "date": "2028-07-06",
        "kind": "月偏食",
        "name": "月偏食",
        "china_vis": "中国西部及大部凌晨可见偏食阶段",
        "tip": "提前用星图确认西南低空方位，找视野开阔的湖边或山顶机位。",
    },
    {
        "date": "2028-07-22",
        "kind": "日全食",
        "name": "日全食",
        "china_vis": "澳大利亚与新西兰可见全食，中国不可见",
        "tip": "南半球经典日全食，国内夏季推荐追英仙座流星雨与银河。",
    },
    {
        "date": "2028-12-31",
        "kind": "月全食",
        "name": "跨年血月 · 月全食",
        "china_vis": "中国全境可见完整月全食（跨年夜重磅天象）",
        "tip": "跨年夜高光机位，适合搭配城市灯光地标或开阔江畔长焦创作。",
    },
)

# ── 年度固定大型流星雨（跨年份动态生成）──
_ANNUAL_METEORS: tuple[tuple[int, int, str, str, str], ...] = (
    (1, 4, "象限仪座流星雨", "ZHR 约 80~120，北半球冬季三大流星雨之一，极大窗口短、后半夜最佳", "远离市区光污染，朝东北偏北开阔夜空广角连拍（14-24mm, f/1.8-2.8, ISO 1600-3200, 15s）"),
    (4, 22, "天琴座流星雨", "ZHR 约 18，春季经典中小型流星雨，常有亮火流星", "午夜后朝东偏北视野开阔处拍摄，留意避开城市灯光穹顶"),
    (5, 6, "宝瓶座 η 流星雨", "ZHR 约 40~50，哈雷彗星母体，黎明前 2 小时最佳", "南方低纬度效果更好，找东南方向无遮挡的海岸、山顶或水库堤坝"),
    (8, 13, "英仙座流星雨", "ZHR 约 100，夏季流量稳定且气候舒适，最适合露营拍摄", "选 30km 外暗夜郊区或山顶，朝东北方向广角间隔连拍，同时可带夏季银河"),
    (10, 21, "猎户座流星雨", "ZHR 约 20，速度快、常留余迹", "后半夜朝东南至正南开阔夜空，适合搭配秋夜山林前景"),
    (11, 18, "狮子座流星雨", "ZHR 约 15，流星速度快、色彩偏蓝绿", "后半夜朝东方高空，注意防寒与镜头除雾带"),
    (12, 14, "双子座流星雨", "ZHR 约 120~150，全年流量最稳且多亮流星", "入夜后即可开拍，选光污染低的郊野公园、水库或高地，20mm 以内大光圈连拍"),
    (12, 22, "小熊座流星雨", "ZHR 约 10，冬至前后活跃，辐射点靠近北极星整夜可见", "适合与北极星轨同框，找北向无遮挡暗夜机位做 1~2 小时堆栈"),
)

# ── 摄影器材参考库（离线兜底 + 价格参数校准）──
_GEAR_KB: tuple[dict, ...] = (
    {
        "keys": ("a7m4", "a7iv", "alpha 7 iv", "索尼a7m4", "索尼 a7m4", "索尼微单"),
        "name": "Sony A7M4 (Alpha 7 IV)",
        "specs": "3300万全画幅背照式 CMOS · 5轴5.5级防抖 · 4K60p 10-bit 4:2:2 · 10fps · 约 658g · E 卡口",
        "price": "单机身参考价 ¥13,500–¥14,800（国行/活动价浮动）",
        "fit": "全能均衡水桶机，拍照视频双修、人像风光扫街通吃。",
    },
    {
        "keys": ("a7c2", "a7cii", "a7c ii", "索尼a7c2"),
        "name": "Sony A7C II",
        "specs": "3300万全画幅 · AI 芯片实时识别对焦 · 5轴7级防抖 · 4K60p · 约 514g · E 卡口",
        "price": "单机身参考价 ¥12,800–¥14,000",
        "fit": "轻量化全画幅旅行/街拍首选，对焦与防抖比 A7M4 更进一步，但为单卡槽。",
    },
    {
        "keys": ("zv-e10", "zve10", "入门微单", "6000", "5000", "预算5000", "预算6000"),
        "name": "Sony ZV-E10 II / Canon R50 / Nikon Z30（入门高性价比档）",
        "specs": "APS-C 2400-2600万像素 · 轻便约 350-400g · 眼部追焦 · 4K 视频",
        "price": "套机参考价 ¥4,500–¥6,800",
        "fit": "新手第一台微单性价比极高；纯拍照偏重推荐 Canon R50 / 富士 X-M5，拍 Vlog 推荐 ZV-E10 II。",
    },
    {
        "keys": ("r6", "r62", "r6ii", "r6 mark ii", "佳能r6"),
        "name": "Canon EOS R6 Mark II",
        "specs": "2420万全画幅 · 最高8级协同防抖 · 电子40fps连拍 · 4K60p无裁切 · 约 670g · RF 卡口",
        "price": "单机身参考价 ¥13,800–¥15,200",
        "fit": "人像肤色讨喜、追焦迅猛、连拍极强，缺点是 RF 原厂红圈镜头偏贵。",
    },
    {
        "keys": ("r8", "佳能r8"),
        "name": "Canon EOS R8",
        "specs": "2420万全画幅（同 R6 II 传感器）· 4K60p无裁切 · 约 461g（超轻）· 无机身防抖",
        "price": "单机身参考价 ¥8,500–¥9,800",
        "fit": "万元内最轻全画幅之一，适合旅行人像，搭配带 IS 防抖的镜头更稳。",
    },
    {
        "keys": ("z6", "z63", "z6iii", "z6 iii", "尼康z6"),
        "name": "Nikon Z6 III",
        "specs": "2450万部分堆栈全画幅 · 8级防抖 · 6K60p N-RAW · 576万点高刷取景器 · 约 760g · Z 卡口",
        "price": "单机身参考价 ¥15,500–¥17,200",
        "fit": "高速抓拍与视频规格拉满，风光高动态范围与手感都很出色。",
    },
    {
        "keys": ("zf", "尼康zf", "复古"),
        "name": "Nikon Zf",
        "specs": "2450万全画幅 · 复古机械拨盘 · 8级防抖 · 像素位移高分辨率 · 约 710g",
        "price": "单机身参考价 ¥12,500–¥13,800",
        "fit": "颜值与全画幅实力兼得，扫街氛围感极强。",
    },
    {
        "keys": ("xt5", "x-t5", "富士xt5", "富士"),
        "name": "Fujifilm X-T5 / X-S20",
        "specs": "X-T5：4020万 APS-C · 7级防抖 · 胶片模拟直出 · 约 557g；X-S20：2610万 · 约 491g",
        "price": "X-T5 单机参考价 ¥11,500–¥12,800；X-S20 套机参考价 ¥8,800–¥10,200",
        "fit": "直出色彩（NC / CC / Reala Ace）省去大量后期，旅行人文极受欢迎。",
    },
    {
        "keys": ("x100", "x100vi", "gr3", "gr iii", "griiix", "理光", "口袋机", "扫街"),
        "name": "Ricoh GR III / GR IIIx & Fujifilm X100VI",
        "specs": "GR III(x)：2424万 APS-C · 28mm/40mm定焦 · 仅 257g 可揣兜；X100VI：4020万 · 35mm f/2 · 防抖",
        "price": "GR III(x) 参考价 ¥6,800–¥7,900；X100VI 官方指导价 ¥11,390（市价常有溢价）",
        "fit": "极致便携扫街神器，开机即拍、负片/正片直出质感极佳。",
    },
    {
        "keys": ("镜头", "35mm", "50mm", "85mm", "24-70", "70-200", "广角", "长焦", "人像镜头"),
        "name": "常用镜头焦段与参考价区间",
        "specs": "35mm f/1.8(人文环境人像) · 50mm f/1.8(标准万金油) · 85mm f/1.8(半身特写虚化) · 24-70mm f/2.8(挂机变焦) · 70-200mm f/2.8(远景压缩/拍月)",
        "price": "副厂定焦 ¥1,200–¥3,500；原厂标准变焦 ¥5,500–¥14,000；70-200mm ¥7,000–¥17,000",
        "fit": "新手建议先配 35mm 或 50mm f/1.8 练构图，旅行一镜走天涯优先 24-70mm / 28-200mm。",
    },
    {
        "keys": ("三脚架", "滤镜", "nd", "cpl", "偏振镜", "配件"),
        "name": "风光/夜景核心配件建议",
        "specs": "碳纤维三脚架（自重 ≤1.3kg、承重 ≥8kg）、CPL 偏振镜（消水面/玻璃反光）、ND1000（白天慢门拉丝）",
        "price": "碳纤维脚架 ¥500–¥1,800；CPL/ND 滤镜单片 ¥180–¥600",
        "fit": "拍日落、蓝调、流星雨与长曝光夜景必备三脚架与遥控/定时快门。",
    },
)

# ── 「留白」App 设置与页面导航知识（严格对应真实页面与设置项）──
_APP_FEATURES_GUIDE = """「留白（NEGATIVE SPACE）」App 真实页面与设置路径（回答软件设置问题时严格按此给出步骤，不要编造不存在的菜单）：
1. 【设置页（target="settings"）】路径：底部导航「我的」→ 点击「设置」
   - 主题切换（外观 → 主题）：可切换「浅色 / 深色 / 跟随系统」；
   - 拍摄滤镜 · 本地/云端处理（拍摄与出片 → 拍摄滤镜开关）：关闭时在手机本地实时套用滤镜，开启后上传至即梦云端精修并替换原片；
   - 署名水印（拍摄与出片 → 署名水印开关）：出片时右下角自动压印「留白」与账号名；
   - 自动记录拍摄地点（拍摄与出片 → 自动记录拍摄地点开关）：拍照时自动写入 GPS，用于地图标记与打卡地沉淀；
   - 自动发布作品（拍摄与出片 → 自动发布作品开关）：AI 拍摄处理完成后自动发布到社区；
   - 清除图片缓存（通用 → 清除图片缓存）：滑动确认清理本地缓存；
   - 关于与离线诊断面板（通用 → 关于 → 连续点击“留白 NEGATIVE SPACE”标题 5 次）：可开启离线降级模拟、查看编辑器帧耗时与 Agent 流水线轨迹。
2. 【相机拍摄页（target="camera"）】路径：底部导航中间「相机」图标
   - 底部滑动模式条支持：普通、夜景（支持 3s/10s 端云 RAW 夜景）、实况（1080P Live）、人像（模拟光圈景深与焦段）、AI（沉浸式 AI 构图与即梦闭环）、50MP / 200MP 多帧超分；
   - 点击滤镜图标可打开 2D 调色盘（支持「极轻 / 标准 / 明显」强度与左右滑动同步预览）；
   - 支持主摄 / 超广角切换、实时构图教练提示与水平仪。
3. 【AI 修图 · 工作模式（target="ai_task"）】路径：本页底部开关切到「工作」
   - 「聊天」和「工作」都可以点输入框右侧麦克风，授权后用普通话口述。手机离线识别，文字可编辑，确认后手动发送。
   - 点击输入框左侧「+」添加照片，输入修改需求，自动生成优化提示词交由即梦处理并返回对比图（严格守写实红线，改变画面材质或画风将拒绝）。
4. 【专业精修编辑器（target="photo_editor"）】路径：选图后进入专业精修，支持曝光/对比/高光/阴影/HSL/曲线/锐化/颗粒等实时滑杆调节。
5. 【探索与地点搜索（target="search"）】路径：首页顶部搜索栏，可按城市、打卡地或风格检索社区作品。
6. 【发布作品（target="create_post"）】路径：底部导航右侧「+」按钮，支持 1~9 张图发布、自动读取 EXIF 参数与 AI 生成文案。
7. 【相册 / 我的作品 / 我的收藏 / 个人资料】分别对应 target="gallery"、"my_photos"、"my_favorites"、"user_info"。
8. 【本地地图（target="map"）】首页顶部地图图标可进入本地地图，查看作品点位。
仅推荐跳转入口。主题、水印和地图的自动操作由客户端倒计时执行，不要在回复里声称操作已完成。"""

# ── 意图识别词表 ──
_PHOTO_DOMAIN_KEYWORDS = (
    "本地地图", "作品地图", "语音输入", "工作模式",
    "拍", "摄影", "相机", "镜头", "单反", "微单", "卡片机", "手机摄影", "焦段", "光圈", "快门", "iso", "曝光",
    "构图", "白平衡", "测光", "景深", "虚化", "对焦", "防抖", "raw", "hdr", "慢门", "长曝光", "延时", "人像",
    "风光", "街拍", "扫街", "纪实", "夜景", "星空", "银河", "星轨", "日出", "日落", "落日", "夕阳", "黄昏", "晚霞", "朝霞", "蓝调",
    "黄金时刻", "月食", "月全食", "月偏食", "红月亮", "血月", "日食", "日全食", "日环食", "流星", "流星雨",
    "超级月亮", "满月", "月相", "天象", "观星", "打卡", "机位", "取景", "路线", "踩点", "外拍", "旅拍", "采风",
    "附近", "去哪拍", "哪里拍", "计划", "行程", "修图", "后期", "调色", "滤镜", "胶片", "调色盘", "水印",
    "留白", "设置", "开启", "打开", "怎么开", "怎么关", "缓存", "主题", "深色", "浅色", "定位", "gps", "发布",
    "相册", "收藏", "个人资料", "超广角", "200mp", "50mp", "即梦", "三脚架", "偏振镜", "nd", "闪光灯",
    "索尼", "佳能", "尼康", "富士", "理光", "徕卡", "莱卡", "哈苏", "大疆", "腾龙", "适马", "唯卓仕",
    "a7", "r6", "r8", "r50", "z6", "z8", "zf", "z30", "xt5", "x-t5", "x100", "gr3", "zv-e10", "pocket",
    "器材", "设备", "预算", "价格", "参数", "买什么相机", "买什么镜头", "推荐一台", "镜头推荐", "配什么镜头", "文案", "画质", "噪点",
)

_OFF_TOPIC_KEYWORDS = (
    "写代码", "python", "java", "c++", "leetcode", "算法题", "报错", "sql语句", "前端开发", "写个程序",
    "解方程", "微积分", "线性代数", "高数", "物理题", "化学方程式", "英语翻译", "翻译成英文", "写作文", "写论文",
    "股票", "基金", "炒股", "理财", "比特币", "加密货币", "买房", "房价", "彩票", "双色球",
    "发烧", "感冒", "吃什么药", "头疼", "肚子疼", "看病", "挂号", "医疗", "诊断", "处方",
    "菜谱", "红烧肉怎么做", "怎么炒菜", "外卖", "减肥食谱", "星座运势", "算命", "塔罗", "周公解梦",
    "情书", "表白文案", "吵架", "八卦", "政治", "选举", "法律咨询", "打官司", "离婚协议",
    "笑话", "讲个故事", "脑筋急转弯", "猜谜语", "王者荣耀", "原神", "lol", "英雄联盟", "steam游戏",
)

_ASTRONOMY_KEYWORDS = (
    "日落", "落日", "夕阳", "黄昏", "日暮", "太阳下山", "太阳落山", "日出", "太阳升起", "晚霞", "朝霞",
    "蓝调", "黄金时刻", "月食", "月全食", "月偏食", "红月亮", "血月",
    "日食", "日全食", "日环食", "流星", "流星雨", "银河", "星空", "星轨", "天象", "满月", "月相", "月亮", "观星",
)

_SPOT_KEYWORDS = (
    "附近", "打卡", "机位", "去哪拍", "哪里拍", "路线", "规划", "行程", "踩点", "推荐几个地方", "周边", "景点",
    "最佳机位", "最佳打卡", "最佳观测", "拍摄计划", "外拍", "逛拍",
)

# 礼貌回应 / 确认 / 感谢 / 寒暄（绝对不触发“不回答无关问题”，也不触发定位与天象）
_GREETING_TOKENS = frozenset({
    "你好", "您好", "哈喽", "嗨", "hi", "hello", "hey", "在吗", "在不在",
    "早", "早安", "早上好", "上午好", "中午好", "下午好", "晚上好", "晚安",
})

_THANKS_TOKENS = frozenset({
    "谢谢", "谢谢你", "谢谢啦", "谢谢呀", "非常感谢", "感谢", "多谢", "辛苦了",
    "太感谢了", "帮大忙了", "thx", "thanks", "thankyou", "thank you", "tks",
})

_ACK_TOKENS = frozenset({
    "好", "好的", "好呀", "好哒", "好滴", "好嘞", "好吧", "行", "行吧", "行呀",
    "可以", "可以的", "可以呀", "没问题", "收到", "了解", "了解了", "明白", "明白了",
    "懂了", "知道了", "嗯", "嗯嗯", "哦", "哦哦", "ok", "okay", "kk", "k", "yes",
    "yeah", "yep", "gotit", "got it", "nice", "cool", "good", "great", "赞", "太棒了",
    "不错", "很有用", "有用", "厉害", "棒", "哈哈", "哈哈哈", "嘿嘿", "👌", "👍", "🙏",
})

_PUNCT_STRIP_RE = re.compile(r"[\s,，.。!！?？~～…、;；:：'\"“”‘’()（）\-]+")

_GEAR_KEYWORDS = (
    "器材", "设备", "相机", "微单", "单反", "镜头", "参数", "价格", "多少钱", "预算", "买什么", "推荐一台",
    "三脚架", "滤镜", "nd", "cpl", "索尼", "佳能", "尼康", "富士", "理光", "徕卡", "哈苏", "适马", "腾龙",
    "a7", "r6", "r8", "r50", "z6", "zf", "xt5", "x-t5", "x100", "gr3", "zv-e10",
)

_SETTING_ACTIONS: tuple[tuple[tuple[str, ...], dict], ...] = (
    (
        ("打开地图", "地图入口", "地图在哪", "本地地图", "作品地图", "进入地图"),
        {"type": "navigate", "target": "map", "label": "打开本地地图", "subtitle": "查看社区作品点位"},
    ),
    (
        ("水印", "署名", "主题", "深色", "浅色", "夜间模式", "暗黑模式", "云端滤镜", "本地滤镜",
         "云端处理", "本地处理", "记录地点", "拍摄地点", "gps", "自动发布", "清理缓存", "清除缓存",
         "缓存", "离线模拟", "诊断面板", "软件设置", "怎么设置", "设置在哪", "设置里"),
        {"type": "navigate", "target": "settings", "label": "前往设置页", "subtitle": "主题 · 滤镜处理 · 水印 · GPS · 缓存"},
    ),
    (
        ("打开相机", "去拍照", "怎么拍夜景", "开启夜景", "200mp", "50mp", "超分", "调色盘",
         "滤镜盘", "实况", "人像模式", "超广角", "构图教练", "水平仪", "ai拍照", "ai拍摄"),
        {"type": "navigate", "target": "camera", "label": "打开相机拍摄", "subtitle": "夜景 · 调色盘 · 人像 · 200MP"},
    ),
    (
        ("修图", "改图", "p图", "去路人", "擦除", "换背景", "即梦修图", "任务模式", "工作模式", "添加图片"),
        {"type": "switch_mode", "target": "ai_task", "label": "切换到「工作」修图", "subtitle": "添加图片并输入或口述需求"},
    ),
    (
        ("专业精修", "调参数", "曲线", "hsl", "手动修图", "编辑器"),
        {"type": "navigate", "target": "photo_editor", "label": "打开专业精修", "subtitle": "曝光 · HSL · 曲线精细调整"},
    ),
    (
        ("发布作品", "怎么发帖", "怎么发布", "发动态", "发作品"),
        {"type": "navigate", "target": "create_post", "label": "去发布作品", "subtitle": "支持多图与 AI 文案"},
    ),
    (
        ("搜索打卡", "找打卡地", "探索城市", "查打卡地", "搜索地点"),
        {"type": "navigate", "target": "search", "label": "去探索打卡地", "subtitle": "按城市或地名查看实拍机位"},
    ),
    (
        ("本地相册", "打开相册", "看相册"),
        {"type": "navigate", "target": "gallery", "label": "打开相册", "subtitle": "浏览与管理本机照片"},
    ),
    (
        ("我的作品", "看我发的"),
        {"type": "navigate", "target": "my_photos", "label": "查看我的作品", "subtitle": "管理已发布摄影作品"},
    ),
    (
        ("我的收藏", "收藏在哪"),
        {"type": "navigate", "target": "my_favorites", "label": "查看我的收藏", "subtitle": "回顾收藏的灵感作品"},
    ),
    (
        ("个人资料", "改昵称", "改头像", "改简介", "改地区"),
        {"type": "navigate", "target": "user_info", "label": "编辑个人资料", "subtitle": "头像 · 昵称 · 常驻城市"},
    ),
)

_ACTION_CATALOG: dict[str, dict] = {
    "settings": {"type": "navigate", "target": "settings", "label": "前往设置页", "subtitle": "主题 · 水印 · 云端滤镜 · GPS · 缓存"},
    "camera": {"type": "navigate", "target": "camera", "label": "打开相机拍摄", "subtitle": "夜景 · 调色盘 · 人像 · 200MP"},
    "ai_task": {"type": "switch_mode", "target": "ai_task", "label": "切换到「工作」修图", "subtitle": "添加图片并输入或口述需求"},
    "map": {"type": "navigate", "target": "map", "label": "打开本地地图", "subtitle": "查看社区作品点位"},
    "photo_editor": {"type": "navigate", "target": "photo_editor", "label": "打开专业精修", "subtitle": "曝光 · 曲线 · HSL 精细调色"},
    "create_post": {"type": "navigate", "target": "create_post", "label": "去发布作品", "subtitle": "上传多图与自动 EXIF 记录"},
    "search": {"type": "navigate", "target": "search", "label": "去探索更多打卡地", "subtitle": "查看同城实拍与机位参考"},
    "gallery": {"type": "navigate", "target": "gallery", "label": "打开相册", "subtitle": "浏览本机照片"},
    "my_photos": {"type": "navigate", "target": "my_photos", "label": "查看我的作品", "subtitle": "管理已发布作品"},
    "my_favorites": {"type": "navigate", "target": "my_favorites", "label": "查看我的收藏", "subtitle": "查看收藏的机位与作品"},
    "user_info": {"type": "navigate", "target": "user_info", "label": "编辑个人资料", "subtitle": "修改头像、昵称与常驻地"},
}

OFF_TOPIC_REPLY = (
    "不好意思呀，我是「留白」专属的摄影小助手，只专注摄影相关的话题，这个问题我就不越界回答啦～\n"
    "如果你想规划拍摄路线、查今天日落或近期月食/流星雨、找附近最佳打卡地、对比相机镜头参数价格，"
    "或者想了解软件里的设置怎么开启，随时告诉我！"
)


# ==================== 日期与天文计算（纯 Python / NOAA 公式）====================

def _parse_local_date(local_date: str) -> dt.date:
    raw = (local_date or "").strip()
    if raw:
        try:
            return dt.date.fromisoformat(raw[:10])
        except ValueError:
            pass
    # 默认东八区北京时间
    return (dt.datetime.now(dt.timezone.utc) + dt.timedelta(hours=8)).date()


def _format_hm(minutes_from_midnight: float) -> str:
    total = int(round(minutes_from_midnight)) % (24 * 60)
    return f"{total // 60:02d}:{total % 60:02d}"


def _solar_times_and_azimuth(date: dt.date, lat: float, lng: float, tz_hours: float = 8.0) -> dict:
    """使用 NOAA 太阳位置近似方程计算日出、日落、黄金时刻、蓝调时刻与日落方位角。"""
    day_of_year = date.timetuple().tm_yday
    gamma = 2.0 * math.pi / 365.0 * (day_of_year - 1)

    eqtime = 229.18 * (
        0.000075
        + 0.001868 * math.cos(gamma)
        - 0.032077 * math.sin(gamma)
        - 0.014615 * math.cos(2 * gamma)
        - 0.040849 * math.sin(2 * gamma)
    )
    decl = (
        0.006918
        - 0.399912 * math.cos(gamma)
        + 0.070257 * math.sin(gamma)
        - 0.006758 * math.cos(2 * gamma)
        + 0.000907 * math.sin(2 * gamma)
        - 0.002697 * math.cos(3 * gamma)
        + 0.00148 * math.sin(3 * gamma)
    )

    lat_rad = math.radians(max(-65.0, min(65.0, lat)))
    zenith_rad = math.radians(90.833)
    cos_ha = (math.cos(zenith_rad) / (math.cos(lat_rad) * math.cos(decl))) - math.tan(lat_rad) * math.tan(decl)
    cos_ha = max(-0.999, min(0.999, cos_ha))
    ha_deg = math.degrees(math.acos(cos_ha))

    solar_noon_min = 720.0 - 4.0 * lng - eqtime + tz_hours * 60.0
    sunrise_min = solar_noon_min - 4.0 * ha_deg
    sunset_min = solar_noon_min + 4.0 * ha_deg

    # 日落方位角（正北为 0°，正东 90°，正南 180°，正西 270°）
    cos_az = max(-1.0, min(1.0, math.sin(decl) / max(math.cos(lat_rad), 1e-6)))
    az_from_north = math.degrees(math.acos(cos_az))
    sunset_az = 360.0 - az_from_north  # 日落在西半球（180°~360°）
    delta_west = sunset_az - 270.0
    if abs(delta_west) < 3.0:
        az_desc = f"正西（约 {sunset_az:.0f}°）"
    elif delta_west < 0:
        az_desc = f"西偏南 {abs(delta_west):.0f}°（方位角 {sunset_az:.0f}°）"
    else:
        az_desc = f"西偏北 {abs(delta_west):.0f}°（方位角 {sunset_az:.0f}°）"

    return {
        "sunrise": _format_hm(sunrise_min),
        "sunset": _format_hm(sunset_min),
        "golden_hour": f"{_format_hm(sunset_min - 50)}–{_format_hm(sunset_min + 10)}",
        "blue_hour": f"{_format_hm(sunset_min + 10)}–{_format_hm(sunset_min + 35)}",
        "sunset_azimuth": az_desc,
    }


def _moon_phase_info(date: dt.date) -> str:
    """按朔望月周期推算月相与夜拍银河适宜度。"""
    ref = dt.datetime(2000, 1, 6, 18, 14, tzinfo=dt.timezone.utc)
    target = dt.datetime(date.year, date.month, date.day, 12, 0, tzinfo=dt.timezone.utc)
    synodic = 29.53058867
    age = ((target - ref).total_seconds() / 86400.0) % synodic
    illum = int(round((1.0 - math.cos(2.0 * math.pi * age / synodic)) * 50.0))

    if age < 1.8 or age >= 27.7:
        name, hint = "新月", "几乎无月光干扰，极适合拍银河与流星雨"
    elif age < 6.4:
        name, hint = "峨眉月", "傍晚西天细月可入景，后半夜适合暗夜星空"
    elif age < 8.4:
        name, hint = "上弦月", "前半夜有月光，午夜月落后适合拍星空"
    elif age < 13.5:
        name, hint = "盈凸月", "月光较亮，适合拍月色风光与建筑剪影"
    elif age < 16.2:
        name, hint = "满月", "月光充沛，适合拍悬月地标与城市月升"
    elif age < 21.2:
        name, hint = "亏凸月", "前半夜较暗可拍星空，后半夜月光渐强"
    elif age < 23.2:
        name, hint = "下弦月", "前半夜无月光，适合拍银河与深空"
    else:
        name, hint = "残月", "夜空通透少月光，适合星空和黎明残月"
    return f"{name}（光照度约 {illum}%，{hint}）"


def _upcoming_astro_events(date: dt.date, *, include_long_horizon: bool = False) -> list[dict]:
    """返回当日及近期（或长周期询问时）的真实月食/日食/流星雨事件，按距今天数排序。"""
    events: list[dict] = []

    # 1. 年度流星雨（当年 + 下一年）
    for yr in (date.year, date.year + 1):
        for month, day, name, desc, tip in _ANNUAL_METEORS:
            ev_date = dt.date(yr, month, day)
            delta = (ev_date - date).days
            if -2 <= delta <= (120 if include_long_horizon else 35):
                events.append({
                    "date": ev_date.isoformat(),
                    "days_away": delta,
                    "kind": "流星雨",
                    "name": name,
                    "detail": desc,
                    "tip": tip,
                })

    # 2. 日食 / 月食年历
    horizon = 400 if include_long_horizon else 90
    for item in _ECLIPSES:
        ev_date = dt.date.fromisoformat(item["date"])
        delta = (ev_date - date).days
        if -1 <= delta <= horizon:
            events.append({
                "date": item["date"],
                "days_away": delta,
                "kind": item["kind"],
                "name": item["name"],
                "detail": item["china_vis"],
                "tip": item["tip"],
            })

    events.sort(key=lambda x: x["days_away"])
    return events[: (6 if include_long_horizon else 4)]


def _resolve_user_location(
    message: str,
    latitude: float | None,
    longitude: float | None,
    location_name: str,
    context_summary: str,
) -> tuple[str, float, float, bool]:
    """解析用户目标城市与坐标：(city_label, lat, lng, is_exact_gps)。

    优先级：消息里显式提到的城市 > 客户端 GPS + 地名 > 客户端 location_name > 上下文摘要里的城市 > 默认北京。
    """
    mentioned_city = places.extract_city_from_text(message or "")
    if mentioned_city:
        info = places.CITY_BY_NAME.get(mentioned_city)
        if info and info.lat is not None and info.lng is not None:
            return info.name, info.lat, info.lng, False

    has_gps = (
        latitude is not None
        and longitude is not None
        and (-90.0 <= latitude <= 90.0)
        and (-180.0 <= longitude <= 180.0)
        and not (abs(latitude) < 1e-4 and abs(longitude) < 1e-4)
    )
    loc_city = places.extract_city_from_text(location_name or "")
    if has_gps:
        if loc_city:
            return loc_city, float(latitude), float(longitude), True
        inferred = places.resolve_post_city(location_name or "", float(latitude), float(longitude))
        label = inferred or (location_name.strip() if location_name else "当前位置")
        return label, float(latitude), float(longitude), True

    if loc_city:
        info = places.CITY_BY_NAME.get(loc_city)
        if info and info.lat is not None and info.lng is not None:
            return info.name, info.lat, info.lng, False

    if context_summary:
        ctx_city = places.extract_city_from_text(context_summary)
        if ctx_city:
            info = places.CITY_BY_NAME.get(ctx_city)
            if info and info.lat is not None and info.lng is not None:
                return info.name, info.lat, info.lng, False

    return "北京市", 39.9042, 116.4074, False


def compute_astronomy_brief(
    city: str,
    lat: float,
    lng: float,
    date: dt.date,
    *,
    include_long_horizon: bool = False,
) -> dict:
    solar = _solar_times_and_azimuth(date, lat, lng)
    moon = _moon_phase_info(date)
    raw_events = _upcoming_astro_events(date, include_long_horizon=include_long_horizon)
    formatted_events: list[str] = []
    for ev in raw_events:
        d = ev["days_away"]
        when = "就在今天/昨夜" if d <= 0 else (f"{d} 天后" if d <= 30 else ev["date"])
        formatted_events.append(f"{ev['date']}（{when}）{ev['name']}：{ev['detail']}")

    return {
        "date": date.isoformat(),
        "city": city,
        "sunrise": solar["sunrise"],
        "sunset": solar["sunset"],
        "golden_hour": solar["golden_hour"],
        "blue_hour": solar["blue_hour"],
        "sunset_azimuth": solar["sunset_azimuth"],
        "moon_phase": moon,
        "upcoming_events": formatted_events,
        "_raw_events": raw_events,
    }


# ==================== 附近打卡地分析（基于社区真实作品）====================

def _haversine_km(lat1: float, lng1: float, lat2: float, lng2: float) -> float:
    r = 6371.0
    p1, p2 = math.radians(lat1), math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lng2 - lng1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2.0 * r * math.asin(min(1.0, math.sqrt(a)))


def find_nearby_spots(
    db: Session,
    city: str,
    lat: float,
    lng: float,
    *,
    limit: int = 5,
) -> list[dict]:
    """从社区已审核作品中聚合并排序附近热门拍照打卡地。"""
    rows = (
        db.query(
            Post.location_name,
            Post.latitude,
            Post.longitude,
            Post.style,
            Post.view_count,
            Post.id,
        )
        .filter(Post.status == "approved", Post.deleted_at.is_(None))
        .order_by(Post.view_count.desc(), Post.id.desc())
        .limit(400)
        .all()
    )

    target_city = places.normalize_city_name(city)
    grouped: dict[str, dict] = defaultdict(lambda: {"dists": [], "count": 0, "likes": 0, "styles": Counter()})

    for loc_name, plat, plng, style, likes, post_id in rows:
        name = (loc_name or "").strip()
        if not name:
            continue
        has_coord = (
            plat is not None and plng is not None
            and not (abs(float(plat)) < 1e-4 and abs(float(plng)) < 1e-4)
        )
        dist: float | None = None
        if has_coord:
            dist = _haversine_km(lat, lng, float(plat), float(plng))

        post_city = places.resolve_post_city(name, plat, plng)
        # 已知行政归属时只取同城，避免把“泰州市…南京师范大学”算作南京实拍。
        if target_city and post_city:
            matches = post_city == target_city
        else:
            matches = dist is not None and dist <= 80.0
        if matches:
            entry = grouped[name]
            entry.setdefault("post_id", post_id)
            if dist is not None:
                entry["dists"].append(dist)
            entry["count"] += 1
            entry["likes"] += int(likes or 0)
            if style and style != "原图":
                entry["styles"][style] += 1

    ranked: list[tuple[float, dict]] = []
    for name, info in grouped.items():
        min_dist = round(min(info["dists"]), 1) if info["dists"] else None
        top_styles = [s for s, _ in info["styles"].most_common(2)]
        score = info["count"] * 2.5 + info["likes"] * 0.4 - (min_dist if min_dist is not None else 15.0) * 0.15
        tip_parts = []
        if top_styles:
            tip_parts.append(f"社区常拍「{'/'.join(top_styles)}」影调")
        if min_dist is not None:
            tip_parts.append(f"距参考点约 {min_dist:g} km" if min_dist >= .1 else "参考点附近")
        ranked.append((
            score,
            {
                "name": name,
                "post_id": info["post_id"],
                "distance_km": min_dist,
                "post_count": info["count"],
                "styles": top_styles,
                "tip": " · ".join(tip_parts) if tip_parts else "社区实拍热度打卡地",
            },
        ))

    ranked.sort(key=lambda item: item[0], reverse=True)
    return [item[1] for item in ranked[:limit]]


# ==================== 自动上下文压缩 ====================

_COMPRESS_PROMPT = """你是摄影对话记忆压缩器。请把「历史记忆摘要」和「较早对话记录」合并压缩为一段精炼的中文上下文记忆（不超过 220 字）。
要求：
1. 务必保留关键事实：用户所在/想去的城市、拍摄计划与路线偏好、提及的器材型号/预算、关注的天象或打卡地、已确认的 App 设置需求；
2. 删去寒暄与重复废话，用分号隔开要点；
3. 只输出压缩后的纯文本，不要标题或前缀。"""


def maybe_compress_context(
    history: list[dict],
    prev_summary: str,
) -> tuple[str, list[dict], bool]:
    """当对话轮数或字数达到阈值时，自动压缩较早对话进滚动摘要，仅保留最近几条原话。"""
    clean_history = [
        {"role": str(m.get("role", "")), "content": str(m.get("content", "")).strip()}
        for m in (history or [])
        if m.get("role") in ("user", "assistant") and str(m.get("content", "")).strip()
    ]
    total_chars = sum(len(m["content"]) for m in clean_history)

    if len(clean_history) < COMPRESS_TRIGGER_MESSAGES and total_chars < COMPRESS_TRIGGER_CHARS:
        return (prev_summary or "").strip(), clean_history, False

    keep = min(KEEP_RECENT_MESSAGES, max(2, len(clean_history) - 2))
    older = clean_history[:-keep]
    recent = clean_history[-keep:]

    if not older:
        return (prev_summary or "").strip(), recent, False

    transcript = "\n".join(
        f"{'用户' if m['role'] == 'user' else '助手'}：{m['content'][:220]}"
        for m in older
    )

    new_summary = ""
    if llm.is_available():
        try:
            prompt_body = (
                f"历史记忆摘要：{(prev_summary or '无').strip()}\n\n"
                f"需要合并压缩的较早对话：\n{transcript}"
            )
            new_summary = llm.chat(
                [
                    {"role": "system", "content": _COMPRESS_PROMPT},
                    {"role": "user", "content": prompt_body},
                ],
                temperature=0.15,
            ).strip()
        except llm.LlmUnavailable as exc:
            logger.warning("上下文压缩降级到本地摘要: %s", exc)

    if not new_summary:
        new_summary = _local_compress(prev_summary, older)

    return new_summary[:260], recent, True


def _local_compress(prev_summary: str, older: list[dict]) -> str:
    """无 LLM 时的确定性上下文压缩：提取用户核心诉求与城市/器材线索。"""
    chunks: list[str] = []
    if prev_summary and prev_summary.strip():
        chunks.append(prev_summary.strip()[:100])
    user_lines = [m["content"].replace("\n", " ")[:48] for m in older if m["role"] == "user"]
    if user_lines:
        chunks.append("曾咨询：" + "；".join(user_lines[-4:]))
    joined = " | ".join(chunks)
    return joined[:240] if joined else "持续进行摄影规划与咨询对话"


# ==================== 意图判断与端内动作映射 ====================

def classify_social_reply(message: str) -> str | None:
    """识别纯礼貌回应 / 确认 / 感谢 / 寒暄，直接给出自然友好的回复。

    既不会误判为无关问题，也不会触发任何定位或天象计算。
    """
    raw = (message or "").strip()
    if not raw or len(raw) > 24:
        return None
    low = raw.lower()
    if any(kw in low for kw in _OFF_TOPIC_KEYWORDS):
        return None
    if any(kw in low for kw in _PHOTO_DOMAIN_KEYWORDS):
        return None

    # 去标点/空白后匹配整句或双词组合（例如 "好的，谢谢！" / "ok 收到"）
    parts = [p for p in _PUNCT_STRIP_RE.split(low) if p]
    compact = "".join(parts)
    if not compact:
        return None

    if compact in _GREETING_TOKENS or (parts and all(p in _GREETING_TOKENS for p in parts)):
        return (
            "你好呀！我是「留白」的摄影助手。想规划拍摄路线、查日落天象、"
            "找附近打卡地、对比相机镜头参数价格，或者找软件设置，随时告诉我～"
        )

    if compact in _THANKS_TOKENS:
        return "不客气呀～拍摄时随时需要看光线、找机位或调参数，直接喊我就行。"

    if compact in _ACK_TOKENS:
        return "好嘞，有需要随时叫我！祝你出片顺利～"

    # 允许短组合，例如 "好的 谢谢" / "ok收到" / "明白了谢谢你"
    all_polite = _ACK_TOKENS | _THANKS_TOKENS | _GREETING_TOKENS
    if parts and all(p in all_polite for p in parts):
        if any(p in _THANKS_TOKENS for p in parts):
            return "不客气呀～有其他拍摄想法或问题随时告诉我！"
        return "好嘞，随时都在！有想拍的题材再告诉我～"

    # 无分隔符的短组合（如 "好的谢谢"、"ok收到"、"明白了谢谢"）
    if len(compact) <= 10:
        for t in _THANKS_TOKENS:
            if t in compact:
                rest = compact.replace(t, "", 1)
                if not rest or rest in _ACK_TOKENS or rest in _GREETING_TOKENS:
                    return "不客气呀～拍摄时有需要随时找我！"
        for a in _ACK_TOKENS:
            if len(a) >= 2 and compact.startswith(a):
                rest = compact[len(a):]
                if rest in _ACK_TOKENS:
                    return "好嘞，有需要随时叫我！祝你出片顺利～"

    return None


def is_clearly_off_topic(message: str, recent_history: list[dict], context_summary: str) -> bool:
    """确定性前置拦截明显与摄影/App 无关的提问，不浪费上下文与 token。"""
    text = (message or "").strip()
    if not text:
        return False
    if classify_social_reply(text) is not None:
        return False
    low = text.lower()

    # 包含任意摄影、天象、打卡地、器材、软件设置相关词 -> 一定属于领域内
    if any(kw in low for kw in _PHOTO_DOMAIN_KEYWORDS):
        return False

    # 极短的承接词（例如“继续”、“还有吗”、“再详细点”、“谢谢”）在已有摄影上下文时放行
    if len(text) <= 12 and (recent_history or context_summary):
        if not any(kw in low for kw in _OFF_TOPIC_KEYWORDS):
            return False

    if any(kw in low for kw in _OFF_TOPIC_KEYWORDS):
        return True
    return False


def _destination(text: str) -> str | None:
    # 地址识别保留原有的路名、学校等排除规则。行程里的目的地优先于出发城市。
    for part in reversed(re.split(r"前往|去往|飞往|去|到|打算在|想在|位于|目的地是|[，,。\s]", text)):
        city = places.extract_city_from_text(part)
        if city:
            return city
    return places.extract_city_from_text(text)


def accepted_offer(message: str, history: list[dict]) -> str:
    """只承接紧邻的提议，不把感谢、历史确认或“收到”当作请求。"""
    answer = _PUNCT_STRIP_RE.sub("", message.lower())
    if answer not in {"好", "好的", "好啊", "好呀", "好吧", "行", "可以", "可以的", "是的",
                      "没问题", "ok", "okay", "嗯", "嗯嗯", "要", "需要", "继续", "就这样", "按你说的来"}:
        return ""
    if not history or history[-1]["role"] != "assistant":
        return ""
    last = history[-1]["content"].strip()
    proposal = re.split(r"[。！？!?\n]", last.rstrip("。！？!?～ "))[-1].strip()
    if re.search(r"要不要|是否需要|需不需要|想不想|需要我|我可以|我帮你|我来|要我|想让我|要帮你|要继续|可以帮你|(?:要|帮|想).*[吗呢]|可以吗", proposal):
        return proposal[:300]
    return ""


# 仅返回可预览的白名单动作。模型没有执行权限，设备上的手动点击才会打开拍摄页。
_INTENTS = {
    "night": ("camera", "进入夜景拍摄", "本地 3 秒档 · 自动曝光 · 关闭闪光灯"),
    "portrait": ("camera", "进入人像拍摄", "人像模式 · 主摄 · 自动曝光"),
    "fast": ("camera", "进入抓拍模式", "抓拍模式 · 自动曝光"),
    "dark": ("settings", "切换到深色模式", "设置 · 外观"),
    "light": ("settings", "切换到浅色模式", "设置 · 外观"),
    "mark_on": ("settings", "开启署名水印", "设置 · 署名水印"),
    "mark_off": ("settings", "关闭署名水印", "设置 · 署名水印"),
    "map": ("map", "打开本地地图", "查看社区作品点位"),
}


def resolve_app_intent(message: str, suggestion: str = "") -> dict | None:
    if re.search(r"别|不想|不需要|不要|不用|不拍|不切换|不打开|不改|无法|打不开|取消操作|去水印|去掉水印|修图|这张图|这张照片", message):
        return None
    intent = suggestion
    if not intent:
        for pattern, name in (
            (r"(?:拍|夜景模式|相机|取景).*?(?:夜景|夜色|夜空|星空|灯轨|夜拍)|夜景模式|夜景怎么拍", "night"),
            (r"拍(?:摄)?(?:一组|一张|个)?人像|人像模式", "portrait"),
            (r"抓拍模式|抓拍运动", "fast"),
            (r"(?:想要?|切换到?|改成|打开|使用)(?:深色|暗色|暗黑)(?:模式|主题|界面)", "dark"),
            (r"(?:想要?|切换到?|改成|打开|使用)浅色(?:模式|主题|界面)", "light"),
            (r"(?:开启|打开|启用)(?:署名)?水印", "mark_on"),
            (r"(?:关闭|关掉|停用)(?:署名)?水印", "mark_off"),
        ):
            if re.search(pattern, message):
                intent = name
                break
    if intent not in _INTENTS:
        return None
    target, label, subtitle = _INTENTS[intent]
    return dict(type="prepare", target=target, label=label, subtitle=subtitle, extra=intent)


def detect_app_actions(message: str, llm_targets: list[str] | None = None) -> list[dict]:
    """根据用户问题与模型建议生成端内可点击跳转动作（去重，最多 3 个）。"""
    low = (message or "").lower()
    seen: set[str] = set()
    actions: list[dict] = []

    for target in (llm_targets or []):
        t = str(target or "").strip()
        if t in _ACTION_CATALOG and t not in seen:
            seen.add(t)
            actions.append(dict(_ACTION_CATALOG[t]))

    for keywords, action in _SETTING_ACTIONS:
        if any(kw in low for kw in keywords):
            t = action["target"]
            if t not in seen:
                seen.add(t)
                actions.append(dict(action))

    return actions[:3]


def _needs_astronomy(message: str) -> bool:
    low = (message or "").lower()
    return any(kw in low for kw in _ASTRONOMY_KEYWORDS)


def _needs_spots(message: str) -> bool:
    low = (message or "").lower()
    return any(kw in low for kw in _SPOT_KEYWORDS) or _needs_astronomy(message)


def _needs_gear(message: str) -> bool:
    low = (message or "").lower()
    return any(kw in low for kw in _GEAR_KEYWORDS)


# ==================== Agent 工具定义（OpenAI Function Calling）====================

_AGENT_TOOLS: list[dict] = [
    {
        "type": "function",
        "function": {
            "name": "resolve_app_intent",
            "description": "根据用户明确的拍摄需求或应用设置偏好判断意图，准备一张跳转卡。仅作建议，不能宣称已执行。夜景与深色界面是不同需求。否定、修图、含糊的需求不调用。",
            "parameters": {
                "type": "object", "properties": {"intent": {"type": "string", "enum": list(_INTENTS)}},
                "required": ["intent"], "additionalProperties": False,
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_user_location",
            "description": (
                "调用用户手机 GPS 获取当前所在城市与经纬度。"
                "当用户询问当地日出、日落/落日、夕阳、天象、附近打卡地、外拍路线，但对话中未明确指定城市名时，必须优先调用此工具。"
                "如果用户已经明确说出城市名（如南京、杭州），或问器材参数/软件设置/普通构图，则不要调用。"
            ),
            "parameters": {"type": "object", "properties": {}, "required": []},
        },
    },
    {
        "type": "function",
        "function": {
            "name": "get_astronomy_forecast",
            "description": (
                "计算指定城市与日期的准确日出、日落/落日、黄金时刻、蓝调时刻、日落方位角、月相，"
                "以及近期真实月食、日全食、日环食、流星雨预报。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "city": {
                        "type": "string",
                        "description": "城市名称（如 泰州市、南京市）；若查询用户当前所在地请先调用 get_user_location 并传入结果城市",
                    },
                    "date_offset_days": {
                        "type": "integer",
                        "description": "相对今天的偏移天数：0=今天，1=明天，2=后天，-1=昨天",
                    },
                    "include_events": {
                        "type": "boolean",
                        "description": "是否查询长周期月食、日全食、流星雨等天象年历；用户问到月食/日食/流星雨/近期天象时设为 true",
                    },
                },
                "required": [],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "search_nearby_spots",
            "description": (
                "从社区真实已发布作品中检索指定城市或用户当前位置附近的热门拍照打卡地、距离和常用影调。"
                "适合规划拍摄路线、推荐日落/天象观测机位、查找附近打卡地时调用。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "city": {
                        "type": "string",
                        "description": "目标城市名称；查询用户当前位置附近时可留空或填入定位城市",
                    },
                    "limit": {
                        "type": "integer",
                        "description": "返回打卡地数量，默认 4，最多 6",
                    },
                },
                "required": [],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "suggest_app_navigation",
            "description": (
                "在回复下方生成「留白」App 端内可点击跳转卡片，仅当用户询问软件设置、功能入口或想跳转某个页面时调用。"
            ),
            "parameters": {
                "type": "object",
                "properties": {
                    "targets": {
                        "type": "array",
                        "items": {
                            "type": "string",
                            "enum": [
                                "settings", "camera", "map", "ai_task", "photo_editor",
                                "create_post", "search", "gallery", "my_photos",
                                "my_favorites", "user_info",
                            ],
                        },
                        "description": "需要推荐给用户直达的页面标识列表",
                    }
                },
                "required": ["targets"],
            },
        },
    },
]

_WEEKDAYS_CN = ("一", "二", "三", "四", "五", "六", "日")


def _has_valid_gps(latitude: float | None, longitude: float | None) -> bool:
    return (
        latitude is not None
        and longitude is not None
        and (-90.0 <= latitude <= 90.0)
        and (-180.0 <= longitude <= 180.0)
        and not (abs(latitude) < 1e-4 and abs(longitude) < 1e-4)
    )


def _infer_date_offset(text: str) -> int:
    if "大后天" in text:
        return 3
    if "后天" in text:
        return 2
    if "明天" in text or "明日" in text:
        return 1
    if "昨天" in text or "昨日" in text:
        return -1
    return 0


def _resolve_city_coords(
    city_arg: str,
    latitude: float | None,
    longitude: float | None,
    location_name: str,
    context_summary: str,
) -> tuple[str, float, float, bool] | None:
    """把工具参数中的 city 或已有 GPS 解析为 (city_name, lat, lng, is_exact_gps)；完全未知时返回 None。"""
    explicit = places.extract_city_from_text(city_arg or "") or places.normalize_city_name(city_arg or "")
    if explicit:
        info = places.CITY_BY_NAME.get(explicit)
        if info and info.lat is not None and info.lng is not None:
            # 若显式城市正好与 GPS 所在城市一致，保留更精确的 GPS 坐标
            if _has_valid_gps(latitude, longitude):
                gps_city = places.extract_city_from_text(location_name or "") or places.resolve_post_city(
                    location_name or "", float(latitude), float(longitude)  # type: ignore[arg-type]
                )
                if gps_city == info.name:
                    return info.name, float(latitude), float(longitude), True  # type: ignore[arg-type]
            return info.name, info.lat, info.lng, False

    if _has_valid_gps(latitude, longitude):
        loc_city = places.extract_city_from_text(location_name or "") or places.resolve_post_city(
            location_name or "", float(latitude), float(longitude)  # type: ignore[arg-type]
        )
        label = loc_city or (location_name.strip() if location_name else "当前位置")
        return label, float(latitude), float(longitude), True  # type: ignore[arg-type]

    if location_name:
        loc_city = places.extract_city_from_text(location_name)
        if loc_city:
            info = places.CITY_BY_NAME.get(loc_city)
            if info and info.lat is not None and info.lng is not None:
                return info.name, info.lat, info.lng, False

    if context_summary:
        ctx_city = places.extract_city_from_text(context_summary)
        if ctx_city:
            info = places.CITY_BY_NAME.get(ctx_city)
            if info and info.lat is not None and info.lng is not None:
                return info.name, info.lat, info.lng, False

    return None


# ==================== 主入口：Dot 摄影聊天（Agent 工具调用驱动）====================

_DOT_SYSTEM_PROMPT = """你是「留白」摄影 App 里的专属 AI 摄影 Agent（风格参考 GPT Dot：自然、简洁、有温度、条理清晰、像懂摄影的朋友一样随时接住上下文）。

你**只回答与摄影及「留白」App 有关的话题**，涵盖以下五大专长：
1. **拍摄计划与路线规划**：结合真实位置/城市与时间给出分时段可执行路线（含顺光逆光朝向/交通/避坑建议）。
2. **附近打卡地分析**：调用 `search_nearby_spots` 获取真实社区实拍打卡地，并结合城市视野条件补充机位建议。
3. **日出/落日与天象预报**：调用 `get_astronomy_forecast` 获取准确日出/日落/落日/黄金时刻/蓝调时刻/日落方位角/月相及月食、日全食、流星雨预报；如果用户没说城市，**必须先调用 `get_user_location` 获取用户当前位置**，不要猜城市也不要直接说“我拿不到位置”。
4. **摄影器材顾问**：用户询问任何相机、镜头、三脚架或滤镜时，直接给出核心参数（画幅/像素/对焦/防抖/重量/卡口）、合理人民币参考价格区间与真实选购建议，**不要调用定位或天文工具**。
5. **「留白」软件设置与教程**：严格依据下方【App 真实页面与设置路径】给出清晰开启步骤，并调用 `suggest_app_navigation` 附上端内直达按钮。

【工具使用原则】：
- 用户说想拍夜景、人像、抓拍或需要特定外观时，优先调用 resolve_app_intent，给出可点的预设和简短说明。只提供建议，由用户点选，不会自动拍照。
- 当用户肯定上轮具体建议时，直接完成刚才提议的内容。沿用已指定的目的地和日期，不能用当前 GPS 替换。
- 只要用户问“今天/明天/后天什么时候日落/落日/日出/有流星雨/月食”或“附近哪拍好看/帮我规划附近路线”且未指明城市，**立即调用 `get_user_location`**；拿到城市与坐标后再调用 `get_astronomy_forecast`（注意正确填写 `date_offset_days`：今天=0、明天=1、后天=2）和/或 `search_nearby_spots`。
- 如果用户已经指明城市（如“南京明天落日几点”），无需调 `get_user_location`，直接调 `get_astronomy_forecast(city="南京市", date_offset_days=1)`。
- 如果工具返回 `ok: false`（如用户未授予定位权限），礼貌说明并请用户告诉所在城市。

【严格边界与礼貌交互】：
- 如果用户的问题与摄影、拍照、路线踩点、天象拍摄、摄影器材或「留白」App 功能设置完全无关（例如写代码、解数学题、理财炒股、看病问诊、做菜、政治八卦、闲聊杂题等），用委婉友好的语气告知不回答无关问题并轻柔引导回摄影话题，且在回复最后单独一行写 `[OFF_TOPIC]`。
- **重要例外**：对于用户的礼貌回应、确认、感谢、寒暄或承接追问（例如「好」「好的」「OK」「收到」「明白了」「谢谢」「你好」「再详细说说」「还有别的吗」等），**绝对不是无关问题**！像朋友一样简短自然回应即可，绝不要写 `[OFF_TOPIC]`。

【输出格式要求】：
- 先给一句直达结论，再按主题分成短消息，消息间空一行。不要展示内部推理。直接输出干净自然的中文正文（控制在 380 字以内），**不要使用 `**`、`###` 等 Markdown 符号**，可用自然分段与 `·` 要点。"""

_META_ACTION_RE = re.compile(r"\[ACTION:([a-zA-Z0-9_,\s]+)\]")
_META_OFF_TOPIC_RE = re.compile(r"\[OFF_TOPIC\]")


def _parse_plain_dot_output(raw: str) -> tuple[str, bool, list[str]]:
    """解析纯文本模式的大模型回复：提取末尾 [OFF_TOPIC] 与 [ACTION:...] 标记并清理 Markdown 星号。"""
    text = (raw or "").strip()
    refused = bool(_META_OFF_TOPIC_RE.search(text))
    targets: list[str] = []
    for m in _META_ACTION_RE.finditer(text):
        for tok in m.group(1).split(","):
            t = tok.strip()
            if t and t in _ACTION_CATALOG and t not in targets:
                targets.append(t)

    cleaned = _META_OFF_TOPIC_RE.sub("", text)
    cleaned = _META_ACTION_RE.sub("", cleaned)
    # 去掉移动端生硬的 Markdown 加粗与标题井号
    cleaned = re.sub(r"\*\*(.+?)\*\*", r"\1", cleaned)
    cleaned = re.sub(r"^#{1,4}\s+", "", cleaned, flags=re.MULTILINE)
    cleaned = re.sub(r"\n{3,}", "\n\n", cleaned).strip()
    return cleaned, refused, targets


def _local_dot_reply(
    message: str,
    astro: dict | None,
    spots: list[dict],
    actions: list[dict],
    city: str,
) -> tuple[str, bool, bool, bool]:
    """无 LLM 时的完整本地规则引擎，保证离线/测试环境覆盖全部场景。"""
    low = (message or "").lower()
    show_astro = _needs_astronomy(message)
    show_spots = _needs_spots(message)

    if "语音输入" in low or "工作模式" in low:
        return "「聊天」和「工作」都能语音输入。点输入框右侧的麦克风，允许录音后说普通话，手机会离线转成文字。确认或编辑后再点发送。", False, False, False
    if any(a["target"] == "map" for a in actions) and not show_spots:
        return "点首页顶部的地图图标可查看本地作品点位，也可以点下方卡片直接进入。", False, False, False

    # 1. 软件设置教程
    if actions and any(
        kw in low
        for kw in ("设置", "水印", "主题", "深色", "浅色", "缓存", "云端滤镜", "本地滤镜", "gps", "定位", "自动发布", "怎么开", "在哪开", "开启")
    ):
        lines = ["你可以在「留白」里按下面路径快速设置："]
        if "水印" in low or "署名" in low:
            lines.append("• 开启署名水印：点底部「我的」→「设置」→「拍摄与出片」→ 打开「署名水印」，出片右下角会自动压印留白与账号名。")
        if "主题" in low or "深色" in low or "浅色" in low or "暗黑" in low:
            lines.append("• 切换深浅主题：点底部「我的」→「设置」→「外观 · 主题」，选择浅色、深色或跟随系统。")
        if "滤镜" in low or "云端" in low:
            lines.append("• 切换拍摄滤镜处理方式：在「设置 → 拍摄与出片」切换「拍摄滤镜 · 本地/云端处理」；拍摄时点滤镜图标还能打开 2D 调色盘。")
        if "定位" in low or "gps" in low or "地点" in low:
            lines.append("• 自动记录拍摄地点：在「设置 → 拍摄与出片」打开「自动记录拍摄地点」，拍照会自动写入 GPS 用于地图打卡。")
        if "缓存" in low:
            lines.append("• 清理图片缓存：在「设置 → 通用 → 清除图片缓存」滑动确认即可，不会影响已发布作品。")
        if "发布" in low:
            lines.append("• 自动发布开关在「设置 → 拍摄与出片 → 自动发布作品」；手动发帖点底部「+」按钮即可。")
        if len(lines) == 1:
            lines.append("• 点底部「我的」→「设置」即可调整主题、云端滤镜、署名水印、自动 GPS 记录、自动发布与缓存清理。")
        lines.append("我已经在下方附上了直达按钮，点一下就能跳过去。")
        return "\n".join(lines), False, False, False

    # 2. 天象 / 日落 / 流星雨 / 月食 / 日全食 + 附近最佳机位
    if show_astro and astro is not None:
        lines = [
            f"帮你算好了 {city}（{astro['date']}）的黄金光线与天象：",
            f"• 今日日出 {astro['sunrise']} · 日落 {astro['sunset']}（方位：{astro['sunset_azimuth']}）",
            f"• 黄金时刻 {astro['golden_hour']} · 蓝调时刻 {astro['blue_hour']}",
            f"• 今日月相：{astro['moon_phase']}",
        ]
        if astro["upcoming_events"]:
            lines.append("• 近期重点天象：" + "；".join(astro["upcoming_events"][:2]))
        if spots:
            spot_names = "、".join(s["name"] for s in spots[:3])
            lines.append(f"• 结合社区实拍，附近优先推荐打卡地：{spot_names}；拍日落尽量选西向无遮挡的水岸/高地，拍流星或月食优先 30km 外暗夜开阔处。")
        else:
            lines.append(f"• 机位建议：在 {city} 拍日落优先找西偏南视野开阔的江畔、湖岸或城市观景台；拍流星雨和月食尽量避开市中心光污染。")
        return "\n".join(lines), False, True, bool(spots)

    # 3. 摄影设备参数与价格
    if _needs_gear(message):
        matched = [g for g in _GEAR_KB if any(k in low for k in g["keys"])]
        if matched:
            lines = ["整理了对应的摄影器材核心参数与参考价格："]
            for g in matched[:2]:
                lines.append(f"• {g['name']}：{g['specs']}｜{g['price']}。{g['fit']}")
            lines.append("如果你告诉我具体预算和主拍题材（人像/风光/扫街/视频），我可以帮你配一套更精准的机身+镜头方案。")
            return "\n".join(lines), False, False, False
        return (
            "当前处于离线本地兜底模式，暂未收录你问的这款具体型号参数；"
            "联网后我可以为你实时查询它的详细规格、参考价格与同价位对比。",
            False,
            False,
            False,
        )

    # 4. 拍摄计划 / 路线规划 / 附近打卡地
    if show_spots:
        sunset_hint = f"（今日日落 {astro['sunset']}，黄金时刻 {astro['golden_hour']}）" if astro else ""
        lines = [f"为你规划了一份 {city or '当地'} 的顺光线拍摄思路{sunset_hint}："]
        if spots:
            for idx, s in enumerate(spots[:3], 1):
                lines.append(f"{idx}. {s['name']}（{s['tip']}）")
        else:
            lines.append(f"1. 下午 15:00–16:30：先拍 {city or '市区'} 老街/建筑几何光影，利用斜射光做层次；")
            if astro:
                lines.append(f"2. {astro['golden_hour']}：转移到西向开阔的水岸或高地守日落暖光；")
                lines.append(f"3. {astro['blue_hour']}：留 20 分钟拍蓝调城市灯光与天空冷暖对比。")
            else:
                lines.append("2. 傍晚黄金时刻：转移到西向开阔的水岸或高地拍暖光与蓝调夜景。")
        lines.append("如果你告诉我出发时间和偏好题材（人像/街拍/风光），我可以细化到逐小时路线。")
        return "\n".join(lines), False, False, bool(spots)

    # 5. 常规摄影构图/曝光/修图引导
    if any(kw in low for kw in ("修图", "改图", "去路人", "擦除", "换色", "调色")):
        return (
            "如果想直接对照片做写实修改（去路人、加元素、改局部颜色或优化光影），"
            "可以点下方按钮切到「工作」上传照片，我会自动生成优化提示词交给即梦处理。",
            False,
            False,
            False,
        )

    if any(kw in low for kw in ("构图", "曝光", "怎么拍", "参数", "光圈", "快门", "iso", "人像", "夜景")):
        return (
            "给你三条立即可用的实战建议：\n"
            "• 构图：把主体放在三分线交点或利用前景框景，同时留出视线方向呼吸感；\n"
            "• 曝光：大光比场景优先对着高光测光（-0.3 到 -0.7 EV），保留天空细节，暗部后期可拉回；\n"
            "• 光线：尽量抓日落前后的黄金时刻或蓝调时刻，反差更柔和、层次更立体。",
            False,
            False,
            False,
        )

    # 无明显摄影相关关键词 -> 委婉拒绝
    if not any(kw in low for kw in _PHOTO_DOMAIN_KEYWORDS):
        return OFF_TOPIC_REPLY, True, False, False

    return (
        "我在听呢！你可以让我帮你规划拍摄路线、查看日落与近期天象、"
        "对比相机镜头参数价格，或者带你快速找到「留白」里的各项设置。",
        False,
        False,
        False,
    )


def chat_with_dot(
    *,
    db: Session,
    message: str,
    history: list[dict] | None = None,
    context_summary: str = "",
    latitude: float | None = None,
    longitude: float | None = None,
    location_name: str = "",
    local_date: str = "",
    image_url: str = "",
    location_attempted: bool = False,
    location_error: str = "",
    emit: Callable[[str, object], None] | None = None,
) -> dict:
    """执行一轮 Dot 摄影 Agent 对话：
    自动上下文压缩 + 原生 Function Calling（按需调用手机定位 / 天文推算 / 社区打卡地 / 页面直达）+ 领域守护。
    """
    text = (message or "").strip()
    if not text:
        return {
            "reply": "你好，我是「留白」的 AI 摄影伙伴。你可以问我拍摄路线、附近打卡地、日落与流星雨/月食天象、相机镜头参数价格，或软件设置教程。",
            "provider": "local",
            "context_summary": (context_summary or "").strip(),
            "compressed": False,
            "refused_off_topic": False,
            "actions": [],
            "nearby_spots": [],
            "astronomy": None,
            "need_client_tool": "",
            "tool_reason": "",
            "tools_used": [],
        }

    if emit:
        emit("status", "正在思考…")
    # 1. 自动上下文压缩
    updated_summary, recent_history, compressed = maybe_compress_context(history or [], context_summary)

    # 2. 纯礼貌回应 / 确认 / 感谢 / 寒暄：直接友好回应，不误拒、不触发任何工具
    offer = accepted_offer(text, recent_history)
    social_reply = None if offer else classify_social_reply(text)
    if social_reply is not None:
        return {
            "reply": social_reply,
            "provider": "social",
            "context_summary": updated_summary,
            "compressed": compressed,
            "refused_off_topic": False,
            "actions": [],
            "nearby_spots": [],
            "astronomy": None,
            "need_client_tool": "",
            "tool_reason": "",
            "tools_used": [],
        }

    # 3. 确定性无关问题快速委婉拒绝
    if is_clearly_off_topic(text, recent_history, updated_summary):
        return {
            "reply": OFF_TOPIC_REPLY,
            "provider": "guard",
            "context_summary": updated_summary,
            "compressed": compressed,
            "refused_off_topic": True,
            "actions": [],
            "nearby_spots": [],
            "astronomy": None,
            "need_client_tool": "",
            "tool_reason": "",
            "tools_used": [],
        }

    today = _parse_local_date(local_date)
    reply_text = ""
    provider = "local"
    refused_off_topic = False
    llm_action_targets: list[str] = []
    astro_out: dict | None = None
    spots_out: list[dict] = []
    tools_used: list[str] = []

    # 目的地优先于设备位置。简短确认沿用最近一次指定的城市。
    prior = next((m["content"] for m in reversed(recent_history) if m["role"] == "user"), "")
    destination = _destination(text)
    if offer:
        destination = _destination(offer) or _destination(prior) or _destination(recent_history[-1]["content"])
    intent_text = offer.removeprefix("要不要") if offer else text
    prepared = resolve_app_intent(intent_text)

    def _on_text(content: str) -> None:
        # 上游可能在结尾分片输出旧版控制标记，永远不要把这些标记画在界面上。
        visible = re.sub(r"\[[^\]]*$", "", content)
        cleaned = _parse_plain_dot_output(visible)[0].replace("**", "").rstrip("*")
        if emit and cleaned:
            emit("text", cleaned)

    def _record_tool(label: str) -> None:
        if label not in tools_used:
            tools_used.append(label)
            if emit:
                emit("tool", label)

    if prepared:
        _record_tool("意图识别")

    # 4. 真实 Agent Tool-Calling 循环（DeepSeek 自主决定是否调用手机定位 / 天文 / 打卡地 / 跳转）
    if llm.is_available():
        weekday = _WEEKDAYS_CN[today.weekday()]
        sys_sections = [
            _DOT_SYSTEM_PROMPT,
            f"【当前日期】今天是 {today.isoformat()}（星期{weekday}）。",
        ]
        if updated_summary:
            sys_sections.append(f"【自动压缩的早期对话记忆】\n{updated_summary}")
        sys_sections.append(f"【App 真实页面与设置路径】\n{_APP_FEATURES_GUIDE}")

        messages: list[dict] = [{"role": "system", "content": "\n\n".join(sys_sections)}]
        for item in recent_history[-6:]:
            messages.append({"role": item["role"], "content": item["content"]})

        request_text = text
        if offer:
            request_text += "。请直接落实上一条建议，结合之前的要求给出结果，别再问一次。"
            _record_tool("承接上轮建议")
        if destination:
            request_text += f"（本次拍摄目的地为{destination}）"
        user_parts: list[dict] = [{"type": "text", "text": request_text}]
        img_part = llm.image_part(image_url) if image_url else None
        if img_part:
            user_parts.append(img_part)
        messages.append({"role": "user", "content": user_parts if img_part else request_text})

        try:
            for _step in range(4):
                assistant_msg = llm.chat_with_tools(
                    messages,
                    tools=_AGENT_TOOLS,
                    model=llm.LLM_VISION_MODEL if img_part else llm.LLM_CHAT_MODEL,
                    temperature=0.45,
                    max_tokens=850,
                    **({"on_text": _on_text} if emit else {}),
                )
                tool_calls = assistant_msg.get("tool_calls") or []
                if not tool_calls:
                    cleaned, parsed_refused, parsed_targets = _parse_plain_dot_output(
                        str(assistant_msg.get("content") or "")
                    )
                    if cleaned:
                        reply_text = cleaned
                        refused_off_topic = parsed_refused
                        for t in parsed_targets:
                            if t not in llm_action_targets:
                                llm_action_targets.append(t)
                        provider = llm.PROVIDER
                    break

                if emit:
                    emit("text", "")
                    emit("status", "正在调用工具…")
                # 若任一工具需要当前手机定位且客户端尚未执行定位，立即挂起交由手机端采集 GPS
                for tc in tool_calls:
                    fn = tc.get("function") or {}
                    fn_name = str(fn.get("name") or "")
                    try:
                        fn_args = json.loads(fn.get("arguments") or "{}")
                        if not isinstance(fn_args, dict):
                            fn_args = {}
                    except ValueError:
                        fn_args = {}

                    need_gps_now = False
                    if fn_name == "get_user_location":
                        if not destination and not _has_valid_gps(latitude, longitude) and not location_attempted:
                            need_gps_now = True
                    elif fn_name in ("get_astronomy_forecast", "search_nearby_spots"):
                        city_arg = destination or str(fn_args.get("city") or "").strip()
                        if not city_arg and not _has_valid_gps(latitude, longitude) and not location_attempted:
                            if not places.extract_city_from_text(text):
                                need_gps_now = True

                    if need_gps_now:
                        return {
                            "reply": "",
                            "provider": llm.PROVIDER,
                            "context_summary": updated_summary,
                            "compressed": compressed,
                            "refused_off_topic": False,
                            "actions": [],
                            "nearby_spots": [],
                            "astronomy": None,
                            "need_client_tool": "get_user_location",
                            "tool_reason": "AI 正在调用手机定位…",
                            "tools_used": [],
                        }

                # 把 assistant 的 tool_calls 写入对话，并逐个执行工具返回结果
                messages.append(
                    {
                        "role": "assistant",
                        "content": assistant_msg.get("content") or "",
                        "tool_calls": tool_calls,
                    }
                )

                for tc in tool_calls:
                    tc_id = str(tc.get("id") or "")
                    fn = tc.get("function") or {}
                    fn_name = str(fn.get("name") or "")
                    try:
                        fn_args = json.loads(fn.get("arguments") or "{}")
                        if not isinstance(fn_args, dict):
                            fn_args = {}
                    except ValueError:
                        fn_args = {}

                    tool_result: dict
                    if fn_name == "resolve_app_intent":
                        choice = resolve_app_intent(intent_text, str(fn_args.get("intent") or ""))
                        if choice:
                            prepared = prepared or choice
                            _record_tool("意图识别")
                        tool_result = {"ok": bool(choice), "suggestion": prepared, "executed": False}
                    elif fn_name == "get_user_location":
                        if destination:
                            tool_result = {"ok": True, "source": "destination", "city": destination}
                        elif _has_valid_gps(latitude, longitude):
                            resolved = _resolve_city_coords(
                                "", latitude, longitude, location_name, updated_summary
                            )
                            city_label = resolved[0] if resolved else (location_name or "当前位置")
                            _record_tool("手机定位")
                            tool_result = {
                                "ok": True,
                                "source": "gps",
                                "city": city_label,
                                "location_name": location_name or city_label,
                                "latitude": round(float(latitude), 5),  # type: ignore[arg-type]
                                "longitude": round(float(longitude), 5),  # type: ignore[arg-type]
                            }
                        elif location_name and places.extract_city_from_text(location_name):
                            city_label = places.extract_city_from_text(location_name) or location_name
                            _record_tool("常驻城市")
                            tool_result = {
                                "ok": True,
                                "source": "profile",
                                "city": city_label,
                                "location_name": location_name,
                            }
                        else:
                            tool_result = {
                                "ok": False,
                                "error": location_error or "未能获取到手机定位权限或信号，请礼貌请用户告知所在城市",
                            }

                    elif fn_name == "get_astronomy_forecast":
                        city_arg = destination or str(fn_args.get("city") or "").strip()
                        try:
                            offset_days = max(-7, min(30, int(fn_args.get("date_offset_days", 0) or 0)))
                        except (TypeError, ValueError):
                            offset_days = 0
                        include_events = bool(fn_args.get("include_events", False))
                        resolved = _resolve_city_coords(
                            city_arg, latitude, longitude, location_name, updated_summary
                        )
                        if resolved is None:
                            tool_result = {
                                "ok": False,
                                "error": "缺少城市与坐标，请先询问用户所在城市",
                            }
                        else:
                            r_city, r_lat, r_lng, _ = resolved
                            target_date = today + dt.timedelta(days=offset_days)
                            brief = compute_astronomy_brief(
                                r_city, r_lat, r_lng, target_date, include_long_horizon=include_events
                            )
                            astro_out = {k: v for k, v in brief.items() if not k.startswith("_")}
                            _record_tool("天文推算")
                            tool_result = {"ok": True, **astro_out}

                    elif fn_name == "search_nearby_spots":
                        city_arg = destination or str(fn_args.get("city") or "").strip()
                        try:
                            limit = max(1, min(6, int(fn_args.get("limit", 4) or 4)))
                        except (TypeError, ValueError):
                            limit = 4
                        resolved = _resolve_city_coords(
                            city_arg, latitude, longitude, location_name, updated_summary
                        )
                        if resolved is None:
                            tool_result = {
                                "ok": False,
                                "error": "缺少城市与坐标，无法检索附近打卡地",
                            }
                        else:
                            r_city, r_lat, r_lng, _ = resolved
                            found = find_nearby_spots(db, r_city, r_lat, r_lng, limit=limit)
                            spots_out = found[:limit]
                            _record_tool("附近打卡地")
                            tool_result = {
                                "ok": True,
                                "city": r_city,
                                "spots": spots_out,
                                "note": "" if spots_out else "社区暂无该城市实拍作品，请结合当地知名免费摄影机位补充建议",
                            }

                    elif fn_name == "suggest_app_navigation":
                        raw_targets = fn_args.get("targets") or []
                        valid = []
                        if isinstance(raw_targets, list):
                            for t in raw_targets:
                                ts = str(t or "").strip()
                                if ts in _ACTION_CATALOG and ts not in llm_action_targets:
                                    llm_action_targets.append(ts)
                                    valid.append(ts)
                        if valid:
                            _record_tool("页面直达")
                        tool_result = {"ok": True, "attached_targets": valid}

                    else:
                        tool_result = {"ok": False, "error": f"未知工具 {fn_name}"}

                    messages.append(
                        {
                            "role": "tool",
                            "tool_call_id": tc_id,
                            "content": json.dumps(tool_result, ensure_ascii=False),
                        }
                    )
        except llm.LlmUnavailable as exc:
            logger.warning("Dot Agent 调用大模型失败，降级本地规则: %s", exc)

    # 5. 离线 / 无大模型兜底（保证断网与单元测试全部可用）
    if not reply_text:
        fallback_text = f"{prior}。{offer}" if offer else text
        planning_trip = bool(destination and re.search("想去|前往|路线|行程|外拍|打卡|机位", fallback_text))
        want_astro = _needs_astronomy(fallback_text) or planning_trip
        want_spots = _needs_spots(fallback_text) or planning_trip
        mentioned_city = destination
        want_location = want_astro or want_spots or bool(mentioned_city)

        city = ""
        astro_local: dict | None = None
        spots_local: list[dict] = []
        if want_location:
            city, lat, lng, _ = _resolve_user_location(
                destination or fallback_text, latitude, longitude, location_name, updated_summary
            )
            if want_astro or want_spots:
                offset = _infer_date_offset(fallback_text)
                long_horizon = any(kw in text for kw in ("月食", "月全食", "日食", "日全食", "日环食", "流星", "天象"))
                astro_local = compute_astronomy_brief(
                    city, lat, lng, today + dt.timedelta(days=offset), include_long_horizon=long_horizon
                )
                if want_spots:
                    spots_local = find_nearby_spots(db, city, lat, lng, limit=5)

        local_actions = detect_app_actions(fallback_text)
        reply_text, refused_off_topic, show_astro, show_spots = _local_dot_reply(
            fallback_text, astro_local, spots_local, local_actions, city
        )
        if offer and re.search("路线|行程|外拍计划|排进|时间表", offer):
            place = re.sub(r"^(?:要不要|是否需要|需要|想不想|要)?(?:我)?(?:帮你)?(?:把|将)?", "", offer)
            place = re.split("排进|排到|安排进|加进|列入|安排到|加入", place)[0][:32]
            subject = place if place and len(place) < len(offer) and "路线" not in place else (destination or "这次外拍")
            reply_text = (f"那就把{subject}安排在傍晚，按日落时间倒推。\n\n"
                          "日落前 60 分钟 · 到场踩点，先拍一组广角环境照，定好第二个机位。\n\n"
                          "日落前 20 分钟 · 回到主机位，锁住高光，等天空和灯光亮度接近。\n\n"
                          "日落后 20–40 分钟 · 切到夜景模式，拍完主画面再补倒影和局部。")
            refused_off_topic = False
            show_astro = bool(astro_local and destination)
            show_spots = bool(spots_local and destination)
        elif planning_trip and astro_local and not show_astro:
            reply_text = (f"在{city}拍摄，可以把日落前后留给主机位。当天日落约 {astro_local['sunset']}，"
                          f"蓝调时段为 {astro_local['blue_hour']}。\n\n你想拍城市天际线、自然风景，还是人像？")
            refused_off_topic, show_astro, show_spots = False, True, True
        elif offer and refused_off_topic:
            reply_text = "我们接着刚才的建议来。你希望我先细化哪一部分？"
            refused_off_topic = False
        elif prepared and prepared["target"] == "camera" and not show_astro and not show_spots:
            reply_text = f"可以试试{prepared['subtitle']}。点下方卡片进入取景，构图后再按快门。"
            refused_off_topic = False
        if show_astro and astro_local is not None and not refused_off_topic:
            astro_out = {k: v for k, v in astro_local.items() if not k.startswith("_")}
        if show_spots and spots_local and not refused_off_topic:
            spots_out = spots_local[:4]
        provider = "local"

    actions = [] if refused_off_topic else detect_app_actions(text, llm_action_targets)
    if not refused_off_topic and prepared:
        actions = [prepared] + [a for a in actions if a["target"] != prepared["target"]][:2]
    for action in actions:
        if action["target"] == "search" and destination:
            action["extra"] = destination
            action["label"] = f"探索{destination}实拍"
    if provider == "local":
        if astro_out:
            _record_tool("天文推算")
        if spots_out:
            _record_tool("附近打卡地")

    return {
        "reply": reply_text,
        "provider": provider,
        "context_summary": updated_summary,
        "compressed": compressed,
        "refused_off_topic": refused_off_topic,
        "actions": actions,
        "nearby_spots": [] if refused_off_topic else spots_out,
        "astronomy": None if refused_off_topic else astro_out,
        "need_client_tool": "",
        "tool_reason": "",
        "tools_used": [] if refused_off_topic else tools_used,
    }
