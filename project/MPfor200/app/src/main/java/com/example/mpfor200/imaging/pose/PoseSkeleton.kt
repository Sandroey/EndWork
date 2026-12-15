package com.example.mpfor200.imaging.pose

import com.example.mpfor200.imaging.pose.Arm.*
import com.example.mpfor200.imaging.pose.Stance.*
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

internal data class Point3(val x: Float, val y: Float, val z: Float = 0f) {
    operator fun plus(p: Point3) = Point3(x + p.x, y + p.y, z + p.z)
    operator fun minus(p: Point3) = Point3(x - p.x, y - p.y, z - p.z)
    operator fun times(k: Float) = Point3(x * k, y * k, z * k)
    fun dot(p: Point3) = x * p.x + y * p.y + z * p.z
    fun length() = sqrt(dot(this))
    fun unit() = this * (1f / length().coerceAtLeast(0.0001f))

    fun rotate(yaw: Int = 0, pitch: Int = 0, roll: Int = 0): Point3 {
        val a = Math.toRadians(yaw.toDouble())
        val b = Math.toRadians(pitch.toDouble())
        val c = Math.toRadians(roll.toDouble())
        val x1 = x * cos(a) + z * sin(a)
        val z1 = z * cos(a) - x * sin(a)
        val y1 = y * cos(b) + z1 * sin(b)
        return Point3(
            (x1 * cos(c) - y1 * sin(c)).toFloat(), (x1 * sin(c) + y1 * cos(c)).toFloat(),
            (z1 * cos(b) - y * sin(b)).toFloat()
        )
    }
}

internal enum class Part { LIMB, JOINT, BODY, HEAD, DETAIL }
internal data class Bone(val a: Point3, val b: Point3, val from: Float, val to: Float, val part: Part)

internal class PoseDiagram(
    val bones: List<Bone>, val eyes: Point3, val joints: Map<Joint, Point3>, val shoes: List<Bone>
) {
    val left = bones.minOf { min(it.a.x - it.from, it.b.x - it.to) }
    val top = bones.minOf { min(it.a.y - it.from, it.b.y - it.to) }
    val right = bones.maxOf { max(it.a.x + it.from, it.b.x + it.to) }
    val bottom = bones.maxOf { max(it.a.y + it.from, it.b.y + it.to) }
}

