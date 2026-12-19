package com.example.mpfor200.imaging

internal enum class Hue(val center: Float) {
    RED(0f), ORANGE(30f), YELLOW(60f), GREEN(120f), CYAN(180f), BLUE(240f), PURPLE(280f), MAGENTA(320f)
}

internal data class HueBand(val hue: Hue, val h: Int = 0, val s: Int = 0, val l: Int = 0)
internal data class SplitTone(val hue: Int, val saturation: Int, val balance: Float)

internal data class LookTone(
    val exposure: Int = 0, val contrast: Int = 0, val highlights: Int = 0,
    val shadows: Int = 0, val whites: Int = 0, val blacks: Int = 0,
    val clarity: Int = 0, val dehaze: Int = 0
)

internal data class LookColor(
    val temp: Int = 0, val tint: Int = 0, val vibrance: Int = 0, val saturation: Int = 0,
    val shadow: SplitTone? = null, val highlight: SplitTone? = null,
    val bands: List<HueBand> = emptyList()
)

internal data class LookDetail(
    val sharpen: Int = 0, val texture: Int = 0, val grain: Int = 0, val vignette: Int = 0,
    val denoiseLuma: Int = 0, val denoiseChroma: Int = 0
)

internal data class LookParameters(
    val tone: LookTone = LookTone(), val color: LookColor = LookColor(), val detail: LookDetail = LookDetail()
)

