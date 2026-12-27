package com.example.mpfor200.server

import com.example.mpfor200.BuildConfig
import com.example.mpfor200.imaging.ImageIo
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.Interceptor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.*
import java.util.concurrent.TimeUnit

// ==================== 请求体 ====================

data class LoginRequest(val email: String, val password: String)

data class RegisterRequest(
    val username: String,
    val email: String,
    val password: String,
    val phone: String = ""
)

data class PasswordRequest(val oldPassword: String, val newPassword: String)

data class AiChatHistoryItem(
    val role: String = "user",
    val content: String = ""
)

data class AiChatRequest(
    val message: String,
    val image_url: String = "",
    val image_stats: Map<String, Any>? = null,
    val history: List<AiChatHistoryItem> = emptyList(),
    val context_summary: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val location_name: String = "",
    val local_date: String = "",
    val location_attempted: Boolean = false,
    val location_error: String = ""
)

data class AiChatAction(
    val type: String = "navigate",
    val target: String = "",
    val label: String = "",
    val subtitle: String = "",
    val extra: String = ""
)

data class AiNearbySpot(
    val name: String = "",
    val distance_km: Double? = null,
    val post_count: Int = 0,
    val styles: List<String> = emptyList(),
    val tip: String = "",
    val post_id: Int? = null
)

data class AiAstronomyBrief(
    val date: String = "",
    val city: String = "",
    val sunrise: String = "",
    val sunset: String = "",
    val golden_hour: String = "",
    val blue_hour: String = "",
    val sunset_azimuth: String = "",
    val moon_phase: String = "",
    val upcoming_events: List<String> = emptyList()
)

data class AiChatResponse(
    val reply: String = "",
    val provider: String = "local",
    val context_summary: String = "",
    val compressed: Boolean = false,
    val refused_off_topic: Boolean = false,
    val actions: List<AiChatAction> = emptyList(),
    val nearby_spots: List<AiNearbySpot> = emptyList(),
    val astronomy: AiAstronomyBrief? = null,
    val need_client_tool: String = "",
    val tool_reason: String = "",
    val tools_used: List<String> = emptyList()
)

data class AiCaptionRequest(
    val image_url: String,
    val location_name: String = "",
    val style: String = "",
    val tone: String = "",
    val seed: Int = 0,
    val count: Int = 3
)

data class AiCaptionResponse(
    val caption: String = "",
    val candidates: List<String> = emptyList(),
    val provider: String = "local"
)

data class AiPlanRequest(
    val image_url: String = "",
    val intent: String = "",
    val stats: Map<String, Any>? = null,
    val scene: String = "",
    val allowed_tools: List<String>? = null
)

data class AiPlanStep(
    val tool: String = "",
    val args: Map<String, Any>? = null,
    val reason: String = ""
)

data class AiPlanResponse(
    val steps: List<AiPlanStep> = emptyList(),
    val expected: String = "",
    val provider: String = "local"
)

data class AiFilterCandidateDto(
    val id: String,
    val label: String,
    val desc: String
)

data class AiRecommendFilterRequest(
    val image_b64: String = "",
    val stats: Map<String, Any> = emptyMap(),
    val candidates: List<AiFilterCandidateDto> = emptyList(),
    val intent: String = ""
)

data class AiRecommendFilterResponse(
    val look_id: String = "S14",
    val look_label: String = "清透日光",
    val reason: String = "",
    val tweak_prompt: String = "",
    val provider: String = "local"
)
/** 相机端算好的量化特征（与后端 CoachFeatures 一一对应） */
data class CoachFeatures(
    val subject_x: Float = 0.5f,
    val subject_y: Float = 0.5f,
    val tilt_degrees: Float = 0f,
    val score: Int = 0,
    val coverage: Float = 0f,
    val edge_cut: Float = 0f,
    val balance: Float = 0f,
    val rules: Map<String, Int> = emptyMap()
)

