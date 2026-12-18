package com.example.mpfor200.camera.pipeline

import com.example.mpfor200.camera.config.CaptureEngineMode
import kotlin.math.abs

/**
 * 标准拍摄模式下的自动路径决策。
 */
enum class AutoStandardPath(val id: String, val label: String) {
    SINGLE("single", "原生单拍"),
    FAST_HQ("fast_hq", "自动 HQ"),
    FAST_NIGHT("fast_night", "快速夜景")
}

/**
 * 低分辨率预览主体运动检测器：
 * 先通过粗搜索去除全局镜头平移（手抖/摇镜），再计算去除全局位移后的局部残差运动能量，
 * 用于在标准模式下判断是否应回落为高速单拍以冻结运动主体。
 */
class PreviewMotionTracker {

    private var prevW = 0
    private var prevH = 0
    private var prevLuma: FloatArray? = null
    private var emaLocalMotion = 0f
    private var lastUpdateMs = 0L
    private var sampleCount = 0

    @Volatile
    var localMotionScore: Float = 0f
        private set

    fun reset() {
        prevW = 0
        prevH = 0
        prevLuma = null
        emaLocalMotion = 0f
        lastUpdateMs = 0L
        sampleCount = 0
        localMotionScore = 0f
    }

    fun hasReliableSignal(nowMs: Long, maxAgeMs: Long = 1200L): Boolean =
        sampleCount >= 2 && lastUpdateMs > 0L && (nowMs - lastUpdateMs) <= maxAgeMs

    /**
     * 喂入低分辨率亮度帧（建议 48×36 ~ 80×60，[0..1] 归一化），返回局部主体运动分 [0..1]。
     */
    fun pushLumaFrame(luma: FloatArray, width: Int, height: Int, nowMs: Long): Float {
        if (width < 16 || height < 12 || luma.size < width * height) return localMotionScore
        val prev = prevLuma
        if (prev == null || prevW != width || prevH != height) {
            prevW = width
            prevH = height
            prevLuma = luma.copyOf(width * height)
            lastUpdateMs = nowMs
            sampleCount = 1
            return localMotionScore
        }

        // 1) 估计全局镜头平移 (dx, dy) ∈ [-4, 4]（步长 2 粗搜 + ±1 细化）
        val margin = 5
        var bestDx = 0
        var bestDy = 0
        var bestSad = Float.MAX_VALUE

        fun evalShift(dx: Int, dy: Int): Float {
            var sad = 0f
            var cnt = 0
            var y = margin
            while (y < height - margin) {
                val pRow = y * width
                val cRow = (y + dy) * width
                var x = margin
                while (x < width - margin) {
                    sad += abs(prev[pRow + x] - luma[cRow + x + dx])
                    cnt++
                    x += 2
                }
                y += 2
            }
            return if (cnt > 0) sad / cnt else 1f
        }

        for (dy in -4..4 step 2) {
            for (dx in -4..4 step 2) {
                val s = evalShift(dx, dy)
                if (s < bestSad) {
                    bestSad = s
                    bestDx = dx
                    bestDy = dy
                }
            }
        }
        val baseDx = bestDx
        val baseDy = bestDy
        for (dy in (baseDy - 1)..(baseDy + 1)) {
            for (dx in (baseDx - 1)..(baseDx + 1)) {
                val s = evalShift(dx, dy)
                if (s < bestSad) {
                    bestSad = s
                    bestDx = dx
                    bestDy = dy
                }
            }
        }

        // 2) 去除全局镜头位移后，统计超过噪声基底的局部变化占比（反映真实主体运动）
        var movedPixels = 0
        var totalPixels = 0
        var residualSum = 0f
        for (y in margin until height - margin) {
            val pRow = y * width
            val cRow = (y + bestDy) * width
            for (x in margin until width - margin) {
                val diff = abs(prev[pRow + x] - luma[cRow + x + bestDx])
                residualSum += diff
                if (diff > 0.085f) movedPixels++
                totalPixels++
            }
        }
        val movedRatio = if (totalPixels > 0) movedPixels.toFloat() / totalPixels else 0f
        val meanResidual = if (totalPixels > 0) residualSum / totalPixels else 0f
        val instantScore = (movedRatio * 1.6f + meanResidual * 1.8f).coerceIn(0f, 1f)

        emaLocalMotion = if (sampleCount <= 1) instantScore else (emaLocalMotion * 0.60f + instantScore * 0.40f)
        localMotionScore = emaLocalMotion

        prevLuma = luma.copyOf(width * height)
        lastUpdateMs = nowMs
        sampleCount++
        return localMotionScore
    }
}

/**
 * 标准拍摄自动决策器（带连续帧确认与回滞，防止临界光线下反复切换）。
 */
