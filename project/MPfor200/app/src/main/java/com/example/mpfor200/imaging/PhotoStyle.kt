package com.example.mpfor200.imaging

/**
 * 影调风格枚举。
 *
 * 之前是 `FilterProcessor.apply(bitmap, style: Int)` 里的魔法数字 0..7，
 * 必须和 CameraScreen 里 `styles` 列表的位置严格对齐，中间插一个就全错位。
 * 现在统一成枚举，名称与后端 seed / ai.py 的取值保持一致。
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
    HASSEL("哈苏", "中画幅 · 精准色彩 · 柔和", 0.90f, 0);

    companion object {
        val ALL: List<PhotoStyle> = values().toList()
        val LABELS: List<String> = values().map { it.label }

        fun fromLabel(label: String?): PhotoStyle =
            values().firstOrNull { it.label == label } ?: CLEAR

        fun fromIndex(index: Int): PhotoStyle {
            val all = values()
            return if (index in all.indices) all[index] else CLEAR
        }
    }
}