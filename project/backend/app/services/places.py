"""中国城市识别与地区归属解析服务。

职责：
    1. 从 `Post.location_name` 中准确提取归属城市（如 `江苏省泰州市海陵区...南京师范大学泰州学院` → `泰州市`，
       不会误识别后面大学/路名里夹带的 `南京`）；
    2. 当 `location_name` 只是景点名（如 `紫金山`）且带 GPS 坐标时，在紧半径（45 km）内做城市归属兜底；
    3. 为 `/api/search/places`、`/api/search/suggest` 与 `/api/posts/search` 提供统一的城市匹配、排序与去重规则：
       搜索地区时优先给出对应城市，下方再出现包含关键词的具体地名。
"""
from __future__ import annotations

import math
import re
from dataclasses import dataclass


@dataclass(frozen=True)
class CityInfo:
    name: str              # 规范展示名，如 "泰州市" / "北京市" / "西双版纳"
    short: str             # 去后缀简称，如 "泰州" / "北京" / "西双版纳"
    province: str          # 所属省份/直辖市/自治区，如 "江苏省" / "直辖市"
    aliases: tuple[str, ...] = ()
    lat: float | None = None
    lng: float | None = None


# (province, cities) — 覆盖全国主要地级市、直辖市、自治州、地区、盟与港澳台主要城市。
# 条目顺序同时作为无作品候选城市同优先级时的自然排序依据（直辖市/省会/重点城市在前）。
_PROVINCE_CITIES: tuple[tuple[str, tuple[str, ...]], ...] = (
    ("直辖市", ("北京市", "上海市", "天津市", "重庆市")),
    ("特别行政区", ("香港", "澳门")),
    ("江苏省", (
        "南京市", "苏州市", "无锡市", "常州市", "南通市", "泰州市",
        "扬州市", "镇江市", "徐州市", "盐城市", "淮安市", "连云港市", "宿迁市",
    )),
    ("浙江省", (
        "杭州市", "宁波市", "温州市", "嘉兴市", "湖州市", "绍兴市",
        "金华市", "衢州市", "舟山市", "台州市", "丽水市",
    )),
    ("广东省", (
        "广州市", "深圳市", "珠海市", "佛山市", "东莞市", "中山市",
        "惠州市", "江门市", "肇庆市", "汕头市", "韶关市", "湛江市",
        "茂名市", "梅州市", "汕尾市", "河源市", "阳江市", "清远市",
        "潮州市", "揭阳市", "云浮市",
    )),
    ("四川省", (
        "成都市", "绵阳市", "自贡市", "攀枝花市", "泸州市", "德阳市",
        "广元市", "遂宁市", "内江市", "乐山市", "南充市", "眉山市",
        "宜宾市", "广安市", "达州市", "雅安市", "巴中市", "资阳市",
        "阿坝藏族羌族自治州", "甘孜藏族自治州", "凉山彝族自治州",
    )),
    ("云南省", (
        "昆明市", "丽江市", "大理白族自治州", "西双版纳傣族自治州",
        "曲靖市", "玉溪市", "保山市", "昭通市", "普洱市", "临沧市",
        "楚雄彝族自治州", "红河哈尼族彝族自治州", "文山壮族苗族自治州",
        "德宏傣族景颇族自治州", "怒江傈僳族自治州", "迪庆藏族自治州",
    )),
    ("安徽省", (
        "合肥市", "黄山市", "芜湖市", "蚌埠市", "淮南市", "马鞍山市",
        "淮北市", "铜陵市", "安庆市", "滁州市", "阜阳市", "宿州市",
        "六安市", "亳州市", "池州市", "宣城市",
    )),
    ("福建省", (
        "福州市", "厦门市", "泉州市", "莆田市", "三明市", "漳州市",
        "南平市", "龙岩市", "宁德市",
    )),
    ("山东省", (
        "济南市", "青岛市", "烟台市", "威海市", "淄博市", "枣庄市",
        "东营市", "潍坊市", "济宁市", "泰安市", "日照市", "临沂市",
        "德州市", "聊城市", "滨州市", "菏泽市",
    )),
    ("湖北省", (
        "武汉市", "宜昌市", "襄阳市", "黄石市", "十堰市", "荆州市",
        "荆门市", "鄂州市", "孝感市", "黄冈市", "咸宁市", "随州市",
        "恩施土家族苗族自治州",
    )),
    ("湖南省", (
        "长沙市", "张家界市", "株洲市", "湘潭市", "衡阳市", "邵阳市",
        "岳阳市", "常德市", "益阳市", "郴州市", "永州市", "怀化市",
        "娄底市", "湘西土家族苗族自治州",
    )),
    ("陕西省", (
        "西安市", "宝鸡市", "咸阳市", "铜川市", "渭南市", "延安市",
        "汉中市", "榆林市", "安康市", "商洛市",
    )),
    ("河南省", (
        "郑州市", "洛阳市", "开封市", "平顶山市", "安阳市", "鹤壁市",
        "新乡市", "焦作市", "濮阳市", "许昌市", "漯河市", "三门峡市",
        "南阳市", "商丘市", "信阳市", "周口市", "驻马店市",
    )),
    ("河北省", (
        "石家庄市", "唐山市", "秦皇岛市", "邯郸市", "邢台市", "保定市",
        "张家口市", "承德市", "沧州市", "廊坊市", "衡水市",
    )),
    ("江西省", (
        "南昌市", "景德镇市", "九江市", "上饶市", "萍乡市", "新余市",
        "鹰潭市", "赣州市", "吉安市", "宜春市", "抚州市",
    )),
    ("山西省", (
        "太原市", "大同市", "阳泉市", "长治市", "晋城市", "朔州市",
        "晋中市", "运城市", "忻州市", "临汾市", "吕梁市",
    )),
    ("辽宁省", (
        "沈阳市", "大连市", "鞍山市", "抚顺市", "本溪市", "丹东市",
        "锦州市", "营口市", "阜新市", "辽阳市", "盘锦市", "铁岭市",
        "朝阳市", "葫芦岛市",
    )),
    ("吉林省", (
        "长春市", "吉林市", "四平市", "辽源市", "通化市", "白山市",
        "松原市", "白城市", "延边朝鲜族自治州",
    )),
    ("黑龙江省", (
        "哈尔滨市", "齐齐哈尔市", "牡丹江市", "佳木斯市", "大庆市",
        "鸡西市", "鹤岗市", "双鸭山市", "伊春市", "七台河市",
        "黑河市", "绥化市", "大兴安岭地区",
    )),
    ("广西壮族自治区", (
        "南宁市", "桂林市", "柳州市", "北海市", "梧州市", "防城港市",
        "钦州市", "贵港市", "玉林市", "百色市", "贺州市", "河池市",
        "来宾市", "崇左市",
    )),
    ("海南省", ("海口市", "三亚市", "三沙市", "儋州市")),
    ("贵州省", (
        "贵阳市", "遵义市", "六盘水市", "安顺市", "毕节市", "铜仁市",
        "黔西南布依族苗族自治州", "黔东南苗族侗族自治州", "黔南布依族苗族自治州",
    )),
    ("甘肃省", (
        "兰州市", "酒泉市", "张掖市", "嘉峪关市", "金昌市", "白银市",
        "天水市", "武威市", "平凉市", "庆阳市", "定西市", "陇南市",
        "临夏回族自治州", "甘南藏族自治州",
    )),
    ("青海省", (
        "西宁市", "海东市", "海北藏族自治州", "黄南藏族自治州",
        "海南藏族自治州", "果洛藏族自治州", "玉树藏族自治州",
        "海西蒙古族藏族自治州",
    )),
    ("内蒙古自治区", (
        "呼和浩特市", "包头市", "呼伦贝尔市", "鄂尔多斯市", "赤峰市",
        "通辽市", "乌海市", "巴彦淖尔市", "乌兰察布市",
        "兴安盟", "锡林郭勒盟", "阿拉善盟",
    )),
    ("西藏自治区", (
        "拉萨市", "林芝市", "日喀则市", "昌都市", "山南市", "那曲市", "阿里地区",
    )),
    ("宁夏回族自治区", ("银川市", "石嘴山市", "吴忠市", "固原市", "中卫市")),
    ("新疆维吾尔自治区", (
        "乌鲁木齐市", "克拉玛依市", "吐鲁番市", "哈密市",
        "伊犁哈萨克自治州", "喀什地区", "阿勒泰地区", "阿克苏地区",
        "昌吉回族自治州", "博尔塔拉蒙古自治州", "巴音郭楞蒙古自治州",
        "克孜勒苏柯尔克孜自治州", "和田地区", "塔城地区",
    )),
    ("台湾省", ("台北市", "新北市", "台中市", "台南市", "高雄市", "桃园市", "花莲县")),
)

