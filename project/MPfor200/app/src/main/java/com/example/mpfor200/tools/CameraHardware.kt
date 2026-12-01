package com.example.mpfor200.tools

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.params.StreamConfigurationMap
import android.os.Build
import android.util.Log
import android.util.Size

/**
 * 相机硬件能力查询。
 *
 * 存在的理由：这个型号（motorola edge 70 / 高通 sun）把「满分辨率」和「副摄」都锁在
 * 厂商白名单里，第三方包名拿到的和系统相机拿到的不是同一套能力。所以 App 必须
 * **运行时查询**，不能按机型写死。
 *
 * 实测（2026-11-30，本机 motorola edge 70，Android 17）：
 *   · getCameraIdList() = ["0","1"]，超广角（id=2）被隐藏
 *   · CAMERA0 主摄 5.56mm，sensor 8.22x6.18mm，pixelArray 4112x3088
 *   · 最大 JPEG = 4096x3072（12.6MP）—— 不是标称的 50MP
 *   · physicalCameraIds 为空，SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION 不存在
 *   · 原因见系统属性：
 *       vendor.camera.aux.packagelist = com.motorola.camera3,com.motorola.camera5,com.motorola.motocit
 *       ro.camera.cfa.packagelist     = ...com.motorola.camera3,com.motorola.camera5,...
 *     我们的 applicationId 不在其中，HAL 就把副摄隐藏、把 8192x6144 的流配置删掉。
 *
 * 结论：本机不 root 时最高 12.6MP，拿不到 50MP 与超广角。
 * 代码保持「能力探测 + 自动降级」，将来一旦可用（root 后改上面两个属性并重启），
 * 这里会自动返回 8192x6144 而无需改任何业务代码。
 */
object CameraHardware {

    private const val TAG = "CameraHw"