/** 多 agent 编排：一次请求换一个可直接驱动界面的取景方案 */
data class AgentComposeRequest(
    val image_b64: String = "",
    val features: CoachFeatures = CoachFeatures(),
    val scene: String = "",
    val client_crop: List<Float>? = null,
    val mode: String = "compose",
    val pose_deltas: Map<String, Float> = emptyMap(),
    /** balanced = 端上主导；cloud = 云端主导 */
    val prefer: String = "balanced",
    /** 用户点选的主体位置（归一化 x,y），有值时构图围绕它 */
    val subject_hint: List<Float>? = null,
    val pose_options: List<String> = emptyList()
)

data class AgentFraming(
    val crop: List<Float> = emptyList(),
    val zoom: Float = 1f,
    val source: String = "none",
    val reason: String = ""
)

data class AgentGround(val surface: String, val zone: List<Float>, val height: Float, val feet_y: Float? = null)
data class AgentPose(val name: String, val x: Float, val ground: AgentGround? = null)

data class AgentComposeResponse(
    val framing: AgentFraming? = null,
    val style: String = "",
    val tips: List<String> = emptyList(),
    val latency_ms: Int = 0,
    val provider: String = "local",
    val pose: AgentPose? = null
)

data class CoachRequest(
    val features: CoachFeatures = CoachFeatures(),
    val mode: String = "compose",
    val scene: String = "",
    val pose_deltas: Map<String, Float> = emptyMap()
)

data class CoachResponse(
    val tips: List<String> = emptyList(),
    val style: String = "",
    val confidence: Float = 0f,
    val provider: String = "local",
    val cached: Boolean = false,
    val duration_ms: Int = 0
)

data class AestheticRequest(
    val image_url: String = "",
    val features: CoachFeatures = CoachFeatures()
)

data class AestheticResponse(
    val score: Int = 0,
    val tips: List<String> = emptyList(),
    val style: String = "",
    val provider: String = "local",
    val cached: Boolean = false,
    val duration_ms: Int = 0
)


/** 上传接口返回值 */
data class UploadResult(
    val url: String = "",
    val thumbnail_url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val size_bytes: Long = 0
)

/** AI 处理审计记录（论文"可追溯流水线"的数据面） */
data class AiRecordItem(
    val id: Long = 0,
    val post_id: Long? = null,
    val process_type: String = "",
    val provider: String = "",
    val status: String = "",
    val error_msg: String = "",
    val duration_ms: Int = 0,
    val input_url: String = "",
    val output_url: String = "",
    val created_at: String = ""
)

/** 端侧 Agent 流水线执行轨迹回传请求 */
data class AiAgentRunReportRequest(
    val run_id: String = "",
    val planner_source: String = "rule",
    val input_url: String = "",
    val output_url: String = "",
    val post_id: Long? = null,
    val status: String = "success",
    val error_msg: String = "",
    val duration_ms: Int = 0,
    val quality_before: Int = 0,
    val quality_after: Int = 0,
    val reflected: Boolean = false,
    val steps: List<Map<String, Any>> = emptyList()
)

data class AiAgentRunReportResponse(
    val id: Long = 0,
    val status: String = ""
)

// ==================== 响应体 ====================

data class AuthResponse(val token: String, val user: UserData)

data class UserData(
    val id: Long = 0,
    val account_id: String = "",
    val username: String = "",
    val email: String = "",
    val phone: String = "",
    val bio: String = "",
    val location: String = "",
    val avatar_url: String = ""
)

data class MessageResponse(val message: String = "", val error: String = "")

// ==================== 搜索 ====================

data class SearchSuggestItem(
    /** style / place / user / keyword */
    val type: String = "keyword",
    val text: String = "",
    val count: Int = 0
)

data class SearchSuggestResponse(
    val query: String = "",
    val items: List<SearchSuggestItem> = emptyList(),
    /** 相关搜索：搜风格时给常见地点，搜地点时给常用风格 */
    val related: List<SearchSuggestItem> = emptyList()
)

data class SearchUserItem(
    val id: Long = 0,
    val username: String = "",
    val account_id: String = "",
    val avatar_url: String = "",
    val bio: String = "",
    val post_count: Int = 0
)

data class SearchPlaceItem(
    val name: String = "",
    val post_count: Int = 0,
    /** "city" = 对应城市（优先展示）；"place" = 包含关键词的具体地名 */
    val kind: String = "place",
    val city: String = "",
    val province: String = ""
)

