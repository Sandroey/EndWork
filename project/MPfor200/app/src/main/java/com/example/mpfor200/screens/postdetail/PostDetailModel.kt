package com.example.mpfor200.screens.postdetail

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.example.mpfor200.server.CommentItem
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.ui.theme.PostTone
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 详情页的数据整形层。
 *
 * 详情页要"一帖一版"，就不能只把 PostItem 原样摊在屏幕上：
 * 每篇帖子能提供的信息量差很多（有的只有一张图，有的有完整 EXIF + 定位 +
 * AI 文案 + 成片对比）。这里的函数负责把 PostItem 收敛成**这一篇能显示什么**，
 * UI 层只负责排。
 */

// ============================================================
// 版式：由照片本身的比例决定
// ============================================================

enum class PostEdition {
    /** 竖构图，手机拍摄的绝对主力 */
    PORTRAIT,

    /** 横构图 */
    LANDSCAPE,

    /** 极宽/极窄，需要单独处理裁切 */
    ULTRA_WIDE,

    ULTRA_TALL,

    /** 后端没给像素信息 */
    UNKNOWN
}

fun editionOf(post: PostItem): PostEdition {
    val w = post.pixel_width
    val h = post.pixel_height
    if (w <= 0 || h <= 0) return PostEdition.UNKNOWN
    val ratio = w.toFloat() / h.toFloat()
    return when {
        ratio >= 1.9f -> PostEdition.ULTRA_WIDE
        ratio >= 1.05f -> PostEdition.LANDSCAPE
        ratio <= 0.55f -> PostEdition.ULTRA_TALL
        else -> PostEdition.PORTRAIT
    }
}

/**
 * 首图宽高比。未知时用 4:5 —— 摄影社区最常见的竖幅比例，
 * 比 1:1 更有"作品"气质，也不会像 9:16 那样顶掉整屏。
 */
fun heroAspectRatio(post: PostItem): Float {
    val w = post.pixel_width
    val h = post.pixel_height
    if (w <= 0 || h <= 0) return 0.8f
    return (w.toFloat() / h.toFloat()).coerceIn(0.62f, 1.9f)
}

// ============================================================
// 图片页：成片 / 原图
// ============================================================

data class PhotoPage(
    val url: String,
    /** 显示在页角的标签 */
    val label: String,
    val isProcessed: Boolean
)

fun pagesOf(post: PostItem): List<PhotoPage> {
    // 后端已按顺序给出 images（1~9 张）；老数据没有 images 时退回单图
    val urls = post.images.filter { it.isNotBlank() }
        .ifEmpty { listOf(post.image_url, post.thumbnail_url).filter { it.isNotBlank() } }
    return urls.mapIndexed { index, url ->
        val isProcessed = post.processed_url.isNotBlank() && url == post.processed_url
        PhotoPage(
            url = url,
            label = when {
                isProcessed -> "成片"
                urls.size > 1 -> "${index + 1}/${urls.size}"
                else -> "作品"
            },
            isProcessed = isProcessed
        )
    }
}

// ============================================================
// 元信息
// ============================================================

data class ExifStat(val label: String, val value: String)

/** 只返回"真实存在"的参数行：空字符串/默认值不上屏，避免一排占位符 */
fun exifStatsOf(post: PostItem): List<ExifStat> {
    val stats = mutableListOf<ExifStat>()
    if (post.aperture.isNotBlank()) stats += ExifStat("光圈", post.aperture)
    if (post.shutter_speed.isNotBlank()) stats += ExifStat("快门", post.shutter_speed)
    if (post.iso > 0) stats += ExifStat("ISO", post.iso.toString())
    if (post.focal_length.isNotBlank()) stats += ExifStat("焦距", post.focal_length)
    if (post.ev_value.isNotBlank()) stats += ExifStat("曝光补偿", post.ev_value)
    if (post.pixel_width > 0 && post.pixel_height > 0) {
        stats += ExifStat("分辨率", "${post.pixel_width}×${post.pixel_height}")
    }
    return stats
}

/** 风格拆成标签：后端可能写成 "胶片 / 冷调" 或 "胶片、冷调" */
fun styleTagsOf(post: PostItem): List<String> {
    if (post.style.isBlank()) return emptyList()
    return post.style
        .split('/', '、', ',', '，', '|')
        .map { it.trim() }
        .filter { it.isNotEmpty() && it.length <= 8 }
        .distinct()
        .take(3)
}

fun hasLocation(post: PostItem): Boolean =
    post.location_name.isNotBlank() || (post.latitude != 0.0 || post.longitude != 0.0)

