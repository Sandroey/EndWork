package com.example.mpfor200.imaging.pose

import android.graphics.Bitmap
import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseDetector
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions

/** 仅在人像模式的分析线程上使用。输入已旋转、裁切到与预览相同的视野。 */
internal class PreviewPoseDetector : AutoCloseable {
    private var detector: PoseDetector? = null
    private var logged = false

    fun detect(bitmap: Bitmap): BodyPose? {
        return try {
            val client = detector ?: PoseDetection.getClient(
                PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build()
            ).also { detector = it }
            // KEEP_ONLY_LATEST 只保留最新帧，推理完成后才允许释放这张 bitmap。
            val pose = Tasks.await(client.process(InputImage.fromBitmap(bitmap, 0)))
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            fun point(id: Int): Point3? {
                val mark = pose.getPoseLandmark(id) ?: return null
                if (mark.inFrameLikelihood !in 0.60f..1f) return null
                return Point3(mark.position.x / w, mark.position.y / h)
                    .takeIf { it.x in 0f..1f && it.y in 0f..1f }
            }
            val left = point(PoseLandmark.LEFT_SHOULDER) ?: return null
            val right = point(PoseLandmark.RIGHT_SHOULDER) ?: return null
            val swap = left.x > right.x
            val joints = mutableMapOf<Joint, Point3>()
            fun pair(a: Joint, b: Joint, leftId: Int, rightId: Int) {
                point(leftId)?.let { joints[if (swap) b else a] = it }
                point(rightId)?.let { joints[if (swap) a else b] = it }
            }
            pair(Joint.L_SHOULDER, Joint.R_SHOULDER, PoseLandmark.LEFT_SHOULDER, PoseLandmark.RIGHT_SHOULDER)
            pair(Joint.L_ELBOW, Joint.R_ELBOW, PoseLandmark.LEFT_ELBOW, PoseLandmark.RIGHT_ELBOW)
            pair(Joint.L_WRIST, Joint.R_WRIST, PoseLandmark.LEFT_WRIST, PoseLandmark.RIGHT_WRIST)
            pair(Joint.L_HIP, Joint.R_HIP, PoseLandmark.LEFT_HIP, PoseLandmark.RIGHT_HIP)
            pair(Joint.L_KNEE, Joint.R_KNEE, PoseLandmark.LEFT_KNEE, PoseLandmark.RIGHT_KNEE)
            pair(Joint.L_ANKLE, Joint.R_ANKLE, PoseLandmark.LEFT_ANKLE, PoseLandmark.RIGHT_ANKLE)
            val a = point(PoseLandmark.LEFT_EYE)
            val b = point(PoseLandmark.RIGHT_EYE)
            val eyes = if (a != null && b != null) (a + b) * 0.5f else point(PoseLandmark.NOSE)
            BodyPose.from(joints, eyes, w / h)
        } catch (e: Exception) {
            if (!logged) Log.w("PreviewPose", "骨骼暂不可用，继续使用场景和人脸", e)
            logged = true
            null
        } catch (e: LinkageError) {
            if (!logged) Log.w("PreviewPose", "设备不支持骨骼检测", e)
            logged = true
            null
        }
    }

    override fun close() {
        detector?.close()
        detector = null
    }
}