# 自治州/地区/盟的常用简称（展示更自然，同时全称也作为别名被识别）
_AUTONOMOUS_SHORT: dict[str, str] = {
    "西双版纳傣族自治州": "西双版纳",
    "大理白族自治州": "大理",
    "阿坝藏族羌族自治州": "阿坝",
    "甘孜藏族自治州": "甘孜",
    "凉山彝族自治州": "凉山",
    "楚雄彝族自治州": "楚雄",
    "红河哈尼族彝族自治州": "红河",
    "文山壮族苗族自治州": "文山",
    "德宏傣族景颇族自治州": "德宏",
    "怒江傈僳族自治州": "怒江",
    "迪庆藏族自治州": "迪庆",
    "恩施土家族苗族自治州": "恩施",
    "湘西土家族苗族自治州": "湘西",
    "延边朝鲜族自治州": "延边",
    "黔西南布依族苗族自治州": "黔西南",
    "黔东南苗族侗族自治州": "黔东南",
    "黔南布依族苗族自治州": "黔南",
    "临夏回族自治州": "临夏",
    "甘南藏族自治州": "甘南",
    "海北藏族自治州": "海北",
    "黄南藏族自治州": "黄南",
    "海南藏族自治州": "海南州",
    "果洛藏族自治州": "果洛",
    "玉树藏族自治州": "玉树",
    "海西蒙古族藏族自治州": "海西",
    "伊犁哈萨克自治州": "伊犁",
    "昌吉回族自治州": "昌吉",
    "博尔塔拉蒙古自治州": "博尔塔拉",
    "巴音郭楞蒙古自治州": "巴音郭楞",
    "克孜勒苏柯尔克孜自治州": "克孜勒苏",
    "喀什地区": "喀什",
    "阿勒泰地区": "阿勒泰",
    "阿克苏地区": "阿克苏",
    "和田地区": "和田",
    "塔城地区": "塔城",
    "大兴安岭地区": "大兴安岭",
    "阿里地区": "阿里",
    "兴安盟": "兴安盟",
    "锡林郭勒盟": "锡林郭勒",
    "阿拉善盟": "阿拉善",
}