data class LikeResponse(val liked: Boolean = false, val like_count: Int = 0)

data class FavoriteResponse(val favorited: Boolean = false, val favorite_count: Int = 0)

data class FollowResponse(val followed: Boolean = false)

data class PostItem(
    val id: Long = 0,
    val user_id: Long = 0,
    val num: Int = 0,
    val username: String = "",
    val avatar_url: String = "",
    val location_name: String = "",
    val description: String = "",
    val aperture: String = "",
    val shutter_speed: String = "",
    val iso: Int = 100,
    val focal_length: String = "",
    val style: String = "",
    val grad_r: Int = 58,
    val grad_g: Int = 58,
    val grad_b: Int = 58,
    val sun_x: Float = 0.5f,
    val sun_y: Float = 0.3f,
    val like_count: Int = 0,
    val comment_count: Int = 0,
    val favorite_count: Int = 0,
    val liked: Boolean = false,
    val favorited: Boolean = false,
    /** 当前登录用户是否已关注作者 —— v2 后端缺这个字段，导致按钮永远显示"关注" */
    val followed: Boolean = false,
    val created_at: String = "",
    val image_url: String = "",
    val thumbnail_url: String = "",
    val processed_url: String = "",
    /** 多图（1~9 张），image_url 是其中的第一张 */
    val images: List<String> = emptyList(),
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val ai_caption: String = "",
    val ai_enhanced: Boolean = false,
    val view_count: Int = 0,
    val pixel_width: Int = 0,
    val pixel_height: Int = 0,
    val ev_value: String = "",
    val gps_altitude: Double = 0.0,
    val gps_accuracy: Float = 0.0f,
    // 审核状态：pending / approved / rejected；review_note 是结论说明（作者可见）
    val status: String = "approved",
    val review_note: String = ""
)

data class CommentItem(
    val id: Long = 0,
    val user_id: Long = 0,
    val username: String = "",
    val avatar_url: String = "",
    val content: String = "",
    val created_at: String = ""
)

data class FollowUser(
    val id: Long = 0,
    val account_id: String = "",
    val username: String = "",
    val avatar_url: String = ""
)

data class UserStats(
    val posts: Int = 0,
    val totalLikes: Int = 0,
    val favorites: Int = 0,
    val followers: Int = 0,
    val following: Int = 0
)

/** 他人主页头部数据 */
data class PublicUserOverview(
    val user: UserData = UserData(),
    val stats: UserStats = UserStats(),
    val followed: Boolean = false,
    val isSelf: Boolean = false
)

data class CommentRequest(val content: String)

data class PostCreateRequest(
    /** 1~9 张图的 URL，按顺序入库；image_url 留空也可以，后端会用 image_urls[0] */
    val image_urls: List<String> = emptyList(),
    val image_url: String = "",
    val thumbnail_url: String = "",
    val processed_url: String = "",
    val ai_caption: String = "",
    val ai_enhanced: Boolean = false,
    val location_name: String = "",
    val description: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val aperture: String = "",
    val shutter_speed: String = "",
    val iso: Int = 100,
    val focal_length: String = "",
    val style: String = "",
    val grad_r: Int = 58,
    val grad_g: Int = 58,
    val grad_b: Int = 58,
    val sun_x: Float = 0.5f,
    val sun_y: Float = 0.3f,
    val pixel_width: Int = 0,
    val pixel_height: Int = 0,
    val ev_value: String = "",
    val gps_altitude: Double = 0.0,
    val gps_accuracy: Float = 0.0f
)

data class AiEnhanceRequest(
    val image_url: String,
    val enhance_type: String = "enhance",
    val style: String = ""
)

data class AiEnhanceResponse(
    val output_url: String = "",
    val process_id: Long = 0,
    val provider: String = "local",
    val notes: List<String> = emptyList()
)

data class MapPostResponse(
    val id: Long = 0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val location_name: String = "",
    val username: String = "",
    val thumbnail_url: String = "",
    val description: String = "",
    val like_count: Int = 0
)

// ==================== API ====================

/**
 * 所有需要登录的接口，`Authorization` 头通常由 [AuthInterceptor] 自动注入。
 *
 * 各方法保留了一个可选的 `token` 参数：传 null（默认）时走拦截器，
 * 传值则用显式的值。这样既统一了鉴权，又能兼容历史调用点，
 * 不会再出现"某个接口忘了传 token 导致 liked/followed 永远是 false"的问题。
 */
