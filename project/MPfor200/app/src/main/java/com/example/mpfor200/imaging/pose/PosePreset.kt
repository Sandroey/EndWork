package com.example.mpfor200.imaging.pose

import android.content.Context

/** 相机与后续图像编辑共用的动作选择。独立于相机预览、人物照片和服装素材。 */
internal data class PosePreset(val pose: Pose, val view: PoseView, val mirrored: Boolean) {
    val key: String get() = "v1|${pose.name}|${view.name}|${if (mirrored) 1 else 0}"
    val diagram: PoseDiagram get() = PoseSkeleton.project(pose, view, mirrored)

    /** 提供给多参考图工作流的动作约束。外观与背景由其余参考图及用户指令决定。 */
    fun prompt(): String = buildString {
        append(if (pose.upperOnly) "半身人像" else "全身人像，完整保留人物四肢")
        append("，${pose.group}，${pose.name}，${view.title}机位。")
        val joints = if (pose.upperOnly) "肩、肘和腕" else "肩、肘、腕、髋和膝"
        append("按动作参考图中${joints}的相对位置摆姿，保持人体比例自然。")
        if (mirrored) append("参考图已镜像，保持图示方向。")
        append("只参考动作，不绘制骨架、轮廓线或关节点。")
    }

    companion object {
        fun fromKey(key: String): PosePreset? {
            val parts = key.split('|')
            if (parts.size != 4 || parts[0] != "v1" || parts[3] !in listOf("0", "1")) return null
            val pose = PoseLibrary.all.find { it.name == parts[1] } ?: return null
            val view = PoseView.entries.find { it.name == parts[2] } ?: return null
            return PosePreset(pose, view, parts[3] == "1")
        }
    }
}

internal class PoseBookmarks(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pose_library", Context.MODE_PRIVATE)

    fun load(): Set<PosePreset> = prefs.getStringSet("saved", null).orEmpty()
        .mapNotNull(PosePreset::fromKey).toSet()

    fun toggle(preset: PosePreset): Set<PosePreset> {
        val saved = load()
        val next = if (preset in saved) saved - preset else saved + preset
        prefs.edit().putStringSet("saved", next.map { it.key }.toSet()).apply()
        return next
    }
}