    /** 后置主摄 id（找不到则回退 "0"） */
    fun backCameraId(context: Context): String {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return "0"
        return try {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            } ?: "0"
        } catch (t: Throwable) {
            Log.w(TAG, "查询后置相机失败", t)
            "0"
        }
    }

    /** 所有对第三方开放的后置相机 id（通常只有主摄会被放出来） */
    fun backCameraIds(context: Context): List<String> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return listOf("0")
        return try {
            cm.cameraIdList.filter { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) ==
                    CameraCharacteristics.LENS_FACING_BACK
            }.ifEmpty { listOf("0") }
        } catch (t: Throwable) {
            listOf("0")
        }
    }

    /** 一个后置镜头的描述 */
    data class Lens(val id: String, val label: String, val focalMm: Float)

    /**
     * 可用的后置镜头，按焦距从长到短排序（主摄在前、超广角在后）。
     *
     * 注意：本机默认只放出主摄；把 applicationId 换成厂商白名单里的包名
     * （见 app/build.gradle.kts 的 -PappId）后，超广角 id=2 才会出现。
     */
    fun backLenses(context: Context): List<Lens> {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return listOf(Lens("0", "主摄", 0f))
        val raw = try {
            cm.cameraIdList.mapNotNull { id ->
                val c = cm.getCameraCharacteristics(id)
                if (c.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) return@mapNotNull null
                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: 0f
                Lens(id, "", focal)
            }
        } catch (t: Throwable) {
            emptyList()
        }
        if (raw.isEmpty()) return listOf(Lens("0", "主摄", 0f))

        val sorted = raw.sortedByDescending { it.focalMm }
        // 最长焦那颗叫主摄，明显更广的叫超广角，其余按序编号
        return sorted.mapIndexed { i, l ->
            val label = when {
                i == 0 -> "主摄"
                l.focalMm > 0f && sorted[0].focalMm > 0f && l.focalMm / sorted[0].focalMm < 0.7f -> "超广角"
                else -> "镜头${i + 1}"
            }
            l.copy(label = label)
        }
    }

    private fun map(context: Context, cameraId: String): StreamConfigurationMap? = try {
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        cm.getCameraCharacteristics(cameraId)
            .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
    } catch (t: Throwable) {
        Log.w(TAG, "取 StreamConfigurationMap 失败 id=$cameraId", t)
        null
    }

    /** 最大分辨率流配置表（Android 12+）。厂商没开放时为 null。 */
    private fun maxResMap(context: Context, cameraId: String): StreamConfigurationMap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            cm.getCameraCharacteristics(cameraId)
                .get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
        } catch (t: Throwable) {
            null
        }
    }

    private fun largest(sizes: Array<Size>?): Size? =
        sizes?.maxByOrNull { it.width.toLong() * it.height }

    /**
     * 拍摄可用最大 JPEG 尺寸。
     * 优先取「最大分辨率流配置表」（真 50MP 通道），退回到普通表的上限。
     */
    fun maxCaptureSize(context: Context, cameraId: String = backCameraId(context)): Size {
        val ultra = largest(maxResMap(context, cameraId)?.getOutputSizes(ImageFormat.JPEG))
        val normal = largest(map(context, cameraId)?.getOutputSizes(ImageFormat.JPEG))
        return ultra
            ?: normal
            ?: Size(1920, 1080) // 最后兜底，避免调用方拿到 null
    }

    /**
     * 是否真的能拍满分辨率（50MP）。
     * 判定依据是「最大分辨率流配置表存在且能给出 ≥40MP 的 JPEG 尺寸」，
     * 而不是标称值 —— 本机 sensor.info.activeArraySizeMaximumResolution 虽然写的是
     * 8192x6144，但流配置表里没有，实际拍不出来。
     */
    fun supportsUltraHighResolution(context: Context, cameraId: String = backCameraId(context)): Boolean {
        val s = largest(maxResMap(context, cameraId)?.getOutputSizes(ImageFormat.JPEG)) ?: return false
        return s.width.toLong() * s.height >= 40_000_000L
    }

    /** 面向用户的一句话说明 */
    fun describe(context: Context): String {
        val id = backCameraId(context)
        val normal = largest(map(context, id)?.getOutputSizes(ImageFormat.JPEG))
        val backs = backCameraIds(context)
        val mp = { s: Size? -> if (s == null) 0.0 else s.width * s.height / 1e6 }
        return buildString {
            append("后置相机 ${backs.size} 个（${backs.joinToString(",")}）")
            append("；最大 JPEG ")
            append(if (normal == null) "未知" else "${normal.width}x${normal.height}（%.1f MP）".format(mp(normal)))
            if (supportsUltraHighResolution(context, id)) append("；满分辨率可用")
            else append("；满分辨率未向本应用开放")
        }
    }

    /** 一次性诊断日志，便于和 dumpsys 对照 */
    fun logAll(context: Context) {
        try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            Log.i(TAG, "===== 相机硬件 =====")
            Log.i(TAG, "机型=${Build.MANUFACTURER} ${Build.MODEL} API=${Build.VERSION.SDK_INT}")
            Log.i(TAG, "getCameraIdList=${cm.cameraIdList.joinToString(",")}")
            cm.cameraIdList.forEach { id ->
                val c = cm.getCameraCharacteristics(id)
                val facing = c.get(CameraCharacteristics.LENS_FACING)
                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                val normal = largest(map(context, id)?.getOutputSizes(ImageFormat.JPEG))
                val ultra = largest(maxResMap(context, id)?.getOutputSizes(ImageFormat.JPEG))
                val phys = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching { c.physicalCameraIds }.getOrNull()?.joinToString(",") ?: "?"
                } else "n/a"
                Log.i(
                    TAG,
                    "  id=$id facing=$facing focal=${focal?.joinToString()} " +
                        "JPEG最大=${normal?.let { "${it.width}x${it.height}" } ?: "?"} " +
                        "满分辨率=${ultra?.let { "${it.width}x${it.height}" } ?: "无"} physical=[$phys]"
                )
            }
            Log.i(TAG, "说明：${describe(context)}")
        } catch (t: Throwable) {
            Log.e(TAG, "logAll 失败", t)
        }
    }
}