interface ApiService {

    // ---------- 认证 ----------
    @POST("api/auth/register")
    suspend fun register(@Body body: RegisterRequest): AuthResponse

    @POST("api/auth/login")
    suspend fun login(@Body body: LoginRequest): AuthResponse

    // ---------- 用户 ----------
    @GET("api/user/profile")
    suspend fun getProfile(@Header("Authorization") token: String? = null): UserData

    @PUT("api/user/profile")
    suspend fun updateProfile(
        @Header("Authorization") token: String? = null,
        @Body body: UserData
    ): UserData

    @PUT("api/user/password")
    suspend fun changePassword(
        @Header("Authorization") token: String? = null,
        @Body body: PasswordRequest
    ): MessageResponse

    @GET("api/user/{id}/profile")
    suspend fun getUserProfile(@Path("id") userId: Long): UserData

    /** 他人主页：公开资料 + 统计 + 是否已关注 */
    @GET("api/user/{id}/overview")
    suspend fun getUserOverview(
        @Path("id") userId: Long,
        @Header("Authorization") token: String? = null
    ): PublicUserOverview

    /** 他人主页的作品列表 */
    @GET("api/user/{id}/posts")
    suspend fun getUserPostsById(
        @Path("id") userId: Long,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 30,
        @Header("Authorization") token: String? = null
    ): List<PostItem>

    @GET("api/user/stats")
    suspend fun getUserStats(@Header("Authorization") token: String? = null): UserStats

    @GET("api/user/posts")
    suspend fun getUserPosts(
        @Header("Authorization") token: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): List<PostItem>

    @GET("api/user/favorites")
    suspend fun getFavorites(
        @Header("Authorization") token: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): List<PostItem>

    @POST("api/user/{id}/follow")
    suspend fun toggleFollow(
        @Header("Authorization") token: String? = null,
        @Path("id") userId: Long
    ): FollowResponse

    @GET("api/user/following")
    suspend fun getFollowing(@Header("Authorization") token: String? = null): List<FollowUser>

    // ---------- 上传 ----------
    @Multipart
    @POST("api/upload")
    suspend fun uploadImage(
        @Header("Authorization") token: String? = null,
        @Part file: MultipartBody.Part
    ): UploadResult

    // ---------- 作品 ----------
    @GET("api/posts")
    suspend fun getPosts(
        @Header("Authorization") token: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): List<PostItem>

    @GET("api/posts/search")
    suspend fun searchPosts(
        @Query("q") query: String,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20,
        @Query("city") city: String? = null,
        @Header("Authorization") token: String? = null
    ): retrofit2.Response<List<PostItem>>

    /** 搜索联想：空关键词给热门标签，有关键词给联想 + 相关搜索 */
    @GET("api/search/suggest")
    suspend fun searchSuggest(
        @Query("q") query: String = "",
        @Query("limit") limit: Int = 8
    ): SearchSuggestResponse

    /** 按用户名 / 账号搜人（带公开作品数） */
    @GET("api/search/users")
    suspend fun searchUsers(
        @Query("q") query: String,
        @Query("limit") limit: Int = 20
    ): List<SearchUserItem>

    /** 按地点名搜地点（空关键词返回热门地点） */
    @GET("api/search/places")
    suspend fun searchPlaces(
        @Query("q") query: String = "",
        @Query("limit") limit: Int = 20
    ): List<SearchPlaceItem>

    @GET("api/posts/following")
    suspend fun getFollowingPosts(
        @Header("Authorization") token: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 20
    ): List<PostItem>

    /** 地图视口查询 —— 拖动地图时带当前 bbox 增量拉取 */
    @GET("api/posts/map")
    suspend fun getMapPosts(
        @Query("min_lat") minLat: Double = -90.0,
        @Query("max_lat") maxLat: Double = 90.0,
        @Query("min_lng") minLng: Double = -180.0,
        @Query("max_lng") maxLng: Double = 180.0,
        @Query("limit") limit: Int = 200
    ): List<MapPostResponse>