# 主要城市中心点坐标（用于 location_name 仅填了景点名如"紫金山"时的紧半径 GPS 归属兜底）
_CITY_COORDS: dict[str, tuple[float, float]] = {
    "北京市": (39.9042, 116.4074),
    "上海市": (31.2304, 121.4737),
    "天津市": (39.0842, 117.2009),
    "重庆市": (29.5630, 106.5516),
    "香港": (22.3193, 114.1694),
    "澳门": (22.1987, 113.5439),
    "南京市": (32.0603, 118.7969),
    "苏州市": (31.2990, 120.5853),
    "无锡市": (31.4912, 120.3119),
    "常州市": (31.8112, 119.9741),
    "南通市": (31.9802, 120.8943),
    "泰州市": (32.4558, 119.9231),
    "扬州市": (32.3942, 119.4129),
    "镇江市": (32.1878, 119.4258),
    "徐州市": (34.2058, 117.2841),
    "盐城市": (33.3474, 120.1636),
    "淮安市": (33.6104, 119.0153),
    "连云港市": (34.5967, 119.2216),
    "宿迁市": (33.9632, 118.2755),
    "杭州市": (30.2741, 120.1551),
    "宁波市": (29.8683, 121.5440),
    "温州市": (27.9938, 120.6994),
    "嘉兴市": (30.7461, 120.7555),
    "湖州市": (30.8943, 120.0868),
    "绍兴市": (30.0297, 120.5803),
    "广州市": (23.1291, 113.2644),
    "深圳市": (22.5431, 114.0579),
    "珠海市": (22.2710, 113.5767),
    "佛山市": (23.0215, 113.1214),
    "东莞市": (23.0207, 113.7518),
    "成都市": (30.5728, 104.0668),
    "昆明市": (25.0389, 102.7183),
    "丽江市": (26.8550, 100.2277),
    "大理": (25.6065, 100.2676),
    "西双版纳": (22.0077, 100.7979),
    "合肥市": (31.8206, 117.2272),
    "黄山市": (29.7147, 118.3375),
    "福州市": (26.0745, 119.2965),
    "厦门市": (24.4798, 118.0894),
    "泉州市": (24.8741, 118.6757),
    "济南市": (36.6512, 117.1201),
    "青岛市": (36.0671, 120.3826),
    "烟台市": (37.4638, 121.4479),
    "威海市": (37.5131, 122.1204),
    "武汉市": (30.5928, 114.3055),
    "长沙市": (28.2282, 112.9388),
    "张家界市": (29.1171, 110.4792),
    "西安市": (34.3416, 108.9398),
    "郑州市": (34.7466, 113.6253),
    "洛阳市": (34.6197, 112.4540),
    "石家庄市": (38.0428, 114.5149),
    "秦皇岛市": (39.9354, 119.6005),
    "南昌市": (28.6820, 115.8579),
    "太原市": (37.8706, 112.5489),
    "沈阳市": (41.8057, 123.4315),
    "大连市": (38.9140, 121.6147),
    "长春市": (43.8171, 125.3235),
    "哈尔滨市": (45.8038, 126.5350),
    "南宁市": (22.8170, 108.3665),
    "桂林市": (25.2736, 110.2902),
    "海口市": (20.0440, 110.1999),
    "三亚市": (18.2528, 109.5119),
    "贵阳市": (26.6470, 106.6302),
    "兰州市": (36.0611, 103.8343),
    "西宁市": (36.6171, 101.7782),
    "呼和浩特市": (40.8426, 111.7492),
    "拉萨市": (29.6525, 91.1721),
    "银川市": (38.4872, 106.2309),
    "乌鲁木齐市": (43.8256, 87.6168),
    "台北市": (25.0330, 121.5654),
}