/** 高德/系统地图都能识别的 geo: URI；没有经纬度时返回 null */
fun geoUriOf(post: PostItem): String? {
    if (post.latitude == 0.0 && post.longitude == 0.0) return null
    val name = post.location_name.ifBlank { "作品拍摄地" }
    return "geo:${post.latitude},${post.longitude}?q=${post.latitude},${post.longitude}(${android.net.Uri.encode(name)})"
}

fun titleOf(post: PostItem): String =
    post.description.ifBlank { post.ai_caption }.ifBlank { "无题" }

/** 正文：描述为空时不再重复 AI 文案（旧实现会把同一句话显示两遍） */
fun bodyOf(post: PostItem): String = post.description.trim()

/** AI 文案单独成卡：存在、且与正文/标题都不同（正文为空时它就是标题，不再重复一遍） */
fun aiCaptionOf(post: PostItem): String? {
    val caption = post.ai_caption.trim()
    if (caption.isEmpty()) return null
    if (post.description.isBlank()) return null
    if (caption == post.description.trim()) return null
    return caption
}

// ============================================================
// 时间
// ============================================================

private val DATE_TIME_FORMATS = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"),
    DateTimeFormatter.ISO_LOCAL_DATE_TIME
)

/** 后端时间字符串 → 相对时间。解析失败就原样返回，不吞掉信息。 */
fun relativeTime(raw: String, now: LocalDateTime = LocalDateTime.now()): String {
    val text = raw.trim()
    if (text.isEmpty()) return ""
    val parsed = DATE_TIME_FORMATS.firstNotNullOfOrNull { format ->
        runCatching { LocalDateTime.parse(text.substringBefore('.').replace('T', ' '), format) }.getOrNull()
    } ?: return text

    val seconds = ChronoUnit.SECONDS.between(parsed, now)
    return when {
        seconds < 0 -> LocalDate.from(parsed).format(DateTimeFormatter.ofPattern("yyyy/M/d"))
        seconds < 60 -> "刚刚"
        seconds < 3_600 -> "${seconds / 60} 分钟前"
        seconds < 86_400 -> "${seconds / 3_600} 小时前"
        seconds < 7 * 86_400 -> "${seconds / 86_400} 天前"
        parsed.year == now.year -> parsed.format(DateTimeFormatter.ofPattern("M月d日"))
        else -> parsed.format(DateTimeFormatter.ofPattern("yyyy年M月d日"))
    }
}

// ============================================================
// 每帖一个主色
// ============================================================

/** 后端 grad_r/g/b 的默认值，表示"没抽取过主色" */
private const val DEFAULT_GRAD = 58

/**
 * 帖子种子色，优先级：
 *   1. 后端 AI 抽的主色（grad_r/g/b）
 *   2. 风格关键词 → 色相（胶片偏暖、冷调偏蓝、黑白给中性灰…）
 *   3. 作者名哈希 → 稳定色相（同一个人永远同一套色）
 *   4. 品牌青
 */
fun seedOf(post: PostItem): Color {
    val rgb = listOf(post.grad_r, post.grad_g, post.grad_b)
    val hasGrad = rgb.any { it != DEFAULT_GRAD } && rgb.all { it in 0..255 }
    if (hasGrad) {
        val color = Color(post.grad_r, post.grad_g, post.grad_b)
        // 接近纯黑/纯白的种子色不可用：派生出来的色板会全糊在一起
        val max = rgb.max()
        val min = rgb.min()
        if (max >= 24 && min <= 235 && (max - min) >= 6) return color
    }

    val style = post.style
    val styleHue = when {
        style.contains("黑白") || style.contains("单色") || style.contains("银盐") -> -1f
        style.contains("胶片") || style.contains("富士") || style.contains("复古") || style.contains("暖") -> 42f
        style.contains("冷") || style.contains("蓝") || style.contains("夜") -> 248f
        style.contains("城市") || style.contains("街") -> 205f
        style.contains("人像") || style.contains("柔") -> 18f
        style.contains("自然") || style.contains("森") || style.contains("绿") -> 138f
        style.contains("日落") || style.contains("黄昏") || style.contains("金") -> 30f
        style.contains("海") || style.contains("水") -> 210f
        else -> null
    }
    if (styleHue != null) {
        return if (styleHue < 0f) Color(0xFF9AA0A6) else PostTone.tone(68f, 0.085f, styleHue)
    }

    val key = post.username.ifBlank { post.user_id.toString() }
    val hash = key.fold(7) { acc, c -> (acc * 31 + c.code) and 0x7fffffff }
    val hue = (hash % 360).toFloat()
    return PostTone.tone(68f, 0.075f, hue)
}

