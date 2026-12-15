package com.example.mpfor200.imaging.pose

import com.example.mpfor200.imaging.pose.Arm.*
import com.example.mpfor200.imaging.pose.Stance.*

internal enum class PoseView(val title: String, val yaw: Int, val pitch: Int) {
    FRONT("正面", 0, 0), THREE_QUARTER("斜侧", 40, 0), SIDE("侧面", 83, 0),
    ABOVE("俯拍", 0, 32), BELOW("仰拍", 0, -25)
}

internal enum class Stance {
    STAND, OPEN, CROSS, STEP, KICK, TIPTOE, SIT, KNEE_UP, HUG, LONG, FLOAT, SIDE_SIT,
    FOLDED, KNEEL, LUNGE, SQUAT, LOW, SUPINE, PRONE, SIDE_LIE, BENT_LIE, HIGH_LEGS, BUST
}

internal enum class Arm {
    DOWN, WAIST, HAIR, NECK, BACK, REACH, WIDE, UP, V, THIGH, KNEE, ANKLE, FLOOR, SUPPORT,
    CHIN, CHEEK, SALUTE, POINT, HEART, CROWN, EAR, PAW, CLAW, PEACE, MOUTH, KISS, PALM,
    EYE, FRAME, CHEST, HUG_SELF, BEHIND, WAVING, FINGER, LIP, STRETCH
}

internal data class Pose(
    val name: String, val group: String, val stance: Stance,
    val left: Arm, val right: Arm, val lean: Int, val bend: Int, val twist: Int, val tilt: Int
) {
    val upperOnly get() = stance == BUST
}