class AutoCaptureAdvisor(
    private val confirmFramesRequired: Int = 3
) {
    var currentPath: AutoStandardPath = AutoStandardPath.SINGLE
        private set

    private var candidatePath: AutoStandardPath = AutoStandardPath.SINGLE
    private var candidateStreak: Int = 0

    fun reset() {
        currentPath = AutoStandardPath.SINGLE
        candidatePath = AutoStandardPath.SINGLE
        candidateStreak = 0
    }

    fun update(
        telemetry: CameraExposureTelemetry,
        stability: StabilitySnapshot,
        subjectMotionScore: Float,
        hasFreshMotion: Boolean,
        meteringConverged: Boolean,
        manualExposure: Boolean,
        flashActive: Boolean,
        lensSettled: Boolean,
        zoomRatio: Float = 1f
    ): AutoStandardPath {
        // 显式手动曝光、闪光补光、测光未收敛/过期、缺少可靠运动信号、切镜头未稳、明显手抖或主体运动 -> 立即回落单拍
        val forceSingle = manualExposure ||
            flashActive ||
            !lensSettled ||
            !telemetry.hasLiveMetering ||
            !meteringConverged ||
            !hasFreshMotion ||
            stability.level == StabilityLevel.SHAKY ||
            subjectMotionScore > 0.18f

        if (forceSingle) {
            currentPath = AutoStandardPath.SINGLE
            candidatePath = AutoStandardPath.SINGLE
            candidateStreak = 0
            return currentPath
        }

        // 高倍率数字裁切时微抖放大，略提高静态门限
        val ev = telemetry.ev100
        val steadyEnoughForNight = stability.level == StabilityLevel.TRIPOD ||
            stability.level == StabilityLevel.STEADY ||
            (stability.level == StabilityLevel.HANDHELD && stability.angularSpeedRadSec < 0.14f && zoomRatio <= 3.5f)
        val steadyEnoughForHq = stability.level != StabilityLevel.SHAKY && stability.angularSpeedRadSec < 0.18f

        // 回滞区间：避免临界光线反复切换
        val h = 0.45f
        val desired = when (currentPath) {
            AutoStandardPath.SINGLE -> when {
                ev < 2.2f && steadyEnoughForNight && subjectMotionScore < 0.10f -> AutoStandardPath.FAST_NIGHT
                ev < 6.6f && steadyEnoughForHq && subjectMotionScore < 0.13f -> AutoStandardPath.FAST_HQ
                else -> AutoStandardPath.SINGLE
            }
            AutoStandardPath.FAST_HQ -> when {
                ev < 2.2f - h && steadyEnoughForNight && subjectMotionScore < 0.10f -> AutoStandardPath.FAST_NIGHT
                ev > 6.6f + h || !steadyEnoughForHq -> AutoStandardPath.SINGLE
                else -> AutoStandardPath.FAST_HQ
            }
            AutoStandardPath.FAST_NIGHT -> when {
                ev > 6.6f + h -> AutoStandardPath.SINGLE
                ev > 2.2f + h || !steadyEnoughForNight -> if (steadyEnoughForHq) AutoStandardPath.FAST_HQ else AutoStandardPath.SINGLE
                else -> AutoStandardPath.FAST_NIGHT
            }
        }

        if (desired == currentPath) {
            candidatePath = desired
            candidateStreak = 0
        } else if (desired == AutoStandardPath.SINGLE) {
            // 回落单拍仅需 2 帧确认（快速避险）
            if (candidatePath == desired) candidateStreak++ else {
                candidatePath = desired
                candidateStreak = 1
            }
            if (candidateStreak >= 2) {
                currentPath = AutoStandardPath.SINGLE
                candidateStreak = 0
            }
        } else {
            if (candidatePath == desired) candidateStreak++ else {
                candidatePath = desired
                candidateStreak = 1
            }
            if (candidateStreak >= confirmFramesRequired) {
                currentPath = desired
                candidateStreak = 0
            }
        }
        return currentPath
    }
}

/**
 * 相机当前硬件与运行能力快照，供 [CapturePlanResolver] 在一次快门时统一决策。
 */
data class CaptureCapabilities(
    val supportsUltraHdr: Boolean = false,
    val supportsHwHdrExt: Boolean = false,
    val supportsHwNightExt: Boolean = false,
    val supportsRawDual: Boolean = false,
    val supportsLiveVideo: Boolean = false,
    val cloudAvailable: Boolean = false
)

/**
 * 一次快门时冻结生成的统一拍摄计划：
 * 把「拍摄方式」「HDR 是否生效」「输出像素档」「实况封装」「是否允许云端/Agent」收口到单一不可变结构。
 */
