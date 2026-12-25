"""Pydantic 请求/响应模型 (v3) — 与安卓端 ApiService.kt 严格一致"""
from pydantic import BaseModel, Field


# ==================== 请求体 ====================

# bcrypt 只取前 72 字节，超过会抛 ValueError。这里在 schema 层就挡掉（422），
# 不让它变成 500。
PASSWORD_MAX = 72


class RegisterRequest(BaseModel):
    username: str
    email: str
    password: str = Field(max_length=PASSWORD_MAX)
    phone: str = ""


class LoginRequest(BaseModel):
    email: str
    password: str = Field(max_length=PASSWORD_MAX)


class PasswordRequest(BaseModel):
    oldPassword: str = Field(max_length=PASSWORD_MAX)
    newPassword: str = Field(max_length=PASSWORD_MAX)


class ProfileUpdate(BaseModel):
    username: str = ""
    bio: str = ""
    location: str = ""
    email: str = ""
    phone: str = ""
    avatar_url: str = ""


class CommentRequest(BaseModel):
    content: str


class PostCreateRequest(BaseModel):
    """发布作品。

    image_urls 是 1~9 张图的服务端地址（/api/upload 的返回值），按顺序入库。
    image_url / thumbnail_url 只为旧客户端保留：只传 image_url 时等同于单图发布。
    """

    image_urls: list[str] = []
    image_url: str = ""
    thumbnail_url: str = ""
    processed_url: str = ""
    ai_caption: str = ""
    ai_enhanced: bool = False
    location_name: str = ""
    description: str = ""
    latitude: float = 0.0
    longitude: float = 0.0
    aperture: str = ""
    shutter_speed: str = ""
    iso: int = 100
    focal_length: str = ""
    style: str = ""
    grad_r: int = 58
    grad_g: int = 58
    grad_b: int = 58
    sun_x: float = 0.5
    sun_y: float = 0.3
    pixel_width: int = 0
    pixel_height: int = 0
    ev_value: str = ""
    gps_altitude: float = 0.0
    gps_accuracy: float = 0.0
    ai_process_ids: list[int] = Field(default_factory=list)


class PostUpdateRequest(BaseModel):
    """编辑作品 —— 全部可选。

    用 Optional 区分"没传"和"传了 0/空串"，
    修掉旧版 `latitude != 0.0` 导致永远无法清除定位的问题。
    """

    location_name: str | None = None
    description: str | None = None
    latitude: float | None = None
    longitude: float | None = None
    style: str | None = None
    aperture: str | None = None
    shutter_speed: str | None = None
    iso: int | None = None
    focal_length: str | None = None
    ai_caption: str | None = None


class AiChatHistoryItem(BaseModel):
    role: str = "user"  # user / assistant
    content: str = ""


class AiChatRequest(BaseModel):
    message: str
    image_url: str = ""
    # 可选：把端侧分析结果一起带上来，让 LLM 的规划更准
    image_stats: dict | None = None
    # Dot 单窗连续对话：近期消息与自动压缩后的早期上下文摘要
    history: list[AiChatHistoryItem] = Field(default_factory=list)
    context_summary: str = ""
    # 可选：用户当前位置与本地日期，用于附近打卡地分析与日落/天象推算
    latitude: float | None = None
    longitude: float | None = None
    location_name: str = ""
    local_date: str = ""
    # 端云协同工具调用状态：由 Agent 触发定位工具后，端侧回传结果时置 True
    location_attempted: bool = False
    location_error: str = ""


class AiEnhanceRequest(BaseModel):
    image_url: str
    enhance_type: str = "enhance"  # enhance/upscale/colorize/style
    style: str = ""


class AiCaptionRequest(BaseModel):
    image_url: str
    location_name: str = ""
    style: str = ""
    tone: str = ""  # minimal / poetic / documentary / technical
    seed: int = 0
    count: int = Field(3, ge=1, le=5)


class AiPlanRequest(BaseModel):
    """Agent 规划请求：上传端侧分析结果，返回结构化处理计划。"""

    image_url: str = ""
    intent: str = ""
    stats: dict | None = None
    scene: str = ""
    allowed_tools: list[str] | None = None


class AiAgentRunReportRequest(BaseModel):
    """端侧 Agent 流水线执行轨迹回传（写入 ai_process_records 审计表）。"""

    run_id: str = ""
    planner_source: str = "rule"
    input_url: str = ""
    output_url: str = ""
    post_id: int | None = None
    status: str = "success"  # success / failed / rolled_back
    error_msg: str = ""
    duration_ms: int = 0
    quality_before: int = 0
    quality_after: int = 0
    reflected: bool = False
    steps: list[dict] = Field(default_factory=list)