# 裸城市简称后面紧跟这些词时，通常表示路名/学校/建筑（如"南京路""南京师范大学""北京大厦"），
# 而不是"位于该城市"。有"省/市"前缀时不受此限制。
_NON_CITY_FOLLOWERS = (
    "路", "街", "大道", "大街", "中路", "东路", "西路", "南路", "北路", "巷", "胡同", "弄",
    "大学", "学院", "师范", "中学", "小学", "学校", "附中", "医院",
    "大厦", "广场", "酒店", "宾馆", "饭店", "餐厅", "菜馆", "烤鸭", "小吃",
    "小区", "花园", "公寓", "村", "桥", "站", "地铁", "公交",
)

_FAKE_CITY_NAMES = frozenset({
    "城市", "都市", "超市", "夜市", "早市", "菜市", "街市", "集市", "花市",
    "古市", "楼市", "股市", "全市", "本市", "外市", "老市", "新市", "闹市",
})

_PROVINCE_PREFIX_RE = re.compile(
    r"^(?:中国)?"
    r"(?:"
    r"内蒙古自治区|广西壮族自治区|西藏自治区|宁夏回族自治区|新疆维吾尔自治区|"
    r"[\u4e00-\u9fff]{2,3}省|"
    r"香港特别行政区|澳门特别行政区"
    r")"
)
_EXPLICIT_CITY_RE = re.compile(r"^([\u4e00-\u9fff]{2,5}市)")