internal data class CameraLook(
    val id: String,
    val label: String,
    val desc: String,
    val parameters: LookParameters = LookParameters(),
    val cloudOnly: Boolean = false,
    val backlightOnly: Boolean = false
) {
    companion object {
        val original = CameraLook("S01", "原图", "保留原始色彩")

        // 同一 ID 对应规格表和即梦提示词。原图单独放置，历史整数下标只用于拍同款迁移。
        val choices = listOf(
        look("S02", "电影青灰", "冷青灰阴影 · 凝实黑位",
            tone = LookTone(exposure = -5, contrast = 22, highlights = -12, shadows = -15, whites = -5, blacks = -12, clarity = 5, dehaze = 5),
            color = LookColor(temp = -8, tint = 3, vibrance = -5, saturation = -15, shadow = SplitTone(195, 18, 0.35f), highlight = SplitTone(40, 6, 0.80f), bands = listOf(HueBand(Hue.BLUE, s = -10), HueBand(Hue.GREEN, s = -8))),
            detail = LookDetail(sharpen = 10, grain = 6, vignette = -12)),
        look("S03", "电影暖调", "暖色高光 · 冷色阴影",
            tone = LookTone(exposure = -4, contrast = 18, highlights = -8, shadows = -12, blacks = -8, clarity = 3, dehaze = 3),
            color = LookColor(temp = 6, tint = 2, vibrance = 5, saturation = 2, shadow = SplitTone(205, 12, 0.35f), highlight = SplitTone(35, 18, 0.78f), bands = listOf(HueBand(Hue.ORANGE, s = 12, l = 4), HueBand(Hue.BLUE, s = -8))),
            detail = LookDetail(sharpen = 8, grain = 6, vignette = -10)),
        look("S04", "日系清新", "明亮低反差 · 青白清爽",
            tone = LookTone(exposure = 12, contrast = -10, highlights = -10, shadows = 18, whites = 5, blacks = 8, clarity = 5),
            color = LookColor(temp = -4, vibrance = 10, saturation = -4, shadow = SplitTone(210, 6, 0.35f), highlight = SplitTone(50, 6, 0.80f), bands = listOf(HueBand(Hue.ORANGE, l = 8), HueBand(Hue.GREEN, s = -6), HueBand(Hue.BLUE, s = -4))),
            detail = LookDetail(sharpen = 5)),
        look("S05", "韩系柔和", "柔和米白 · 明亮肤色",
            tone = LookTone(exposure = 8, contrast = -14, highlights = -15, shadows = 12, whites = 3, blacks = 6, clarity = -6),
            color = LookColor(temp = 3, tint = 2, vibrance = -2, saturation = -8, shadow = SplitTone(220, 5, 0.40f), highlight = SplitTone(45, 8, 0.80f), bands = listOf(HueBand(Hue.ORANGE, l = 10, s = -6))),
            detail = LookDetail(vignette = -4)),
        look("S06", "暗黑胶片", "低曝光 · 深黑与单色颗粒",
            tone = LookTone(exposure = -18, contrast = 30, highlights = -20, shadows = -30, whites = -10, blacks = -22, clarity = 8, dehaze = 10),
            color = LookColor(temp = -5, vibrance = -8, saturation = -18, shadow = SplitTone(210, 8, 0.30f), bands = listOf(HueBand(Hue.RED, s = -10), HueBand(Hue.ORANGE, s = -10), HueBand(Hue.YELLOW, s = -10), HueBand(Hue.GREEN, s = -10), HueBand(Hue.CYAN, s = -10), HueBand(Hue.BLUE, s = -10), HueBand(Hue.PURPLE, s = -10), HueBand(Hue.MAGENTA, s = -10))),
            detail = LookDetail(sharpen = 12, grain = 30, vignette = -30)),
        look("S07", "复古胶片", "暖黄褪色 · 抬黑与胶片颗粒",
            tone = LookTone(exposure = -2, contrast = 8, highlights = -12, shadows = 6, whites = -8, blacks = 10, clarity = -3, dehaze = -4),
            color = LookColor(temp = 14, tint = 3, vibrance = -4, saturation = -6, shadow = SplitTone(45, 10, 0.32f), highlight = SplitTone(40, 12, 0.78f), bands = listOf(HueBand(Hue.YELLOW, s = 15, l = 6), HueBand(Hue.GREEN, s = -10))),
            detail = LookDetail(sharpen = 5, grain = 25, vignette = -18)),
        look("S08", "富士胶片", "青绿层次 · 克制蓝色",
            tone = LookTone(exposure = 4, contrast = 6, highlights = -10, shadows = 4, whites = -4, blacks = 4, clarity = 4, dehaze = 2),
            color = LookColor(temp = -3, tint = -4, saturation = -10, shadow = SplitTone(190, 10, 0.35f), highlight = SplitTone(50, 6, 0.80f), bands = listOf(HueBand(Hue.GREEN, s = 12), HueBand(Hue.CYAN, s = 10), HueBand(Hue.BLUE, s = -8))),
            detail = LookDetail(sharpen = 6, grain = 10, vignette = -6)),
        look("S09", "港风夜景", "浓郁朱红 · 蓝影暖灯",
            tone = LookTone(exposure = -6, contrast = 28, highlights = -6, shadows = -18, blacks = -18, clarity = 12, dehaze = 8),
            color = LookColor(temp = 2, tint = 2, vibrance = 8, saturation = 15, shadow = SplitTone(215, 10, 0.33f), highlight = SplitTone(30, 12, 0.80f), bands = listOf(HueBand(Hue.RED, s = 20), HueBand(Hue.ORANGE, s = 20), HueBand(Hue.YELLOW, s = 20), HueBand(Hue.BLUE, s = 15))),
            detail = LookDetail(sharpen = 12, grain = 8, vignette = -20)),
        look("S10", "黑金质感", "深黑背景 · 暖金高光",
            tone = LookTone(exposure = -22, contrast = 30, highlights = -25, shadows = -32, whites = -5, blacks = -25, clarity = 10, dehaze = 12),
            color = LookColor(temp = 8, tint = 4, vibrance = -5, saturation = -20, shadow = SplitTone(220, 15, 0.30f), highlight = SplitTone(40, 20, 0.78f), bands = listOf(HueBand(Hue.ORANGE, s = 30, l = 8), HueBand(Hue.YELLOW, s = 15), HueBand(Hue.CYAN, s = -25), HueBand(Hue.BLUE, s = -25))),
            detail = LookDetail(sharpen = 10, grain = 8, vignette = -28)),
        look("S11", "冰蓝科幻", "冰蓝青色 · 干净冷影",
            tone = LookTone(exposure = -8, contrast = 24, highlights = -10, shadows = -16, whites = -5, blacks = -14, clarity = 12, dehaze = 8),
            color = LookColor(temp = -22, tint = -6, vibrance = 5, saturation = -6, shadow = SplitTone(205, 25, 0.30f), highlight = SplitTone(210, 10, 0.80f), bands = listOf(HueBand(Hue.BLUE, s = 25), HueBand(Hue.CYAN, s = 20), HueBand(Hue.ORANGE, s = -20))),
            detail = LookDetail(sharpen = 10, vignette = -14)),
        look("S12", "梦幻粉紫", "粉紫阴影 · 奶油高光",
            tone = LookTone(exposure = 2, contrast = -8, highlights = -12, shadows = 10, whites = 4, blacks = 8, clarity = -8, dehaze = -6),
            color = LookColor(temp = -2, tint = 12, vibrance = 6, saturation = -2, shadow = SplitTone(285, 18, 0.35f), highlight = SplitTone(330, 10, 0.80f), bands = listOf(HueBand(Hue.PURPLE, s = 20), HueBand(Hue.MAGENTA, s = 20), HueBand(Hue.BLUE, s = 8), HueBand(Hue.ORANGE, l = 6))),
            detail = LookDetail(sharpen = -3, grain = 5, vignette = -8)),
        look("S13", "高饱和电影", "高饱和 · 青橙分离",
            tone = LookTone(exposure = -3, contrast = 22, highlights = -10, shadows = -12, blacks = -10, clarity = 8, dehaze = 3),
            color = LookColor(temp = 2, tint = 2, vibrance = 25, saturation = 15, shadow = SplitTone(200, 12, 0.35f), highlight = SplitTone(40, 10, 0.80f), bands = listOf(HueBand(Hue.RED, s = 16), HueBand(Hue.ORANGE, s = 16), HueBand(Hue.YELLOW, s = 16), HueBand(Hue.GREEN, s = 16), HueBand(Hue.CYAN, s = 16), HueBand(Hue.BLUE, s = 16), HueBand(Hue.PURPLE, s = 16), HueBand(Hue.MAGENTA, s = 16))),
            detail = LookDetail(sharpen = 10, grain = 5, vignette = -10)),
        look("S14", "清透日光", "明亮清透 · 自然暖光",
            tone = LookTone(exposure = 14, contrast = 6, highlights = -6, shadows = 10, whites = 8, blacks = 2, clarity = 8, dehaze = 8),
            color = LookColor(temp = 2, vibrance = 10, saturation = 4, shadow = SplitTone(210, 4, 0.40f), highlight = SplitTone(50, 8, 0.80f), bands = listOf(HueBand(Hue.ORANGE, l = 6), HueBand(Hue.GREEN, s = 6), HueBand(Hue.BLUE, l = 4))),
            detail = LookDetail(sharpen = 8)),
        look("S15", "森系青绿", "蓝绿森林 · 克制冷色",
            tone = LookTone(exposure = -2, contrast = 8, highlights = -10, shadows = -6, blacks = -4, clarity = 4, dehaze = 4),
            color = LookColor(temp = -6, tint = -6, vibrance = -4, saturation = -12, shadow = SplitTone(195, 14, 0.33f), highlight = SplitTone(60, 4, 0.80f), bands = listOf(HueBand(Hue.GREEN, s = 15), HueBand(Hue.CYAN, s = 12), HueBand(Hue.BLUE, s = -10), HueBand(Hue.ORANGE, s = -10))),
            detail = LookDetail(sharpen = 6, grain = 4, vignette = -12)),
        look("S16", "暖金夕阳", "暖金高光 · 橙黄通透",
            tone = LookTone(exposure = 2, contrast = 14, highlights = -8, shadows = -8, whites = 3, blacks = -6, clarity = 4, dehaze = 2),
            color = LookColor(temp = 18, tint = 6, vibrance = 10, saturation = 6, shadow = SplitTone(30, 8, 0.30f), highlight = SplitTone(40, 22, 0.78f), bands = listOf(HueBand(Hue.ORANGE, s = 25, l = 8), HueBand(Hue.YELLOW, s = 18, l = 10), HueBand(Hue.BLUE, s = -15))),
            detail = LookDetail(sharpen = 6, grain = 5, vignette = -8)),
        look("S17", "黑白经典", "中性灰阶 · 扎实黑位",
            tone = LookTone(exposure = -4, contrast = 30, highlights = -10, shadows = -18, whites = 5, blacks = -20, clarity = 12, dehaze = 6),
            color = LookColor(vibrance = -100, saturation = -100),
            detail = LookDetail(sharpen = 12, grain = 12, vignette = -12)),
        look("S18", "柔焦梦境", "柔和高光 · 淡紫阴影",
            tone = LookTone(exposure = 4, contrast = -18, highlights = -18, shadows = 16, whites = -5, blacks = 12, clarity = -25, dehaze = -10),
            color = LookColor(temp = -2, tint = 4, vibrance = -6, saturation = -10, shadow = SplitTone(300, 8, 0.35f), highlight = SplitTone(350, 6, 0.80f), bands = listOf(HueBand(Hue.PURPLE, s = 10), HueBand(Hue.ORANGE, l = 8))),
            detail = LookDetail(sharpen = -15, grain = 8, vignette = -6)),
        look("F-01", "Leica 人像质感", "自然肤色 · 柔亮微反差",
            tone = LookTone(contrast = -8, highlights = -10, shadows = 8, blacks = 6, clarity = 4),
            color = LookColor(temp = -3, vibrance = 4, saturation = -10, highlight = SplitTone(45, 6, 0.80f), bands = listOf(HueBand(Hue.GREEN, s = -8), HueBand(Hue.ORANGE, l = 2))),
            detail = LookDetail(sharpen = -5, vignette = -12)),
        look("P-01", "电影感重绘", "深暗场 · 收束高光",
            tone = LookTone(exposure = -5, contrast = 10, highlights = -12, shadows = -18, whites = -5, blacks = -10, clarity = -8, dehaze = 5),
            color = LookColor(vibrance = 4, saturation = -8, shadow = SplitTone(198, 18, 0.35f), highlight = SplitTone(46, 8, 0.80f), bands = listOf(HueBand(Hue.GREEN, s = -6), HueBand(Hue.BLUE, s = -10))),
            detail = LookDetail(sharpen = -15, vignette = -8)),
        look("P-02", "翡翠绿", "翡翠绿阴影 · 琥珀暖光",
            tone = LookTone(exposure = -8, contrast = 12, highlights = -15, shadows = -22, whites = -5, blacks = -12, clarity = -6, dehaze = 5),
            color = LookColor(temp = 2, tint = -2, vibrance = 4, saturation = -12, shadow = SplitTone(160, 22, 0.32f), highlight = SplitTone(35, 12, 0.78f), bands = listOf(HueBand(Hue.ORANGE, s = 10), HueBand(Hue.GREEN, s = 12, l = -2), HueBand(Hue.CYAN, s = 6), HueBand(Hue.BLUE, s = -5))),
            detail = LookDetail(sharpen = -15, vignette = -10)),
        look("P-03", "单轴光场", "宽幅明暗渐变 · 自然光向",
            tone = LookTone(contrast = 22, highlights = -10, shadows = -20, blacks = -14, clarity = 10, dehaze = 5),
            color = LookColor(vibrance = 2, saturation = -5, shadow = SplitTone(210, 10, 0.40f), highlight = SplitTone(45, 6, 0.82f), bands = listOf(HueBand(Hue.ORANGE, s = 4), HueBand(Hue.BLUE, s = -8))),
            detail = LookDetail(sharpen = -8)),
        look("P-04", "墨青低调", "墨青黑位 · 保留暗纹",
            tone = LookTone(exposure = -15, contrast = 18, highlights = -18, shadows = -28, whites = -5, blacks = -18, clarity = -4, dehaze = 6),
            color = LookColor(temp = -8, vibrance = 4, saturation = -18, shadow = SplitTone(198, 26, 0.33f), highlight = SplitTone(30, 10, 0.80f), bands = listOf(HueBand(Hue.BLUE, s = -12), HueBand(Hue.GREEN, s = -8), HueBand(Hue.CYAN, s = 6))),
            detail = LookDetail(sharpen = -10, vignette = -14)),
        look("P-05", "胶片 250D", "青灰天空 · 蜂蜜金高光",
            tone = LookTone(exposure = 2, contrast = 6, highlights = -8, shadows = -10, clarity = -2),
            color = LookColor(temp = 4, vibrance = 4, saturation = 2, shadow = SplitTone(198, 12, 0.35f), highlight = SplitTone(45, 10, 0.80f), bands = listOf(HueBand(Hue.ORANGE, s = 12, l = 6), HueBand(Hue.YELLOW, s = 10, l = 8), HueBand(Hue.GREEN, s = -8), HueBand(Hue.BLUE, s = -12))),
            detail = LookDetail(sharpen = -12, vignette = -4)),
        look("P-06", "炭灰余光", "中性炭灰 · 保留暖色",
            tone = LookTone(exposure = -20, contrast = 26, highlights = -25, shadows = -30, whites = -8, blacks = -20, clarity = 8, dehaze = 4),
            color = LookColor(saturation = -15, shadow = SplitTone(210, 8, 0.30f), highlight = SplitTone(40, 6, 0.82f), bands = listOf(HueBand(Hue.RED, s = 18), HueBand(Hue.ORANGE, s = 25, l = 5), HueBand(Hue.YELLOW, s = 5), HueBand(Hue.GREEN, s = -10), HueBand(Hue.CYAN, s = -12), HueBand(Hue.BLUE, s = -18), HueBand(Hue.PURPLE, s = -10))),
            detail = LookDetail(sharpen = 8, vignette = -6)),
        look("P-07", "画外夕阳", "现有受光面局部暖化 · 仅云端", cloudOnly = true,
            tone = LookTone(exposure = -6, contrast = 16, highlights = -10, shadows = -14, blacks = -8, clarity = -4),
            color = LookColor(temp = 14, vibrance = 6, saturation = -6, highlight = SplitTone(38, 12, 0.78f), bands = listOf(HueBand(Hue.ORANGE, s = 10), HueBand(Hue.BLUE, s = -8))),
            detail = LookDetail(sharpen = -12, grain = 8, vignette = -8)),
        look("P-08", "傍晚慢门", "仅处理原有动势 · 仅云端", cloudOnly = true,
            tone = LookTone(exposure = -4, contrast = 8, highlights = -8, shadows = -12, blacks = -6),
            color = LookColor(vibrance = 4, saturation = -6, bands = listOf(HueBand(Hue.ORANGE, s = 12), HueBand(Hue.CYAN, s = 8), HueBand(Hue.BLUE, s = 4))),
            detail = LookDetail(sharpen = -6, vignette = -6)),
        look("P-09", "经典铬", "纪实冷青灰 · 橄榄绿",
            tone = LookTone(exposure = -2, contrast = 4, highlights = -12, shadows = -8, blacks = 4),
            color = LookColor(tint = -2, saturation = -10, shadow = SplitTone(200, 10, 0.35f), highlight = SplitTone(45, 5, 0.80f), bands = listOf(HueBand(Hue.BLUE, h = 5, s = -6), HueBand(Hue.GREEN, h = -4, s = -5), HueBand(Hue.ORANGE, s = 3))),
            detail = LookDetail(sharpen = -10, grain = 5)),
        look("P-10", "蓝调时刻", "深蓝环境 · 保留已有暖光",
            tone = LookTone(exposure = -4, contrast = 14, highlights = -12, shadows = -10, whites = -4, blacks = -10, clarity = 4, dehaze = 6),
            color = LookColor(temp = -18, tint = 2, vibrance = -6, saturation = -10, shadow = SplitTone(205, 14, 0.33f), highlight = SplitTone(40, 6, 0.80f), bands = listOf(HueBand(Hue.BLUE, s = 18), HueBand(Hue.CYAN, s = 12), HueBand(Hue.GREEN, s = -10), HueBand(Hue.ORANGE, s = -12))),
            detail = LookDetail(sharpen = 4, vignette = -8)),
        look("P-11", "大逆光拯救", "仅逆光欠曝 · 大幅提暗部并压高光", backlightOnly = true,
            tone = LookTone(exposure = 60, contrast = 7, highlights = -100, shadows = 100, whites = 32, blacks = 100, clarity = 21),
            color = LookColor(),
            detail = LookDetail(texture = -14, denoiseLuma = 23, denoiseChroma = 16))
        )
        private val byId = choices.associateBy(CameraLook::id)

        fun at(id: String?) = byId[id] ?: original

        private val localOptions = listOf(original) + choices.filterNot(CameraLook::cloudOnly)
        private val cloudOptions = listOf(original) + choices

        fun options(cloud: Boolean) = if (cloud) cloudOptions else localOptions

        fun fromLegacyIndex(index: Int) = at(
            when (PhotoStyle.fromIndex(index)) {
                PhotoStyle.JAPANESE -> "S04"
                PhotoStyle.FILM -> "S07"
                PhotoStyle.CLEAR -> "S14"
                PhotoStyle.CINEMA -> "S02"
                PhotoStyle.DARK -> "S06"
                PhotoStyle.LEICA -> "F-01"
                PhotoStyle.FUJI -> "S08"
                PhotoStyle.HASSEL -> "S05"
                PhotoStyle.ORIGINAL -> null
            }
        )

        private fun look(
            id: String, label: String, desc: String,
            cloudOnly: Boolean = false, backlightOnly: Boolean = false,
            tone: LookTone, color: LookColor, detail: LookDetail
        ) = CameraLook(id, label, desc, LookParameters(tone, color, detail), cloudOnly, backlightOnly)
    }
}