# ==================== 响应体 ====================

class UserData(BaseModel):
    id: int = 0
    account_id: str = ""
    username: str = ""
    email: str = ""
    phone: str = ""
    bio: str = ""
    location: str = ""
    avatar_url: str = ""


class AuthResponse(BaseModel):
    token: str
    user: UserData


class MessageResponse(BaseModel):
    message: str = ""
    error: str = ""


class PostItem(BaseModel):
    id: int = 0
    user_id: int = 0
    num: int = 0
    username: str = ""
    avatar_url: str = ""
    image_url: str = ""
    thumbnail_url: str = ""
    processed_url: str = ""
    # 多图（1~9 张），按顺序返回；image_url 始终等于第一张
    images: list[str] = []
    location_name: str = ""
    latitude: float = 0.0
    longitude: float = 0.0
    description: str = ""
    ai_caption: str = ""
    aperture: str = ""
    shutter_speed: str = ""
    iso: int = 100
    focal_length: str = ""
    style: str = ""
    grad_r: int = 58
    grad_g: int = 58
    grad_b: int = 58
    sun_x: float = 0.5
    sun_y: float = 0.3
    like_count: int = 0
    comment_count: int = 0
    favorite_count: int = 0
    liked: bool = False
    favorited: bool = False
    followed: bool = False  # 当前登录用户是否已关注作者（旧版缺失，导致关注按钮永远显示"关注"）
    ai_enhanced: bool = False
    view_count: int = 0
    pixel_width: int = 0
    pixel_height: int = 0
    ev_value: str = ""
    gps_altitude: float = 0.0
    gps_accuracy: float = 0.0
    ai_process_ids: list[int] = Field(default_factory=list)
    # 审核状态：pending / approved / rejected；review_note 是结论说明（作者可见）
    status: str = "approved"
    review_note: str = ""
    created_at: str = ""


class ReviewRequest(BaseModel):
    """人工复核请求体"""
    status: str = "approved"
    note: str = ""


class ReviewResponse(BaseModel):
    id: int = 0
    status: str = ""
    review_note: str = ""
    reviewed_at: str = ""


class CommentItem(BaseModel):
    id: int = 0
    user_id: int = 0
    username: str = ""
    avatar_url: str = ""
    content: str = ""
    created_at: str = ""


class FollowUser(BaseModel):
    id: int = 0
    account_id: str = ""
    username: str = ""
    avatar_url: str = ""


class UserStats(BaseModel):
    posts: int = 0
    totalLikes: int = 0
    favorites: int = 0
    followers: int = 0
    following: int = 0


class PublicUserOverview(BaseModel):
    """他人主页头部数据。"""

    user: UserData = UserData()
    stats: UserStats = UserStats()
    followed: bool = False
    isSelf: bool = False


class LikeResponse(BaseModel):
    liked: bool = False
    like_count: int = 0


class FavoriteResponse(BaseModel):
    favorited: bool = False
    favorite_count: int = 0


class FollowResponse(BaseModel):
    followed: bool = False


class AiChatAction(BaseModel):
    """对话回复附带的端内快捷跳转动作（如直达设置页、相机页、切换到任务模式、搜索地点）。"""

    type: str = "navigate"  # navigate / switch_mode / search_place
    target: str = ""        # settings / camera / create_post / photo_editor / gallery / my_photos / my_favorites / user_info / search / ai_task
    label: str = ""
    subtitle: str = ""
    extra: str = ""


class AiNearbySpot(BaseModel):
    """附近打卡地推荐条目。"""

    name: str = ""
    post_id: int | None = None
    distance_km: float | None = None
    post_count: int = 0
    styles: list[str] = Field(default_factory=list)
    tip: str = ""


class AiAstronomyBrief(BaseModel):
    """当日日出日落 / 黄金时刻 / 月相与近期天象简报。"""

    date: str = ""
    city: str = ""
    sunrise: str = ""
    sunset: str = ""
    golden_hour: str = ""
    blue_hour: str = ""
    sunset_azimuth: str = ""
    moon_phase: str = ""
    upcoming_events: list[str] = Field(default_factory=list)