    @GET("api/posts/{id}")
    suspend fun getPost(
        @Path("id") postId: Long,
        @Header("Authorization") token: String? = null
    ): PostItem

    @POST("api/posts")
    suspend fun createPost(
        @Header("Authorization") token: String? = null,
        @Body body: PostCreateRequest
    ): PostItem

    @PUT("api/posts/{id}")
    suspend fun updatePost(
        @Header("Authorization") token: String? = null,
        @Path("id") postId: Long,
        @Body body: PostCreateRequest
    ): PostItem

    @DELETE("api/posts/{id}")
    suspend fun deletePost(
        @Header("Authorization") token: String? = null,
        @Path("id") postId: Long
    ): MessageResponse

    @POST("api/posts/{id}/like")
    suspend fun toggleLike(
        @Header("Authorization") token: String? = null,
        @Path("id") postId: Long
    ): LikeResponse

    @POST("api/posts/{id}/favorite")
    suspend fun toggleFavorite(
        @Header("Authorization") token: String? = null,
        @Path("id") postId: Long
    ): FavoriteResponse

    @GET("api/posts/{id}/comments")
    suspend fun getComments(@Path("id") postId: Long): List<CommentItem>

    @POST("api/posts/{id}/comments")
    suspend fun postComment(
        @Header("Authorization") token: String? = null,
        @Path("id") postId: Long,
        @Body body: CommentRequest
    ): CommentItem

    // ---------- AI / Agent ----------
    @Streaming
    @POST("api/ai/chat/stream")
    fun streamDot(
        @Header("Authorization") token: String,
        @Body body: AiChatRequest
    ): retrofit2.Call<okhttp3.ResponseBody>

    @POST("api/ai/chat")
    suspend fun chatWithAi(
        @Header("Authorization") token: String? = null,
        @Body body: AiChatRequest
    ): AiChatResponse

    @POST("api/ai/caption")
    suspend fun aiCaption(
        @Header("Authorization") token: String? = null,
        @Body body: AiCaptionRequest
    ): AiCaptionResponse

    @POST("api/ai/enhance")
    suspend fun aiEnhance(
        @Header("Authorization") token: String? = null,
        @Body body: AiEnhanceRequest
    ): AiEnhanceResponse

    @POST("api/ai/plan")
    suspend fun aiPlan(
        @Header("Authorization") token: String? = null,
        @Body body: AiPlanRequest
    ): AiPlanResponse

    /** 缩略图自动滤镜筛选（DeepSeek / 视觉模型选最适合滤镜并生成微调提示词） */
    @POST("api/ai/recommend-filter")
    suspend fun aiRecommendFilter(
        @Header("Authorization") token: String? = null,
        @Body body: AiRecommendFilterRequest
    ): AiRecommendFilterResponse

    /** 多 agent 编排：取景框 + 风格 + 提示，一次拿全 */
    @POST("api/agent/compose")
    suspend fun agentCompose(
        @Header("Authorization") token: String? = null,
        @Body body: AgentComposeRequest
    ): AgentComposeResponse

    /** 现场教练：结构化特征 → 中文指导（云端失败时后端会给本地模板） */
    @POST("api/ai/coach")
    suspend fun aiCoach(
        @Header("Authorization") token: String? = null,
        @Body body: CoachRequest
    ): CoachResponse

    /** 看图校准美学分；端上已有即时分，这条只是"更聪明的裁判" */
    @POST("api/ai/aesthetic")
    suspend fun aiAesthetic(
        @Header("Authorization") token: String? = null,
        @Body body: AestheticRequest
    ): AestheticResponse

    @GET("api/ai/records")
    suspend fun getAiRecords(
        @Header("Authorization") token: String? = null,
        @Query("limit") limit: Int = 20
    ): List<AiRecordItem>

    /** 端侧 Agent 流水线执行轨迹回传（写入 ai_process_records 审计表） */
    @POST("api/ai/agent/runs")
    suspend fun reportAgentRun(
        @Header("Authorization") token: String? = null,
        @Body body: AiAgentRunReportRequest
    ): AiAgentRunReportResponse

