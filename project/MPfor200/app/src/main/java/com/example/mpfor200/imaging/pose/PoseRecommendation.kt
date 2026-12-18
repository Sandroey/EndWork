package com.example.mpfor200.imaging.pose

import com.example.mpfor200.imaging.CompositionReport
import com.example.mpfor200.imaging.CropRect
import com.example.mpfor200.imaging.PortraitTarget
import com.example.mpfor200.server.AgentPose
import kotlin.math.abs
import kotlin.math.hypot

/** 左、右指画面中肩膀所在的一侧。手臂交叉时仍保留同一条运动链。 */
internal enum class Joint {
    L_SHOULDER, R_SHOULDER, L_ELBOW, R_ELBOW, L_WRIST, R_WRIST,
    L_HIP, R_HIP, L_KNEE, R_KNEE, L_ANKLE, R_ANKLE
}

internal data class BodyPose(val points: Map<Joint, Point3>, val target: PortraitTarget) {
    val upperOnly get() = points.keys.none {
        it == Joint.L_KNEE || it == Joint.R_KNEE || it == Joint.L_ANKLE || it == Joint.R_ANKLE
    }

    companion object {
        /** 检测器先剔除低置信度和画面外的点。侧脸或背影没有眼睛时，沿肩髋轴估计头部。 */
        fun from(points: Map<Joint, Point3>, eyes: Point3?, aspect: Float): BodyPose? {
            val l = points[Joint.L_SHOULDER] ?: return null
            val r = points[Joint.R_SHOULDER] ?: return null
            val middle = (l + r) * 0.5f
            val hips = points[Joint.L_HIP]?.let { a -> points[Joint.R_HIP]?.let { (a + it) * 0.5f } }
            val torso = hips?.let { middle - it }
            val span = maxOf(hypot(l.x - r.x, (l.y - r.y) / aspect),
                torso?.let { hypot(it.x, it.y / aspect) * 0.72f } ?: 0f)
            if (span !in 0.045f..1.05f || points.size < 4) return null
            val head = eyes ?: middle + (torso?.times(0.38f) ?: Point3(0f, -span * aspect * 0.51f))
            if (head.x !in 0f..1f || head.y !in 0f..1f) return null
            val heads = CropRect(head.x - span * 0.30f, head.y - span * aspect * 0.37f,
                head.x + span * 0.30f, head.y + span * aspect * 0.41f)
            val bounds = CropRect(
                minOf(heads.left, points.values.minOf { it.x } - 0.015f),
                minOf(heads.top, points.values.minOf { it.y } - 0.015f),
                maxOf(heads.right, points.values.maxOf { it.x } + 0.015f),
                maxOf(heads.bottom, points.values.maxOf { it.y } + 0.025f)
            )
            return BodyPose(points, PortraitTarget(1, head.x, head.y, heads, bounds))
        }
    }
}

internal data class PoseAdvice(
    val preset: PosePreset,
    val x: Float,
    val matched: Boolean,
    val cloud: Boolean = false,
    val ground: StandingArea? = null,
    val anchor: PortraitAnchor? = null
)

/** 一张锁定帧只筛一次，云端只能从这张图的候选中选，镜像方向由本地关节决定。 */
internal class PoseCandidates(
    val presets: List<PosePreset>, private val x: Float, private val matched: Boolean,
    private val people: PortraitTarget?, private val feetVisible: Boolean, private val aspect: Float
) {
    fun choose(remote: AgentPose?): PoseAdvice {
        val option = remote?.takeIf { it.x in 0.30f..0.70f }?.let { hint ->
            presets.find { it.pose.name == hint.name }
        }
        val ground = if (option != null && people == null) StandingArea.parse(remote.ground) else null
        val desired = people?.eyesX ?: if (option != null) remote.x else x
        val anchor = people?.takeIf { it.count == 1 }?.let { PortraitAnchor.from(it, feetVisible) }
        val advice = PoseAdvice(option ?: presets.first(), desired, matched, option != null, ground, anchor)
        if (ground == null || advice.place(advice.preset.diagram, aspect) != null) return advice
        // 同一落脚点优先换一个能站下的动作，不把位置挪到地面区域之外。
        for (preset in presets) {
            val alternative = advice.copy(preset = preset, cloud = false)
            if (alternative.place(preset.diagram, aspect) != null) return alternative
        }
        return advice.copy(ground = null)
    }
}