def _build_catalog() -> tuple[
    list[CityInfo],
    dict[str, CityInfo],
    dict[str, CityInfo],
    list[tuple[str, CityInfo, bool]],
]:
    catalog: list[CityInfo] = []
    by_name: dict[str, CityInfo] = {}
    lookup: dict[str, CityInfo] = {}
    # (token, info, is_explicit_form) — 按 token 长度倒序，供前缀匹配
    prefix_entries: list[tuple[str, CityInfo, bool]] = []

    for province, raw_cities in _PROVINCE_CITIES:
        for raw in raw_cities:
            if raw in _AUTONOMOUS_SHORT:
                display = _AUTONOMOUS_SHORT[raw]
                short = display
                aliases = (raw,)
            elif raw in ("香港", "澳门"):
                display = raw
                short = raw
                aliases = (f"{raw}特别行政区",)
            elif raw.endswith("市"):
                display = raw
                short = raw[:-1]
                aliases = ()
            else:
                display = raw
                short = raw
                aliases = ()

            coords = _CITY_COORDS.get(display) or _CITY_COORDS.get(raw)
            info = CityInfo(
                name=display,
                short=short,
                province=province,
                aliases=aliases,
                lat=coords[0] if coords else None,
                lng=coords[1] if coords else None,
            )
            catalog.append(info)
            by_name[display] = info

            # 注册所有精确查询键（规范名、简称、全称别名）
            for key, explicit in (
                (display, display.endswith("市") or display in ("香港", "澳门")),
                (short, False),
                *((a, True) for a in aliases),
            ):
                if key and key not in lookup:
                    lookup[key] = info
                if key:
                    prefix_entries.append((key, info, explicit))

    # 长的优先，避免短前缀抢先命中
    prefix_entries.sort(key=lambda item: (-len(item[0]), not item[2]))
    return catalog, by_name, lookup, prefix_entries


CITY_CATALOG, CITY_BY_NAME, _CITY_LOOKUP, _PREFIX_ENTRIES = _build_catalog()
CITY_ORDER: dict[str, int] = {info.name: idx for idx, info in enumerate(CITY_CATALOG)}
_COORDS_CITIES: list[CityInfo] = [c for c in CITY_CATALOG if c.lat is not None and c.lng is not None]


def _province_short(province: str) -> str:
    for suffix in ("维吾尔自治区", "回族自治区", "壮族自治区", "自治区", "特别行政区", "省"):
        if province.endswith(suffix):
            return province[: -len(suffix)]
    return province


def normalize_city_name(text: str) -> str | None:
    """把精确的城市名/简称/别名归一化为规范展示名（如 "泰州" → "泰州市"）。"""
    cleaned = (text or "").strip()
    if not cleaned:
        return None
    if cleaned.startswith("中国"):
        cleaned = cleaned[2:].strip()
    info = _CITY_LOOKUP.get(cleaned)
    if info is not None:
        return info.name
    # 带省份前缀的纯城市串（如 "江苏省泰州市" / "江苏泰州"）
    m = _PROVINCE_PREFIX_RE.match(cleaned)
    if m:
        rest = cleaned[m.end():].strip()
        info = _CITY_LOOKUP.get(rest)
        if info is not None:
            return info.name
    return None


def city_province(city_name: str) -> str:
    info = CITY_BY_NAME.get(city_name)
    return info.province if info else ""


def city_short_name(city_name: str) -> str:
    info = CITY_BY_NAME.get(city_name)
    if info:
        return info.short
    if city_name.endswith("市") and len(city_name) >= 3:
        return city_name[:-1]
    return city_name


def extract_city_from_text(location_name: str) -> str | None:
    """从地点文本提取归属城市；无法确定时返回 None。

    关键保证：
      · "江苏省泰州市海陵区城东街道育才路69-14号南京师范大学泰州学院" → "泰州市"
      · "上海市黄浦区南京东路" → "上海市"
      · "南京路步行街" / "南京师范大学泰州学院" → None（路名/学校名不误判成南京市）
      · "上海" / "上海外滩" → "上海市"
      · "西双版纳" / "黄山" → "西双版纳" / "黄山市"
    """
    raw = (location_name or "").strip()
    if not raw:
        return None

    # 1. 先检查直辖市/特区是否直接在开头（如 "香港特别行政区尖沙咀" / "北京市朝阳区"）
    work = raw[2:].strip() if raw.startswith("中国") else raw
    had_province = False
    m = _PROVINCE_PREFIX_RE.match(work)
    if m:
        matched_prefix = m.group(0)
        if matched_prefix in ("香港特别行政区", "澳门特别行政区"):
            return matched_prefix[:2]
        rest = work[m.end():].strip()
        if rest:
            work = rest
            had_province = True

    # 2. 按词典从开头匹配（先完整行政名，再简称）
    for token, info, is_explicit in _PREFIX_ENTRIES:
        if not work.startswith(token):
            continue
        tail = work[len(token):]
        # 完整带后缀名（如 "泰州市"、"西双版纳傣族自治州"）或精确相等，直接命中
        if is_explicit or not tail or tail[0] in (" ", "·", "-", "/", ",", "，"):
            return info.name
        # 简称后面若紧跟路名/大学/建筑词且没有省份前缀，不把路名/校名当成城市
        if not had_province and any(tail.startswith(f) for f in _NON_CITY_FOLLOWERS):
            continue
        # 若简称后紧跟 "省"（如 "吉林省长春市" 里的 "吉林"），不是吉林市，跳过
        if tail.startswith("省"):
            continue
        return info.name

    # 3. 显式省份后的兜底（覆盖县级市，如 "江苏省昆山市..."）
    if had_province:
        cm = _EXPLICIT_CITY_RE.match(work)
        if cm:
            candidate = cm.group(1)
            if candidate not in _FAKE_CITY_NAMES:
                return candidate

    return None