    /**
     * 一句话自然语言修图（毕设核心链路，后端已按 grade/erase/add/recolor/reject 分类）。
     *
     * 200 返回操作计划 + 成品图；改画风的请求会返回 422，detail.code = reject / drift。
     */
    @POST("api/ai/agent/edit")
    suspend fun agentEdit(
        @Header("Authorization") token: String? = null,
        @Body body: AgentEditRequest
    ): AgentEditResponse

    @POST("api/ai/edit")
    suspend fun editCameraPhoto(@Body body: CameraEditRequest): CameraEditResult

    /** 多帧超分：连拍多帧 → 服务端配准融合 → 学习型放大 → 高像素图（同步兼容） */
    @POST("api/ai/superres")
    suspend fun aiSuperRes(
        @Header("Authorization") token: String? = null,
        @Body body: AiSuperResRequest
    ): AiSuperResResponse

    /** 异步提交 50MP/200MP 多帧超分任务（返回 job_id + 阶段进度，防止长连接超时） */
    @POST("api/ai/superres/jobs")
    suspend fun aiSuperResSubmit(
        @Header("Authorization") token: String? = null,
        @Body body: AiSuperResRequest
    ): AiSuperResJobStatus

    /** 轮询异步超分任务阶段进度与最终结果 */
    @GET("api/ai/superres/jobs/{job_id}")
    suspend fun aiSuperResJob(
        @Path("job_id") jobId: String,
        @Header("Authorization") token: String? = null
    ): AiSuperResJobStatus

    /** 端云协同 16-bit 线性 RAW 夜景 / HDR 增强（上传无损 16-bit PNG，支持算法版本协商） */
    @Multipart
    @POST("api/ai/night")
    suspend fun aiNightRaw(
        @Header("Authorization") token: String? = null,
        @Part file: MultipartBody.Part,
        @Part("mode") mode: okhttp3.RequestBody,
        @Part("max_val") maxVal: okhttp3.RequestBody,
        @Part("frames_merged") framesMerged: okhttp3.RequestBody,
        @Part("boost") boost: okhttp3.RequestBody,
        @Part("algo_version") algoVersion: okhttp3.RequestBody
    ): AiNightRawResponse
}

/**
 * 多帧超分请求。
 * image_urls 必须是 /api/upload 返回的服务端地址，并且【尺寸完全一致】
 * —— 端侧连拍时不能中途改分辨率，否则后端会直接拒绝。
 */
data class AiSuperResRequest(
    val image_urls: List<String>,
    val model: String = "espcn",
    val target_mp: Int = 50,
    val robust: Boolean = true,
    val sharpen: Float = 0f,
    val quality: Int = 92,
    val exact_target_mp: Boolean = false,
    val skip_polish: Boolean = false
)

data class AiSuperResResponse(
    val output_url: String = "",
    val thumbnail_url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val megapixels: Double = 0.0,
    val frames: Int = 0,
    val model: String = "",
    val robust: Boolean = true,
    val scale: Double = 0.0,
    val base_width: Int = 0,
    val base_height: Int = 0,
    val elapsed_ms: Long = 0,
    val process_id: Long = 0
)

data class AiSuperResJobStatus(
    val job_id: String = "",
    val status: String = "queued",
    val stage: String = "queued",
    val progress: Int = 0,
    val message: String = "",
    val result: AiSuperResResponse? = null,
    val error: String = ""
)

data class AiNightRawResponse(
    val output_url: String = "",
    val thumbnail_url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val bit_depth: Int = 16,
    val frames_merged: Int = 1,
    val ev_stops: List<Float> = emptyList(),
    val dynamic_range_stops: Float = 0f,
    val duration_ms: Int = 0,
    val process_id: Int = 0,
    val provider: String = "",
    val algo_version: String = "",
    val metrics: Map<String, Double> = emptyMap(),
    val notes: List<String> = emptyList()
)

data class CameraEditRequest(
    val image_url: String,
    val prompt: String,
    val model: String = "auto",
    val size: String = "2k",
    val output_format: String = "jpeg",
    val watermark: Boolean = false
)

data class CameraEditResult(val output_url: String)

/** 自然语言编辑请求：image_url 必须是 /api/upload 返回的服务端地址 */
data class AgentEditRequest(
    val image_url: String,
    val instruction: String,
    val model: String = "auto",
    val engine: String = "auto"
)