internal object PoseRecommender {
    private val limbs = listOf(
        Joint.L_SHOULDER to Joint.L_ELBOW, Joint.R_SHOULDER to Joint.R_ELBOW,
        Joint.L_ELBOW to Joint.L_WRIST, Joint.R_ELBOW to Joint.R_WRIST,
        Joint.L_SHOULDER to Joint.L_HIP, Joint.R_SHOULDER to Joint.R_HIP,
        Joint.L_HIP to Joint.L_KNEE, Joint.R_HIP to Joint.R_KNEE,
        Joint.L_KNEE to Joint.L_ANKLE, Joint.R_KNEE to Joint.R_ANKLE
    )

    // 只缓存关节向量，不在每帧生成整套动作的绘图路径。
    private fun directions(points: Map<Joint, Point3>, aspect: Float) = limbs.map { (from, to) ->
        val a = points[from] ?: return@map null
        val b = points[to] ?: return@map null
        val v = Point3((b.x - a.x) * aspect, b.y - a.y)
        if (v.length() < 0.012f) null else v.unit()
    }

    private val templates by lazy {
        PoseLibrary.all.flatMap { pose ->
            listOf(PoseView.FRONT, PoseView.THREE_QUARTER).flatMap { view ->
                listOf(false, true).map { flip ->
                    val preset = PosePreset(pose, view, flip)
                    preset to directions(preset.diagram.joints, 1f)
                }
            }
        }
    }

    fun shortlist(report: CompositionReport, pixels: IntArray, body: BodyPose?): PoseCandidates {
        val people = report.portrait
        val solo = body?.takeIf { people?.count == 1 }
        val aspect = report.width.toFloat() / report.height
        val observed = solo?.let { directions(it.points, aspect) }
        val upper = solo?.upperOnly ?: (people?.count == 1)
        val feetVisible = solo?.points?.keys?.any { it == Joint.L_ANKLE || it == Joint.R_ANKLE } == true
        // 纹理仅用于选择动作与朝向，不能证明此处可站人。
        val space = background(report, pixels)
        val x = when {
            people != null && people.count > 1 -> 0.5f
            people != null && people.eyesX < 0.41f -> 0.35f
            people != null && people.eyesX > 0.59f -> 0.65f
            people != null -> 0.5f
            space.first > 0.16f -> 0.35f
            space.first < -0.16f -> 0.65f
            else -> 0.5f
        }
        if (observed != null && observed.count { it != null } >= 2) {
            val ranked = templates.asSequence().filter { it.first.pose.upperOnly == upper }
                .map { (preset, expected) ->
                    var error = 0f
                    for (i in observed.indices) {
                        val v = observed[i] ?: continue
                        val weight = if (i < 4) 1.25f else 1f
                        error += weight * (1f - (expected[i]?.dot(v) ?: 0f))
                    }
                    preset to error
                }.sortedBy { it.second }.distinctBy { it.first.pose.name }.take(6).map { it.first }.toList()
            if (ranked.isNotEmpty()) return PoseCandidates(ranked, x, true, people, feetVisible, aspect)
        }
        val names = when {
            upper -> listOf("耳边碎发", "掌心捧脸", "心意在胸前", "俏皮单 V", "抬手敬礼", "双手取景")
            space.second < 0.28f -> listOf("转肩回看", "自然偏重心", "腰侧停留", "背手远望", "颈侧放松")
            abs(x - 0.5f) > 0.1f -> listOf("背手远望", "转肩回看", "迎风拨发", "自然偏重心", "轻扶后脑")
            else -> listOf("自然偏重心", "迎光伸展", "舒展站姿", "单臂向上", "踮脚欢呼", "腰侧停留")
        }
        val presets = names.map { name ->
            PosePreset(PoseLibrary.all.first { it.name == name }, PoseView.FRONT, x > 0.57f)
        }
        return PoseCandidates(presets, x, false, people, feetVisible, aspect)
    }

    private fun background(report: CompositionReport, pixels: IntArray): Pair<Float, Float> {
        val w = report.width
        val h = report.height
        fun light(i: Int): Int {
            val color = pixels[i]
            return (((color shr 16) and 255) + 2 * ((color shr 8) and 255) + (color and 255)) / 4
        }
        var left = 0f
        var right = 0f
        var luminance = 0f
        var count = 0
        for (y in maxOf(1, h / 8) until h * 7 / 8 step 3) for (x in 2 until w - 2 step 3) {
            val i = y * w + x
            val level = light(i)
            val edge = abs(level - light(i - 2)) + abs(level - light(i - w))
            if (x < w / 2) left += edge else right += edge
            luminance += level
            count++
        }
        return (right - left) / (right + left + count) to (luminance / (255f * count.coerceAtLeast(1)))
    }
}