/** 人体朝向 +Z，屏幕向下为 +Y。肢段用固定长度搭建，肘部用两段逆运动学求解。 */
internal object PoseSkeleton {
    fun project(pose: Pose, view: PoseView, mirrored: Boolean): PoseDiagram {
        val parts = ArrayList<Bone>()
        val shoes = ArrayList<Bone>(2)
        val joints = mutableMapOf<Joint, Point3>()
        val lying = pose.stance in setOf(SUPINE, SIDE_LIE, PRONE, BENT_LIE, HIGH_LEGS)
        val sideTurn = when (pose.stance) {
            PRONE -> 85
            SUPINE, BENT_LIE, HIGH_LEGS -> -76
            else -> 0
        }
        fun project(p: Point3): Point3 {
            val world = if (lying) p.rotate(yaw = sideTurn, roll = -86) else p
            val q = world.rotate(view.yaw, view.pitch)
            val k = 380f / (380f - q.z)
            return Point3(q.x * k * (if (mirrored) -1 else 1), q.y * k, q.z)
        }
        fun link(a: Point3, b: Point3, r: Float, end: Float = r, type: Part = Part.LIMB) {
            val p = project(a)
            val q = project(b)
            parts.add(Bone(p, q, r * 380f / (380f - p.z), end * 380f / (380f - q.z), type))
        }
        fun joint(c: Point3, r: Float) = link(c, c, r, r, Part.JOINT)
        fun torso(p: Point3) = p.rotate(pose.twist, pose.bend, pose.lean)
        val origin = Point3(0f, 0f)
        val shoulder = torso(Point3(0f, -49f))
        val waist = torso(Point3(0f, -15f))
        val neck = torso(Point3(0f, -56f))
        fun head(p: Point3) = neck + p.rotate(pose.twist / 2, pose.bend / 2, pose.lean + pose.tilt)
        val skull = head(Point3(0f, -15f))
        val jaw = head(Point3(0f, -8f, 2f))
        val eyes = head(Point3(0f, -12f, 9f))
        link(origin, waist, 13.6f, 10.8f, Part.BODY)
        link(waist, torso(Point3(0f, -39f)), 10.8f, 15.8f, Part.BODY)
        link(shoulder, neck, 6.5f, 5.2f, Part.BODY)
        link(skull, jaw, 10f, 7.1f, Part.HEAD)
        // 面部十字线体现头部朝向，不依赖贴图。
        link(head(Point3(-7f, -12f, 7f)), head(Point3(7f, -12f, 7f)), 0.38f, type = Part.DETAIL)
        link(head(Point3(0f, -21f, 6f)), head(Point3(0f, -6f, 8f)), 0.38f, type = Part.DETAIL)

        for (sign in listOf(-1f, 1f)) {
            val left = sign < 0
            // 按画面左右对应检测点，镜像时标签和坐标一起翻转。
            val first = left != mirrored
            fun mark(a: Joint, b: Joint, p: Point3) {
                joints[if (first) a else b] = project(p)
            }
            fun relative(x: Int, y: Int, z: Int = 0) = Point3(x * sign, y.toFloat(), z.toFloat())
            val hip = relative(10, 0)
            val (thigh, shin) = when (pose.stance) {
                OPEN -> relative(10, 42, 2) to relative(9, 41)
                CROSS -> relative(-8, 40, 6) to relative(-8, 40, if (left) 6 else -8)
                STEP -> relative(3, 41, if (left) -9 else 12) to relative(4, 40, if (left) -6 else 2)
                KICK -> if (left) relative(8, 36, -13) to relative(20, -10, -32)
                    else relative(-6, 42) to relative(-1, 40)
                TIPTOE -> relative(-4, 42) to relative(2, 40)
                SIT -> relative(10, -17, 37) to relative(6, 18, 34)
                LONG -> relative(6, -4, 42) to relative(4, 4, 40)
                FLOAT -> relative(6, -26, 32) to relative(9, -7, 41)
                KNEE_UP -> if (left) relative(4, -34, 24) to relative(6, 34, 20)
                    else relative(16, -6, 39) to relative(8, 7, 39)
                HUG -> Point3(-8f, -33f, 25f) to Point3(3f, 34f, 20f)
                SIDE_SIT -> Point3(32f, -6f, if (left) 27f else 17f) to Point3(31f, 6f, -19f)
                FOLDED -> relative(12, 3, 40) to relative(18, 1, -34)
                KNEEL -> relative(4, 41, 6) to relative(6, 2, -40)
                LUNGE -> if (left) relative(12, 1, 40) to relative(2, 40, 0)
                    else relative(5, 42, 0) to relative(6, 1, -41)
                SQUAT -> relative(12, -12, 38) to relative(0, 37, -16)
                LOW -> relative(14, -22, 31) to relative(0, 33, -22)
                BENT_LIE -> if (left) relative(3, 29, 32) to relative(1, 30, -32)
                    else relative(5, 42, 0) to relative(2, 40, 0)
                PRONE -> relative(4, 42) to relative(6, if (left) -6 else 15, -39)
                HIGH_LEGS -> relative(2, 2, 42) to relative(-2, 0, 40)
                SIDE_LIE -> relative(-2, 42, if (left) 20 else 0) to relative(1, 40, if (left) -18 else 1)
                STAND, BUST, SUPINE -> relative(2, 42, 3) to relative(-2, 40, -3)
            }
            val knee = hip + thigh.unit() * 42f
            val ankle = knee + shin.unit() * 40f
            if (!pose.upperOnly) {
                mark(Joint.L_HIP, Joint.R_HIP, hip)
                mark(Joint.L_KNEE, Joint.R_KNEE, knee)
                mark(Joint.L_ANKLE, Joint.R_ANKLE, ankle)
                val foot = when (pose.stance) {
                    TIPTOE -> relative(2, 14, 5)
                    KNEEL, FOLDED -> relative(4, 1, -13)
                    SIT, LONG, FLOAT -> relative(1, -12, 6)
                    else -> relative(4, 5, 12)
                }
                link(hip, knee, 8.6f, 5.7f)
                link(knee, ankle, 5.6f, 3.4f)
                link(ankle, ankle + foot, 3.9f, 3.2f)
                shoes += parts.last()
                joint(knee, 5.5f)
                joint(ankle, 3.6f)
            }
            val arm = if (left) pose.left else pose.right
            val root = shoulder + torso(relative(18, 0))
            link(shoulder, root, 8.4f, 6.1f, Part.BODY)
            fun local(x: Int, y: Int, z: Int) = shoulder + torso(relative(x, y, z))
            val wristGoal = when (arm) {
                DOWN -> root + relative(4, 53, 4)
                WAIST -> torso(relative(14, -12, 6))
                HAIR -> head(relative(11, -14, 2))
                NECK -> local(7, -1, 5)
                BACK -> torso(relative(-2, -5, -12))
                BEHIND -> head(relative(7, -9, -9))
                WIDE -> local(70, 3, 7)
                REACH -> local(25, 7, 49)
                UP -> local(15, -53, 1)
                V -> local(54, -38, 2)
                THIGH -> hip + (knee - hip) * 0.38f + relative(2, -1, 6)
                KNEE -> knee + relative(1, -6, 2)
                ANKLE -> ankle + relative(2, -9, -1)
                FLOOR -> relative(30, when (pose.stance) { KNEEL -> 38; LOW -> 10; else -> 4 }, 16)
                SUPPORT -> relative(26, if (pose.stance == KNEEL) 36 else 4, -38)
                CHIN -> head(relative(8, 3, 10))
                CHEEK -> head(relative(14, -4, 9))
                SALUTE -> head(relative(16, -12, 12))
                POINT -> local(12, 0, 52)
                HEART -> local(8, 12, 23)
                CROWN -> local(10, -37, 3)
                EAR -> head(relative(11, -22, 4))
                PAW -> local(18, 2, 24)
                CLAW -> local(30, -8, 16)
                PEACE -> head(relative(16, -2, 11))
                MOUTH -> head(relative(7, 0, 14))
                KISS -> head(relative(7, 3, 18))
                PALM -> head(relative(4, 5, 10))
                EYE -> head(relative(12, -5, 14))
                FRAME -> head(relative(16, if (left) -19 else -4, 20))
                CHEST -> local(3, 16, 19)
                HUG_SELF -> local(-15, 12, 16)
                WAVING -> local(41, -20, 6)
                FINGER -> head(relative(16, -6, 10))
                LIP -> head(relative(1, 1, 15))
                STRETCH -> local(33, -47, 3)
            }
            val direction = (wristGoal - root).unit()
            val distance = (wristGoal - root).length().coerceIn(4.1f, 53.98f)
            val wrist = root + direction * distance
            // 肘部在肩腕连线之外，使用姿势相关的弯曲方向选取唯一解。
            val pole = torso(when (arm) {
                WAIST, BEHIND, NECK, CROWN, HAIR, EAR -> relative(34, 6, -4)
                SUPPORT, BACK, DOWN, UP -> relative(7, 0, -20)
                KNEE, ANKLE, THIGH, FLOOR -> relative(18, 0, -12)
                else -> relative(12, 32, 3)
            })
            val along = (29f * 29f - 25f * 25f + distance * distance) / (2 * distance)
            val across = sqrt(max(0f, 29f * 29f - along * along))
            val elbow = root + direction * along + (pole - direction * pole.dot(direction)).unit() * across
            mark(Joint.L_SHOULDER, Joint.R_SHOULDER, root)
            mark(Joint.L_ELBOW, Joint.R_ELBOW, elbow)
            mark(Joint.L_WRIST, Joint.R_WRIST, wrist)
            link(root, elbow, 5.3f, 3.9f)
            link(elbow, wrist, 4.3f, 2.7f)
            joint(root, 5.8f)
            joint(elbow, 4f)
            joint(wrist, 2.7f)

            val palmDirection = when (arm) {
                EAR, CLAW, WAVING, CHEST, LIP, PEACE -> relative(0, -1)
                CHIN, PALM -> relative(1, -1)
                EYE, HEART, SALUTE, FINGER, MOUTH -> relative(-1, -1)
                CROWN -> relative(-2, -1)
                FRAME -> relative(-1, 0)
                KISS -> relative(-1, 0, 1)
                PAW -> relative(0, 1, 1)
                else -> wrist - elbow
            }.unit()
            val palm = wrist + palmDirection * 5.2f
            link(wrist, palm, 2.6f, 3.3f)
            val fingers = when (arm) {
                PEACE, EAR -> listOf(relative(-3, -8), relative(3, -8))
                HEART -> listOf(relative(-5, 3), relative(-4, -2))
                FINGER -> listOf(relative(-5, -2))
                FRAME -> listOf(relative(-7, 0), relative(0, if (left) 7 else -7))
                LIP -> listOf(relative(0, -8))
                POINT -> listOf(relative(0, 0, 8))
                EYE, WAVING, CLAW, PALM -> (-2..2).map { relative(it * 2, -6 + kotlin.math.abs(it)) }
                CHEEK, PAW -> emptyList()
                else -> listOf(palmDirection * 5f)
            }
            for (tip in fingers) link(palm, palm + tip, if (fingers.size == 1) 1.9f else 1.05f, 0.85f)
        }
        return PoseDiagram(parts.sortedBy { (it.a.z + it.b.z) / 2 }, project(eyes), joints, shoes)
    }
}
