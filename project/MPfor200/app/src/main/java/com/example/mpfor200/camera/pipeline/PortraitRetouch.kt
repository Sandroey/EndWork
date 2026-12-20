package com.example.mpfor200.camera.pipeline

internal object PortraitRetouch {
    /** 焦段与模拟光圈来自快门快照，焦平面只在成片应用了模拟景深时传入。 */
    fun prompt(focalLength: PortraitFocalLength, aperture: PortraitAperture, focusedPlane: PortraitPlane?): String {
        val optics = "成片使用等效 ${focalLength.equivalentMm}mm（${focalLength.label}）构图，拍摄时选择模拟光圈 ${aperture.label}。保留原图透视和取景范围。"
        val depth = when {
            focusedPlane == null -> "沿用原片已有的景深，不新增虚化。"
            aperture.strength <= PortraitAperture.F40.strength -> "保留原片较轻的虚化，焦平面附近的细节保持可辨。"
            aperture.strength < PortraitAperture.F20.strength -> "保留原片适度的虚化和连续的失焦过渡。"
            else -> "保留原片较浅的景深及已有的柔和散景。"
        }
        val focus = when (focusedPlane) {
            PortraitPlane.PERSON -> "焦点在人物，沿用成片已有的对焦位置。保留焦内眼睛、睫毛、五官与发丝的清晰度，同一焦平面保持清晰。背景内容、虚化强度和已有光斑形状按原片保留。"
            PortraitPlane.BACKGROUND -> "焦点在背景。背景细节保持清晰，前景人物按原片保持失焦。不要把焦点拉回人脸，不补画眼睛、皮肤纹理或发丝。"
            null -> "沿用原片的对焦位置和清晰范围。清晰处保持清晰，失焦处保留已有的柔和过渡。"
        }
        return """
            真实相机拍摄的专业商业人像精修。$optics $focus $depth

            发丝逐根保留，边缘保有轻微的景深过渡，半透明融进背景。发丝间、可见指缝与手臂内侧原有的空隙保持连贯，同一深度的背景在缝隙内外保持一致的虚实、亮度与色彩。保留指尖、关节和手指交叠，不填缝、不粘连。避免抠图硬边、白边、黑边、重影和锯齿，不要二次虚化、统一羽化或锐化轮廓。

            只做局部修饰，其余保持不变。严格保留人物身份、五官比例、脸型、表情、姿势、发型走向、服装、构图与光源方向，不换背景、不改妆造。

            皮肤仅点修。处理清晰可见的痘印、泛红点、小凸起、油光过曝点与细小划痕。完整保留毛孔、绒毛、痣、雀斑、疤痕及鼻翼、眼下、唇周纹理。肤色修正止于皮肤内侧，不磨皮、不柔化、不涂抹。

            肤色通透，局部校正色温和白平衡，去除灰黄杂色，保留真实血色与冷暖层次。保留颧骨下缘、鼻梁侧、眼窝、下颌线与法令纹的自然投影，以及额头、鼻尖、唇峰和颧骨的高光形状。只清理其中的过曝和杂色。

            保留原有的自然光方向。若原片有侧光，保留侧光形成的明暗层次。保持真实肤色、皮肤纹理和单反原片直出质感，无新增彩噪或灰雾，保持原图分辨率与画幅比例。不重绘、不增删元素，无法判断的细节按原片保留。
        """.trimIndent()
    }
}