/** 以姿态、肢体目标和角度描述动作，所有视角复用一套骨架。左右以正面取景画面为准。 */
internal object PoseLibrary {
    val all = buildList {
        var group = "站姿"
        fun pose(
            name: String, stance: Stance, left: Arm, right: Arm = left,
            lean: Int = 0, bend: Int = 0, twist: Int = 0, tilt: Int = 0
        ) {
            add(Pose(name, group, stance, left, right, lean, bend, twist, tilt))
        }

        pose("自然偏重心", STEP, WAIST, DOWN, lean = -6, tilt = 8)
        pose("双手理发", CROSS, HAIR, tilt = -9)
        pose("转肩回看", STEP, DOWN, BACK, twist = -54, tilt = 9)
        pose("腰侧停留", STAND, WAIST, lean = 4)
        pose("迎光伸展", CROSS, STRETCH, bend = -6)
        pose("轻扶后脑", STAND, DOWN, BEHIND, lean = -7)
        pose("颈侧放松", STEP, NECK, THIGH, twist = 20)
        pose("背手远望", OPEN, BACK, bend = -8, tilt = -5)
        pose("向后抬脚", KICK, WIDE, WAVING, lean = -7)
        pose("舒展站姿", OPEN, WAIST, twist = 8)
        pose("单臂向上", CROSS, UP, WAIST, lean = 10)
        pose("放松肩颈", STEP, NECK, bend = -5, twist = -12)
        pose("迎风拨发", OPEN, WIDE, HAIR, lean = -8, twist = 22)
        pose("踮脚欢呼", TIPTOE, V, lean = 3)

        group = "半身"
        fun bust(name: String, a: Arm, b: Arm = a, tilt: Int = 0, twist: Int = 0, lean: Int = 0) {
            pose(name, BUST, a, b, lean, 0, twist, tilt)
        }
        bust("心意在胸前", HEART, tilt = 5)
        bust("头顶圆心", CROWN)
        bust("颊边小心", FINGER, CHEST, -12)
        bust("下巴双 V", PEACE, tilt = 8)
        bust("俏皮单 V", DOWN, PEACE, 12, -10)
        bust("贴脸握拳", CHEEK, tilt = -9)
        bust("竖起小耳朵", EAR)
        bust("猫咪招手", PAW, tilt = 10)
        bust("张开小爪", CLAW, tilt = -8)
        bust("轻声提醒", LIP, DOWN, -4, 12)
        bust("藏起一只眼", EYE, WAIST, -16)
        bust("送出飞吻", KISS, CHEST, 6, 15)
        bust("掌心开花", PALM, tilt = -5)
        bust("单指点脸", DOWN, FINGER, 10, 8)
        bust("掩嘴微笑", MOUTH, tilt = -12)
        bust("合掌许愿", CHEST, tilt = 3)
        bust("轻拥自己", HUG_SELF, tilt = 12, twist = 15)
        bust("双手取景", FRAME, tilt = -5)
        bust("耳边碎发", HAIR, DOWN, -6, -24)
        bust("掌心捧脸", CHIN, tilt = 7)
        bust("抬手敬礼", SALUTE, WAIST, 7)
        bust("指向镜头", CHEST, POINT, 0, -19)
        bust("睡醒伸展", MOUTH, UP, -14, 0, -5)
        bust("心口轻触", CHEST, HEART, -8, 25)
        bust("指间偷看", EYE, tilt = 8)

        group = "坐姿"
        pose("屈膝后靠", KNEE_UP, KNEE, SUPPORT, bend = -20)
        pose("长坐单撑", LONG, SUPPORT, THIGH, lean = -8, bend = -11)
        pose("背后双撑", SIT, SUPPORT, bend = -19)
        pose("环抱双膝", HUG, KNEE, bend = 10, tilt = -8)
        pose("坐看远处", KNEE_UP, KNEE, HAIR, twist = -15)
        pose("斜坐扶腰", SIDE_SIT, WAIST, twist = -18)
        pose("半躺小憩", LONG, SUPPORT, bend = -40)
        pose("屈腿伸展", HUG, BEHIND, bend = -8)
        pose("侧靠放松", SIT, THIGH, SUPPORT, lean = 20, bend = -19)
        pose("前探脚踝", SIT, ANKLE, bend = 31)
        pose("张肘后靠", LONG, BEHIND, bend = -20)
        pose("坐姿托脸", KNEE_UP, CHIN, THIGH, bend = 12)
        pose("平衡抬腿", FLOAT, REACH, bend = -28)
        pose("抱腿回看", KNEE_UP, KNEE, ANKLE, bend = 25, twist = -18)

        group = "跪姿"
        pose("跪姿放松", KNEEL, THIGH)
        pose("向后束发", KNEEL, BEHIND, tilt = 8)
        pose("单膝停驻", LUNGE, KNEE, WAIST, twist = -15)
        pose("挺身抬头", KNEEL, DOWN, bend = -16)
        pose("跪姿伸展", KNEEL, UP, lean = 5)
        pose("轻扶发梢", KNEEL, HAIR, WAIST, lean = 7)
        pose("单膝迎光", LUNGE, THIGH, SALUTE, bend = -6)
        pose("侧身支撑", KNEEL, HAIR, FLOOR, lean = 41)
        pose("弧线舒展", KNEEL, WAIST, bend = -24, twist = 15)
        pose("跪姿举手", KNEEL, V, DOWN, lean = -11)

        group = "侧坐"
        pose("折腿静坐", FOLDED, THIGH)
        pose("向前轻撑", FOLDED, FLOOR, bend = 18)
        pose("折腿理发", FOLDED, HAIR, lean = -5)
        pose("折腿后靠", FOLDED, SUPPORT, bend = -14)
        pose("双腿侧放", SIDE_SIT, FLOOR, KNEE, twist = 15)
        pose("侧坐托脸", SIDE_SIT, SUPPORT, CHIN, lean = -10)
        pose("侧坐伸手", SIDE_SIT, UP, THIGH, lean = 12)
        pose("颈边停留", FOLDED, NECK, THIGH, tilt = -11, twist = 15)

        group = "蹲姿"
        pose("蹲下休息", SQUAT, KNEE, bend = 15)
        pose("一手触地", LOW, FLOOR, KNEE, lean = -13, bend = 25)
        pose("膝上托腮", SQUAT, CHIN, KNEE, bend = 22, tilt = -10)
        pose("轻蹲拨发", SQUAT, KNEE, HAIR, bend = 12)
        pose("低身双撑", LOW, FLOOR, bend = 40)
        pose("回头一望", LOW, KNEE, WAIST, twist = 46, bend = 8)

        group = "前倾"
        pose("双手扶膝", OPEN, KNEE, bend = 37)
        pose("向脚边伸展", STAND, ANKLE, bend = 69)
        pose("探身望远", STEP, WAIST, SALUTE, bend = 28)
        pose("向前倚身", CROSS, THIGH, bend = 33)
        pose("放松垂臂", OPEN, DOWN, bend = 50, twist = 15)
        pose("单腿平衡", KICK, WIDE, bend = 38)

        group = "后仰"
        pose("仰面听风", STEP, DOWN, WIDE, bend = -28)
        pose("跪姿后撑", KNEEL, SUPPORT, bend = -48)
        pose("向后舒展", OPEN, UP, bend = -25)

        group = "转身"
        pose("转体展臂", OPEN, WIDE, twist = 55)
        pose("跪姿回看", KNEEL, THIGH, BACK, twist = -56)
        pose("坐姿转体", SIT, SUPPORT, KNEE, twist = 52)

        group = "躺卧"
        pose("仰卧伸展", SUPINE, UP)
        pose("侧躺托脸", SIDE_LIE, CHIN, THIGH, tilt = 10)
        pose("俯卧抬脚", PRONE, CHIN)
        pose("躺卧屈膝", BENT_LIE, DOWN, CHEST)
        pose("侧卧放松", SIDE_LIE, BEHIND, WAIST, lean = -6)
        pose("双腿抬高", HIGH_LEGS, DOWN)
        pose("枕臂侧躺", SIDE_LIE, UP, CHEST)
        pose("交臂俯卧", PRONE, HUG_SELF, bend = -6)
        pose("躺卧舒肩", SUPINE, BEHIND, bend = -8)
    }
    val groups = all.map { it.group }.distinct()
}