/** 评论/作者头像的底色：用名字算，保证同一个人每页同色 */
fun avatarColorOf(name: String, scheme: ColorScheme): Color {
    if (name.isBlank()) return scheme.secondaryContainer
    val hash = name.fold(3) { acc, c -> (acc * 37 + c.code) and 0x7fffffff }
    val dark = scheme.background.luminanceIsDarkCompat()
    val tone = if (dark) 38f + (hash % 18) else 82f - (hash % 12)
    return PostTone.tone(tone, 0.055f, (hash % 360).toFloat())
}

/** 头像首字：中文取第一个字，英文取首字母 */
fun avatarInitialOf(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return "?"
    return trimmed.substring(0, 1).uppercase()
}

private fun Color.luminanceIsDarkCompat(): Boolean =
    0.2126f * red + 0.7152f * green + 0.0722f * blue < 0.5f

// ============================================================
// 页面状态与动作
// ============================================================

enum class DetailPhase { LOADING, READY, ERROR }

data class PostDetailState(
    val phase: DetailPhase = DetailPhase.LOADING,
    val error: String? = null,
    val refreshing: Boolean = false,
    val sendingComment: Boolean = false,
    val savingEdit: Boolean = false,
    /** 评论排序：false = 最新在前 */
    val commentsAscending: Boolean = false,
    val loadingComments: Boolean = false
) {
    val isReady: Boolean get() = phase == DetailPhase.READY
}

/**
 * 动作集合。用 lambdas 打包而不是十几个参数，
 * 好处是 Composable 的签名稳定，加动作不牵动所有调用点。
 */
data class PostDetailActions(
    val onBack: () -> Unit,
    val onRefresh: () -> Unit,
    val onRetry: () -> Unit,
    val onLike: () -> Unit,
    val onBookmark: () -> Unit,
    val onFollow: () -> Unit,
    val onSendComment: (String) -> Unit,
    val onOpenAuthor: () -> Unit,
    val onEdit: () -> Unit,
    val onToggleCommentOrder: () -> Unit
)

/** 分享文案：作品名 + 拍摄地 + 地址，微信/系统分享都能看 */
fun shareTextOf(post: PostItem): String {
    val title = titleOf(post)
    val location = post.location_name.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""
    val url = post.image_url.ifBlank { post.thumbnail_url }
    return buildString {
        append(title)
        append(location)
        append("\n")
        if (post.aperture.isNotBlank()) append("${post.aperture} ")
        if (post.shutter_speed.isNotBlank()) append("${post.shutter_speed} ")
        if (post.iso > 0) append("ISO${post.iso} ")
        if (isNotEmpty() && !endsWith("\n")) append("\n")
        append("来自「留白」")
        if (url.isNotBlank()) append("\n$url")
    }
}

/** 评论列表排序，保持作者评论置顶的直觉：作者评论永远在最上面 */
fun sortComments(
    comments: List<CommentItem>,
    postUserId: Long,
    ascending: Boolean
): List<CommentItem> {
    val sorted = if (ascending) comments.sortedBy { it.id } else comments.sortedByDescending { it.id }
    val (author, others) = sorted.partition { it.user_id == postUserId }
    return author + others
}

/** 把后端时区当成设备本地时区解析，避免 +8 小时错位 */
fun commentAge(createdAt: String, now: LocalDateTime = LocalDateTime.now(ZoneId.systemDefault())): String =
    relativeTime(createdAt, now)

/** 简洁相对时间（如 "3小时" / "20小时" / "2天"），贴合串文样式 */
fun compactRelativeTime(raw: String, now: LocalDateTime = LocalDateTime.now(ZoneId.systemDefault())): String {
    val text = raw.trim()
    if (text.isEmpty()) return ""
    val parsed = DATE_TIME_FORMATS.firstNotNullOfOrNull { format ->
        runCatching { LocalDateTime.parse(text.substringBefore('.').replace('T', ' '), format) }.getOrNull()
    } ?: return text

    val seconds = ChronoUnit.SECONDS.between(parsed, now)
    return when {
        seconds < 0 -> LocalDate.from(parsed).format(DateTimeFormatter.ofPattern("yyyy/M/d"))
        seconds < 60 -> "刚刚"
        seconds < 3_600 -> "${seconds / 60}分钟"
        seconds < 86_400 -> "${seconds / 3_600}小时"
        seconds < 7 * 86_400 -> "${seconds / 86_400}天"
        parsed.year == now.year -> parsed.format(DateTimeFormatter.ofPattern("M月d日"))
        else -> parsed.format(DateTimeFormatter.ofPattern("yyyy/M/d"))
    }
}

/** 浏览数千分位格式化（如 8014 → "8,014"） */
fun formatExactCount(count: Int): String =
    java.text.NumberFormat.getIntegerInstance(java.util.Locale.US).format(count.coerceAtLeast(0))