data class CapturePlan(
    val engineMode: CaptureEngineMode,
    val autoStandardPath: AutoStandardPath,
    val nightTier: NightDurationMode,
    val hdrPreference: Boolean,
    val hdrEffective: Boolean,
    val hdrSuspendReason: String?,
    val requestedTier: Int,
    val effectiveTier: Int,
    val tierNote: String?,
    val livePhotoEnabled: Boolean,
    val allowCloudNight: Boolean,
    val allowAgent: Boolean
)

data class HdrToggleResolution(
    val hdrPreference: Boolean,
    val newEngineMode: CaptureEngineMode,
    val newRequestedTier: Int,
    val notice: String
)

object CapturePlanResolver {

    /**
     * 统一生成单次快门计划（同时驱动预览状态徽章与快门执行分支）。
     */
    fun resolve(
        engineMode: CaptureEngineMode,
        requestedTier: Int,
        hdrPreference: Boolean,
        nightTier: NightDurationMode,
        autoStandardPath: AutoStandardPath,
        capabilities: CaptureCapabilities,
        manualExposure: Boolean = false,
        burst30Active: Boolean = false,
        subjectMoving: Boolean = false,
        allowAutoDecision: Boolean = (engineMode == CaptureEngineMode.STANDARD)
    ): CapturePlan {
        // 0) 最高优先级：两亿超清模式（50MP / 200MP）独占执行，绝不被自动 HQ、夜景或智能处理打断
        if (engineMode == CaptureEngineMode.ULTRA_200MP) {
            val ultraTier = if (requestedTier == 50) 50 else 200
            return CapturePlan(
                engineMode = CaptureEngineMode.ULTRA_200MP,
                autoStandardPath = AutoStandardPath.SINGLE,
                nightTier = nightTier,
                hdrPreference = hdrPreference,
                hdrEffective = false,
                hdrSuspendReason = if (hdrPreference) "两亿超清输出 SDR，已暂停 HDR" else null,
                requestedTier = ultraTier,
                effectiveTier = ultraTier,
                tierNote = if (!capabilities.cloudAvailable) "未登录或离线，两亿超清需联网" else null,
                livePhotoEnabled = false,
                allowCloudNight = false,
                allowAgent = false
            )
        }

        val effectiveAutoPath = if (engineMode == CaptureEngineMode.STANDARD && allowAutoDecision) {
            autoStandardPath
        } else {
            AutoStandardPath.SINGLE
        }

        val isCloudSrTier = requestedTier == 50 || requestedTier == 200
        val isLocal32Tier = requestedTier == 32

        // 1) 像素档与拍摄方式解耦：按能力与画质规则决定实际输出像素档
        val effectiveTier: Int
        val tierNote: String?
        when {
            requestedTier == 0 -> {
                effectiveTier = 0
                tierNote = null
            }
            burst30Active -> {
                effectiveTier = 0
                tierNote = "高速连拍使用原生像素"
            }
            engineMode == CaptureEngineMode.FAST -> {
                effectiveTier = 0
                tierNote = "一瞬闪拍优先抓拍，已跳过 ${requestedTier}MP"
            }
            engineMode == CaptureEngineMode.LIVE -> {
                if (isLocal32Tier) {
                    effectiveTier = 32
                    tierNote = null
                } else {
                    effectiveTier = 0
                    tierNote = "实况优先交付动态照片，已跳过 ${requestedTier}MP"
                }
            }
            isCloudSrTier && subjectMoving -> {
                effectiveTier = 0
                tierNote = "主体移动，已跳过 ${requestedTier}MP"
            }
            isCloudSrTier && !capabilities.cloudAvailable -> {
                effectiveTier = 0
                tierNote = "未登录或离线，已跳过 ${requestedTier}MP"
            }
            engineMode == CaptureEngineMode.HQ_RAW && isCloudSrTier -> {
                effectiveTier = 0
                tierNote = "RAW 模式使用原生像素"
            }
            else -> {
                effectiveTier = requestedTier
                tierNote = null
            }
        }

        // 2) HDR 用户偏好 vs 实际生效状态与冲突暂挂规则
        val hdrEffective: Boolean
        val hdrSuspendReason: String?
        when {
            !hdrPreference -> {
                hdrEffective = false
                hdrSuspendReason = null
            }
            burst30Active -> {
                hdrEffective = false
                hdrSuspendReason = "连拍暂挂 HDR"
            }
            effectiveTier == 50 || effectiveTier == 200 -> {
                hdrEffective = false
                hdrSuspendReason = "${effectiveTier}MP 云端输出为 SDR，已暂停 HDR"
            }
            manualExposure -> {
                hdrEffective = false
                hdrSuspendReason = "手动曝光已暂停 HDR"
            }
            engineMode == CaptureEngineMode.FAST -> {
                hdrEffective = false
                hdrSuspendReason = "一瞬闪拍暂挂 HDR"
            }
            engineMode == CaptureEngineMode.NIGHT_ART -> {
                hdrEffective = false
                hdrSuspendReason = "夜景模式保持单条曝光控制"
            }
            engineMode == CaptureEngineMode.STANDARD && effectiveAutoPath == AutoStandardPath.FAST_NIGHT -> {
                hdrEffective = false
                hdrSuspendReason = "快速夜景暂停 HDR"
            }
            engineMode == CaptureEngineMode.LIVE -> {
                hdrEffective = capabilities.supportsUltraHdr
                hdrSuspendReason = if (hdrEffective) null else "实况流组合暂用 SDR 封面"
            }
            else -> {
                hdrEffective = true
                hdrSuspendReason = null
            }
        }

        // 3) 夜景云端权限与 Agent 自动上传屏蔽规则
        val allowCloudNight = engineMode == CaptureEngineMode.NIGHT_ART &&
            nightTier == NightDurationMode.CLOUD_10S &&
            capabilities.cloudAvailable &&
            capabilities.supportsRawDual

        // 3s 本地夜景与标准模式快速夜景必须屏蔽本次拍摄触发的自动云端增强和 Agent 上传
        val isLocalNightPath = (engineMode == CaptureEngineMode.NIGHT_ART && nightTier == NightDurationMode.LOCAL_3S) ||
            (engineMode == CaptureEngineMode.STANDARD && effectiveAutoPath == AutoStandardPath.FAST_NIGHT)
        val allowAgent = !isLocalNightPath &&
            effectiveTier != 50 && effectiveTier != 200 &&
            engineMode != CaptureEngineMode.FAST &&
            engineMode != CaptureEngineMode.LIVE &&
            !(engineMode == CaptureEngineMode.NIGHT_ART && capabilities.supportsHwNightExt)

        return CapturePlan(
            engineMode = engineMode,
            autoStandardPath = effectiveAutoPath,
            nightTier = nightTier,
            hdrPreference = hdrPreference,
            hdrEffective = hdrEffective,
            hdrSuspendReason = hdrSuspendReason,
            requestedTier = requestedTier,
            effectiveTier = effectiveTier,
            tierNote = tierNote,
            livePhotoEnabled = engineMode == CaptureEngineMode.LIVE,
            allowCloudNight = allowCloudNight,
            allowAgent = allowAgent
        )
    }