/** agent 规划结果：字段随 action 变化，用默认值兜住 */
data class AgentPlan(
    val action: String = "",
    val preset: String = "",
    val strength: Double = 0.0,
    val edit_prompt: String = "",
    val target: String = "",
    val reason: String = "",
    val reply: String = "",
    val source: String = ""
)

data class AgentEditResponse(
    val action: String = "",
    val reply: String = "",
    val plan: AgentPlan? = null,
    val output_url: String = "",
    val thumbnail_url: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val process_id: Int = 0,
    val provider: String = "",
    val model: String = "",
    val duration_ms: Int = 0,
    val notes: List<String> = emptyList(),
    val retried: Boolean = false
)

/** 422 时的 detail：message + code(reject/drift) + plan */
data class AgentErrorDetail(
    val message: String = "",
    val code: String = "",
    val plan: AgentPlan? = null,
    val retried: Boolean = false
)

data class AgentErrorBody(val detail: AgentErrorDetail? = null)

// ==================== Retrofit ====================

/**
 * 统一鉴权拦截器。
 *
 * 旧实现里每个接口都要手写 `@Header("Authorization") token`，
 * 而 searchPosts / getMapPosts / getPost 漏传了 —— 于是搜索结果里的
 * liked / favorited 永远是 false。有了拦截器，新代码可以完全不写这个参数。
 */
class AuthInterceptor(private val tokenProvider: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        if (request.header("Authorization") != null) {
            return chain.proceed(request)
        }
        val token = tokenProvider().orEmpty()
        if (token.isBlank()) {
            return chain.proceed(request)
        }
        return chain.proceed(
            request.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        )
    }
}

object ApiClient {

    /** 后端基地址，由 app/build.gradle.kts 的 buildConfigField 注入 */
    val baseUrl: String = BuildConfig.API_BASE_URL

    /** token 来源；用 lambda 避免 server 包反向依赖 tools 包 */
    @Volatile
    var tokenProvider: () -> String? = { null }