class AiChatResponse(BaseModel):
    reply: str = ""
    provider: str = "local"
    context_summary: str = ""
    compressed: bool = False
    refused_off_topic: bool = False
    actions: list[AiChatAction] = Field(default_factory=list)
    nearby_spots: list[AiNearbySpot] = Field(default_factory=list)
    astronomy: AiAstronomyBrief | None = None
    # 端云协同 Agent 工具调用协议：非空时表示 Agent 请求客户端执行对应工具（如 get_user_location）并回传结果
    need_client_tool: str = ""
    tool_reason: str = ""
    tools_used: list[str] = Field(default_factory=list)


class AiEnhanceResponse(BaseModel):
    output_url: str = ""
    process_id: int = 0
    provider: str = "local"
    # 处理说明，供 Agent 时间线展示"做了什么"
    notes: list[str] = Field(default_factory=list)


class AiCaptionResponse(BaseModel):
    caption: str = ""
    candidates: list[str] = Field(default_factory=list)
    provider: str = "local"


class AiPlanResponse(BaseModel):
    steps: list[dict] = Field(default_factory=list)
    expected: str = ""
    provider: str = "local"


class AiRecommendFilterRequest(BaseModel):
    """缩略图自动滤镜筛选请求：传轻量缩略图给 DeepSeek / 视觉大模型选最佳滤镜与微调提示词。"""

    image_b64: str = ""
    stats: dict = Field(default_factory=dict)
    candidates: list[dict] = Field(default_factory=list)
    intent: str = ""


class AiRecommendFilterResponse(BaseModel):
    look_id: str = "S14"
    look_label: str = "清透日光"
    reason: str = ""
    tweak_prompt: str = ""
    provider: str = "local"


class MapPostResponse(BaseModel):
    id: int = 0
    latitude: float = 0.0
    longitude: float = 0.0
    location_name: str = ""
    username: str = ""
    thumbnail_url: str = ""
    description: str = ""
    like_count: int = 0

# ==================== 现场教练 / 美学评分（P3） ====================

class CoachFeatures(BaseModel):
    """相机端算好的量化特征。全给默认值，缺字段也不会 422。"""
    subject_x: float = 0.5
    subject_y: float = 0.5
    tilt_degrees: float = 0.0
    score: int = 0
    coverage: float = 0.0
    edge_cut: float = 0.0
    balance: float = 0.0
    rules: dict[str, int] = Field(default_factory=dict)


class CoachRequest(BaseModel):
    features: CoachFeatures = Field(default_factory=CoachFeatures)
    mode: str = "compose"          # compose | pose
    scene: str = ""
    pose_deltas: dict[str, float] = Field(default_factory=dict)  # 关节 → 与模板的角度差


class CoachResponse(BaseModel):
    tips: list[str] = Field(default_factory=list)
    style: str = ""
    confidence: float = 0.0
    provider: str = "local"
    cached: bool = False
    duration_ms: int = 0


class AestheticRequest(BaseModel):
    image_url: str = ""
    features: CoachFeatures = Field(default_factory=CoachFeatures)


class AestheticResponse(BaseModel):
    score: int = 0
    tips: list[str] = Field(default_factory=list)
    style: str = ""
    provider: str = "local"
    cached: bool = False
    duration_ms: int = 0


# ==================== 生图 / 修图（AgentPlan · Seedream 5.0）====================

class AiGenerateRequest(BaseModel):
    """生图：只给提示词。"""

    prompt: str = Field(..., min_length=1, max_length=2000)
    model: str = "auto"  # auto / flash / pro / 完整模型 ID
    size: str = "2k"  # 2k / 1.5k / 1024x1024 等，按模型 limits 校验
    watermark: bool = False
    output_format: str = "jpeg"  # jpeg / png


class AiEditRequest(BaseModel):
    """修图：以已有上传图为参考图，传图即图生图。"""

    image_url: str = Field(..., min_length=1)
    prompt: str = Field(..., min_length=1, max_length=2000)
    model: str = "auto"
    size: str = "2k"
    watermark: bool = False
    output_format: str = "jpeg"
    background: str | None = None  # opaque / transparent
    layer_decomposition: bool | None = None  # 图层拆分
    extra_reference_urls: list[str] = Field(default_factory=list)  # 额外参考图，最多合计 10 张
    optimize_prompt_mode: str | None = None  # standard / fast（fast 仅 Pro）


class AiImageResult(BaseModel):
    """生图 / 修图统一返回。"""

    output_url: str = ""
    thumbnail_url: str = ""
    width: int = 0
    height: int = 0
    process_id: int = 0
    provider: str = ""
    model: str = ""
    duration_ms: int = 0
    usage: dict = Field(default_factory=dict)
    reference_count: int = 0