    /**
     * 用户在顶部栏主动点击 HDR 开关时的冲突处理：
     *  - 若当前 HDR 已生效，关闭用户偏好；
     *  - 若当前处于两亿超清 / 一瞬闪拍等直接冲突模式，主动点击会切回拍照模式并启用 HDR；
     *  - 若处于夜景/环境快速夜景等无直接切回冲突的暂挂状态，点击关闭偏好避免按钮卡死。
     */
    fun onUserToggleHdr(
        currentPreference: Boolean,
        currentEffective: Boolean,
        engineMode: CaptureEngineMode,
        requestedTier: Int
    ): HdrToggleResolution {
        if (currentPreference && currentEffective) {
            return HdrToggleResolution(
                hdrPreference = false,
                newEngineMode = engineMode,
                newRequestedTier = requestedTier,
                notice = "HDR 已关闭"
            )
        }
        val hasDirectConflict = engineMode == CaptureEngineMode.ULTRA_200MP ||
            engineMode == CaptureEngineMode.FAST ||
            requestedTier == 50 || requestedTier == 200
        if (currentPreference && !currentEffective && !hasDirectConflict) {
            return HdrToggleResolution(
                hdrPreference = false,
                newEngineMode = engineMode,
                newRequestedTier = requestedTier,
                notice = "HDR 已关闭"
            )
        }
        var nextEngine = engineMode
        var nextTier = requestedTier
        val reasons = mutableListOf<String>()

        if (nextEngine == CaptureEngineMode.ULTRA_200MP) {
            nextEngine = CaptureEngineMode.STANDARD
            nextTier = 0
            reasons += "已切回拍照模式以启用 HDR"
        } else {
            if (nextTier == 50 || nextTier == 200) {
                nextTier = 0
                reasons += "已切回原生像素以启用 HDR"
            }
            if (nextEngine == CaptureEngineMode.FAST) {
                nextEngine = CaptureEngineMode.STANDARD
                reasons += "已切回拍照模式以启用 HDR"
            }
        }
        val notice = if (reasons.isNotEmpty()) reasons.joinToString(" · ") else "HDR 已开启"
        return HdrToggleResolution(
            hdrPreference = true,
            newEngineMode = nextEngine,
            newRequestedTier = nextTier,
            notice = notice
        )
    }
}