def _haversine_km(lat1: float, lng1: float, lat2: float, lng2: float) -> float:
    r = 6371.0
    p1 = math.radians(lat1)
    p2 = math.radians(lat2)
    dp = math.radians(lat2 - lat1)
    dl = math.radians(lng2 - lng1)
    a = math.sin(dp / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(dl / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


def resolve_city_by_coords(
    latitude: float | None,
    longitude: float | None,
    max_km: float = 45.0,
) -> str | None:
    """紧半径坐标反查归属城市（默认 45 km，避免远处景区误挂到邻市）。"""
    if latitude is None or longitude is None:
        return None
    if latitude == 0.0 and longitude == 0.0:
        return None
    best_name: str | None = None
    best_dist = max_km
    for info in _COORDS_CITIES:
        dist = _haversine_km(latitude, longitude, info.lat, info.lng)  # type: ignore[arg-type]
        if dist <= best_dist:
            best_dist = dist
            best_name = info.name
    return best_name


def resolve_post_city(
    location_name: str | None,
    latitude: float | None = None,
    longitude: float | None = None,
) -> str | None:
    """解析一条作品的归属城市：优先看地点文本，无城市前缀时再用紧半径 GPS 兜底。"""
    text = (location_name or "").strip()
    if not text:
        return None
    city = extract_city_from_text(text)
    if city:
        return city
    return resolve_city_by_coords(latitude, longitude)


def match_city_rank(city_name: str, query: str) -> int | None:
    """判断城市是否匹配搜索词，返回优先级（越小越靠前）；不匹配返回 None。

    优先级：
      0 — 精确命中城市名/简称/别名（如搜 "泰州" / "泰州市" → 泰州市）
      1 — 城市名/简称前缀命中（如搜 "西双" → 西双版纳，"南" → 南京市）
      2 — 城市名/别名包含该词（如搜 "版纳" → 西双版纳）
      3 — 所属省份命中（如搜 "江苏" / "江苏省" → 江苏省内各市）
    """
    q = (query or "").strip()
    if not q:
        return None
    q_low = q.lower()
    q_core = q_low[:-1] if q_low.endswith("市") and len(q_low) >= 3 else q_low

    info = CITY_BY_NAME.get(city_name)
    names = [city_name.lower()]
    if info:
        names.append(info.short.lower())
        names.extend(a.lower() for a in info.aliases)
    else:
        names.append(city_short_name(city_name).lower())

    if q_low in names or q_core in names:
        return 0
    if any(n.startswith(q_low) or (len(q_core) >= 2 and n.startswith(q_core)) for n in names):
        return 1
    if any(q_low in n for n in names):
        return 2

    if info and info.province not in ("直辖市", "特别行政区"):
        prov = info.province.lower()
        prov_short = _province_short(info.province).lower()
        q_prov = _province_short(q).lower()
        if q_low == prov or q_low == prov_short or (len(q_prov) >= 2 and prov_short.startswith(q_prov)):
            return 3
    return None


def is_bare_city_label(place_name: str, city_name: str) -> bool:
    """判断地名是否只是城市本身（如 "上海" / "上海市" / "江苏省泰州市"），用于避免与顶部城市项重复。"""
    cleaned = (place_name or "").strip()
    if not cleaned or not city_name:
        return False
    norm = normalize_city_name(cleaned)
    return norm == city_name