class AgentEditRequest(BaseModel):
    """自然语言编辑：一句话说清要改什么。"""

    image_url: str = Field(..., min_length=1)
    instruction: str = Field(..., min_length=1, max_length=1000)
    model: str = "auto"
    # auto: 兼容旧行为（调色走本地 LUT）；jimeng: 任务模式一律生成优化提示词交由即梦处理
    engine: str = "auto"


class AgentEditResponse(BaseModel):
    """自然语言编辑结果，含规划过程与画风检测结果。"""

    action: str = ""  # grade / erase / add / recolor
    reply: str = ""
    plan: dict = Field(default_factory=dict)
    output_url: str = ""
    thumbnail_url: str = ""
    width: int = 0
    height: int = 0
    process_id: int = 0
    provider: str = ""
    model: str = ""
    duration_ms: int = 0
    notes: list[str] = Field(default_factory=list)
    style_check: dict = Field(default_factory=dict)
    retried: bool = False

# ==================== 多帧超分（连拍融合 + 学习型放大）====================

class AiSuperResRequest(BaseModel):
    """连拍多帧 → 高像素图。

    两条链路：
      · 鲁棒融合：亚像素配准 + 中值加权的多帧融合（降噪、抗轻微运动）
      · 学习型放大：ESPCN/FSRCNN/EDSR 把融合结果放大 2 倍

    注意这是"感知清晰度"方案，不是真实光学分辨率。
    """

    image_urls: list[str] = Field(..., min_length=1, max_length=12)
    model: str = "espcn"          # espcn / fsrcnn / edsr / none(只用经典放大)
    target_mp: int = Field(50, ge=8, le=400)   # 目标像素数（百万）：50 / 200
    robust: bool = True           # False 则退化为等权平均（仅静态场景）
    sharpen: float = Field(0.0, ge=0.0, le=2.0)   # 融合后的 USM 强度
    quality: int = Field(92, ge=60, le=100)
    exact_target_mp: bool = False # True 时按 target_mp 精确计算目标分辨率（适用于单帧即梦 4.7MP→50/200MP）
    skip_polish: bool = False     # True 时跳过后端二次即梦精修（调用方已做过即梦滤镜精修）


class AiSuperResResult(BaseModel):
    output_url: str = ""
    thumbnail_url: str = ""
    width: int = 0
    height: int = 0
    megapixels: float = 0.0
    frames: int = 0
    model: str = ""
    robust: bool = True
    scale: float = 0.0
    shifts: list[list[float]] = Field(default_factory=list)
    base_width: int = 0
    base_height: int = 0
    elapsed_ms: int = 0
    process_id: int = 0


class AiSuperResJobStatus(BaseModel):
    """50MP/200MP 异步超分任务状态（支持阶段进度轮询与背压排队）。"""

    job_id: str
    status: str = "queued"   # queued / running / done / failed
    stage: str = "queued"    # queued / loading / fusing / upscaling / saving / done / failed
    progress: int = 0        # 0..100
    message: str = ""
    result: AiSuperResResult | None = None
    error: str = ""


class AiNightRawResult(BaseModel):
    """端云协同 16-bit 线性 RAW 夜景 / HDR 增强结果。"""

    output_url: str = ""
    thumbnail_url: str = ""
    width: int = 0
    height: int = 0
    bit_depth: int = 16
    frames_merged: int = 1
    ev_stops: list[float] = Field(default_factory=list)
    dynamic_range_stops: float = 0.0
    duration_ms: int = 0
    process_id: int = 0
    provider: str = ""
    algo_version: str = "v2"
    metrics: dict = Field(default_factory=dict)
    notes: list[str] = Field(default_factory=list)


# ==================== 搜索 ====================

class SearchSuggestItem(BaseModel):
    """一条搜索联想：类型 + 文本 + 关联作品数。"""

    type: str = "keyword"   # style / place / user / keyword
    text: str = ""
    count: int = 0


class SearchSuggestResponse(BaseModel):
    query: str = ""
    items: list[SearchSuggestItem] = Field(default_factory=list)
    """与当前关键词相关的搜索（例如搜"日系"时给出常出现的地点）"""
    related: list[SearchSuggestItem] = Field(default_factory=list)


class SearchUserItem(BaseModel):
    id: int
    username: str = ""
    account_id: str = ""
    avatar_url: str = ""
    bio: str = ""
    post_count: int = 0


class SearchPlaceItem(BaseModel):
    name: str = ""
    post_count: int = 0
    # "city" = 城市聚合项（优先展示）；"place" = 包含关键词的具体地名
    kind: str = "place"
    city: str = ""
    province: str = ""
