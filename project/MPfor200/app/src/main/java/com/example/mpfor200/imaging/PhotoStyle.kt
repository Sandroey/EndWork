package com.example.mpfor200.imaging

/**
 * 影调风格枚举。
 *
 * 之前是 `FilterProcessor.apply(bitmap, style: Int)` 里的魔法数字 0..7，
 * 必须和 CameraScreen 里 `styles` 列表的位置严格对齐，中间插一个就全错位。
 * 现在统一成枚举，名称与后端 seed / ai.py 的取值保持一致。
 *
 * 关于 [ORIGINAL]：
 *   · 它放在枚举**最后**，这样 8 个滤镜的 ordinal 仍是 0..7 ——
 *     已经存进 SharedPreferences / 预设 JSON 的 styleIndex 不会错位；
 *   · 它不在 [ALL] 里，UI 需要「原图」时用 [CHOICES]；
 *   · 数值下标里用 -1 表示原图（与 CreatePostActivity / PhotoEditor 的历史约定一致）。
 */
enum class PhotoStyle(
    val label: String,
    val desc: String,
    /** 默认强度 0..1 */
    val defaultStrength: Float,
    /** 是否叠加胶片颗粒 */
    val grainAmount: Int
) {
    JAPANESE("日系", "提亮 · 偏青 · 低饱和", 0.85f, 0),
    FILM("胶片", "暖色 · 褪色 · 颗粒", 0.90f, 18),
    CLEAR("通透", "高对比 · 偏冷 · 高饱和", 0.90f, 0),
    CINEMA("电影", "青橙 · 高对比 · 电影感", 0.90f, 0),
    DARK("暗调", "暗沉 · 去色 · 粗颗粒", 0.85f, 25),
    LEICA("莱卡", "深沉黑场 · 暖高光 · 德味", 0.90f, 12),
    FUJI("富士", "高饱和 · 偏绿 · 通透", 0.90f, 0),
    HASSEL("哈苏", "中画幅 · 精准色彩 · 柔和", 0.90f, 0),

    /** 原图：不做任何影调处理（默认选项） */
    ORIGINAL("原图", "不套滤镜，保留原始色彩", 0f, 0);

    companion object {
        /** 8 个可选滤镜，顺序 = 数值下标 0..7，**不能调整** */
        val ALL: List<PhotoStyle> = values().filter { it != ORIGINAL }

        /** UI 上的完整选项：原图排第一，然后是 8 个滤镜 */
        val CHOICES: List<PhotoStyle> = listOf(ORIGINAL) + ALL

        val LABELS: List<String> = ALL.map { it.label }

        fun fromLabel(label: String?): PhotoStyle =
            values().firstOrNull { it.label == label }
                ?: values().firstOrNull { it.name.equals(label, ignoreCase = true) }
                ?: CLEAR

        /** -1（或任何越界值）都落到原图，宁可不上色也不要套错风格 */
        fun fromIndex(index: Int): PhotoStyle =
            if (index in ALL.indices) ALL[index] else ORIGINAL

        /** 数值下标：原图 = -1，其余 = ordinal（0..7） */
        fun indexOf(style: PhotoStyle): Int =
            if (style == ORIGINAL) -1 else style.ordinal
    }
}