    /** 离线降级模拟开关钩子（由应用层注入，避免 server 包反向依赖 tools 包） */
    @Volatile
    var offlineCheck: () -> Boolean = { false }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            // 读超时给到 10 分钟：/api/ai/superres 要在服务端做多帧融合 + ESPCN 推理，
            // 50MP 实测 50~60 秒。原来 30 秒会抛 SocketTimeoutException
            // （Http2Stream.StreamTimeout），现象是"6 帧传完就卡死、没有任何结果"。
            .readTimeout(600, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS) // 上传大图要更久
            .addInterceptor { chain ->
                if (offlineCheck()) {
                    throw java.io.IOException("离线降级模拟已开启（已拦截云端请求）")
                }
                chain.proceed(chain.request())
            }
            .addInterceptor(AuthInterceptor { tokenProvider() })
            .addInterceptor(
                HttpLoggingInterceptor().apply {
                    // BODY 级别会把 token、密码打进 logcat —— 只在 debug 构建开启
                    level = if (BuildConfig.VERBOSE_LOG) {
                        HttpLoggingInterceptor.Level.BODY
                    } else {
                        HttpLoggingInterceptor.Level.NONE
                    }
                }
            )
            .build()
    }

    private val moshi: Moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
    }

    val api: ApiService by lazy { retrofit.create(ApiService::class.java) }

    // Consent-only wire factory; no production UI/auth publisher calls it in this package.
    // A narrow clone shares configured trust/base/offline policy, not the legacy dynamic auth.
    private val consentWire: ConsentWirePort by lazy {
        ConsentWire.create(client, retrofit, moshi)
    }

    // Fixed composition root only; no raw wire, identity, notice provider or endpoint injection by the page.
    internal fun openConsentSession(admission: com.example.mpfor200.agent.consent.AgentPageAdmission, pageOwner: Any):
        com.example.mpfor200.screens.ai.ConsentPageController? =
        ConsentSessionFactory.openProduction(
            admission,pageOwner,baseUrl,{ retrofit.baseUrl() },{ consentWire },{ offlineCheck() }
        )


    // BODY 日志会先把整段流读完，也不应记录用户对话。
    internal val streamingApi: ApiService by lazy {
        val http = client.newBuilder().apply { interceptors().removeAll { it is HttpLoggingInterceptor } }.build()
        retrofit.newBuilder().client(http).build().create(ApiService::class.java)
    }
    internal val chatAdapter by lazy { moshi.adapter(AiChatResponse::class.java) }

    /**
     * 按字节下载一个服务端地址（不经过 Bitmap）。
     *
     * 50MP 结果图解码成位图要 200MB+，手机上必 OOM；
     * 这里复用同一个 OkHttpClient，因此自动走 network_security_config 里
     * 给 frp 节点钉的信任锚，不会因为自签证书失败。
     *
     * 必须在 IO 线程调用。
     */
    fun downloadBytes(url: String): ByteArray? = runCatching {
        val req = okhttp3.Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.bytes() else null
        }
    }.getOrNull()

    /**
     * 解析 agent 接口的错误体：后端 422 时 detail 里带 code（reject/drift）和 plan，
     * 界面要把「为什么没做」直接告诉用户，所以这里单独解出来。
     */
    fun parseAgentError(body: String?): AgentErrorDetail? {
        if (body.isNullOrBlank()) return null
        return runCatching {
            moshi.adapter(AgentErrorBody::class.java).fromJson(body)?.detail
        }.getOrNull()
    }

    /**
     * 把后端返回的相对图片地址补成绝对地址。
     * 后端未配置 PUBLIC_BASE_URL 时会返回 /static/uploads/xxx.jpg，
     * 客户端必须拼上服务器地址，否则别人的图一律加载失败。
     */
    /** 后端可能把 PUBLIC_BASE_URL 写成这些本机地址；真机上 127.0.0.1 指的是手机自己 */
    private val LOOPBACK_PREFIXES = listOf(
        "http://127.0.0.1:8000",
        "http://localhost:8000",
        "http://10.0.2.2:8000",
    )

    /**
     * 由原图地址推导缩略图地址。
     *
     * 后端 `store_image` 落盘时会同时生成 `{stem}.jpg` 和 `{stem}_t.jpg`（长边 720），
     * 所以只要把文件名插一个 `_t` 就能拿到缩略图，不需要额外接口。
     *
     * 只对本服务的上传目录生效：外链、已经带 `_t` 的、非 jpg 一律原样返回，
     * 避免拼出不存在的地址导致图片整块空白。
     */
    fun thumbnailOf(url: String?): String {
        val full = resolveImageUrl(url)
        if (full.isBlank()) return ""
        if (!full.contains("/static/uploads/")) return full
        if (!full.endsWith(".jpg")) return full

        val slash = full.lastIndexOf('/')
        val dot = full.lastIndexOf('.')
        if (dot <= slash) return full
        val stem = full.substring(slash + 1, dot)
        if (stem.endsWith("_t")) return full
        return full.substring(0, dot) + "_t.jpg"
    }
    /** 种子作品的 Unsplash 链接指定了信息流宽度，全屏浏览时请求大图。 */
    fun viewerImageUrl(url: String): String {
        val resolved = resolveImageUrl(url)
        val http = resolved.toHttpUrlOrNull() ?: return resolved
        if (http.host != "images.unsplash.com" || http.encodedQuery != "w=900") return resolved
        return http.newBuilder().setQueryParameter("w", ImageIo.POST_LONG_EDGE.toString()).build().toString()
    }

    fun resolveImageUrl(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val host = BuildConfig.IMAGE_BASE_URL.ifBlank { baseUrl }
        val trimmed = host.trimEnd('/')
        // 后端返回 http://127.0.0.1:8000/static/xxx.jpg 时，改写成当前实际后端地址，
        // 否则走穿透 / 真机时图片一律 404 或连不上。
        val normalized = LOOPBACK_PREFIXES.firstOrNull { url.startsWith(it) }
            ?.let { trimmed + url.removePrefix(it) }
            ?: url
        if (normalized.startsWith("http://") || normalized.startsWith("https://") || normalized.startsWith("content://")) {
            return normalized
        }
        return if (normalized.startsWith("/")) trimmed + normalized else "$trimmed/$normalized"
    }
}
