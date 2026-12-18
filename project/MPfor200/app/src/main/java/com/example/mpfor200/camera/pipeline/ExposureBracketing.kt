package com.example.mpfor200.camera.pipeline

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 多帧包围曝光中单帧的角色分工（Google HDR+ Bracketing & Night Sight 核心思想）。
 */
enum class ExposureFrameRole(val label: String) {
    /** 短曝光：保护霓虹/灯牌/天空高光不死白，冻结运动边缘 */
    SHORT_HIGHLIGHT("高光保护"),
    /** 基准曝光：最锐利中灰锚点与去鬼影主参考 */
    ANCHOR_MID("基准帧"),
    /** 长曝光：积聚暗部真实光子、大幅改善暗部信噪比 */
    LONG_SHADOW("暗部长曝")
}

/**
 * 夜景场景自适应预设分类（对应城市夜景 / 普通弱光 / 极暗环境 / 夜间人像 / 三脚架静置）。
 */
enum class NightSceneProfile(val label: String) {
    CITY_NIGHT("城市夜景"),
    LOW_LIGHT("弱光夜景"),
    EXTREME_DARK("极暗夜景"),
    NIGHT_PORTRAIT("夜间人像"),
    TRIPOD_LONG("三脚架长曝")
}

/**
 * 夜景处理档位（界面显示「3s」「10s」，对应端侧本地与端云协同两条处理路径）：
 *  - [LOCAL_3S]：本地采集、本地融合、本地显影（不受登录与联网状态影响）；
 *  - [CLOUD_10S]：端侧采集与线性融合 + 云端 v2 精细降彩噪显影（保留本地基线，云端过质量门槛才采用）。
 *
 * 两档共用基于场景（光线、稳定度、运动）的采集策略；旧版 AUTO / MAX 持久化配置统一迁移为 3s。
 */
enum class NightDurationMode(val id: String, val label: String, val desc: String) {
    LOCAL_3S("3s", "3s", "本地采集、融合与显影，离线可用且不触发自动云端上传"),
    CLOUD_10S("10s", "10s", "端侧采集与融合，云端精细降噪显影，不达标自动采用本地版本");

    companion object {
        fun fromStored(raw: String?): NightDurationMode = when (raw?.trim()?.uppercase()) {
            "10S", "CLOUD_10S" -> CLOUD_10S
            // 旧配置 AUTO / MAX 迁移为默认 3s
            "3S", "LOCAL_3S", "AUTO", "MAX", null, "" -> LOCAL_3S
            else -> LOCAL_3S
        }
    }
}

/**
 * 单帧物理曝光指令。
 *
 * @param role 帧角色（短曝保高光 / 基准锚点 / 长曝积暗部）
 * @param evOffset 相对当前自动测光（base）的目标 EV 偏移（如 -1.8f, 0f, +1.5f）
 * @param targetExposureNs 期望物理快门（纳秒），已按硬件范围钳位
 * @param targetIso 期望物理 ISO，已按硬件范围钳位
 * @param useManualSensor 是否使用 Camera2 手动传感器曝光；false 时回退到 AE 曝光补偿步进
 */
data class BracketShotSpec(
    val role: ExposureFrameRole,
    val evOffset: Float,
    val targetExposureNs: Long,
    val targetIso: Int,
    val useManualSensor: Boolean
) {
    /** 相对基准测光的理论曝光倍率 `2^evOffset` */
    fun relativeExposure(): Float = 2f.pow(evOffset)
}

/**
 * 自适应夜景长短曝光拍摄方案（融合 Google Night Sight + HDR+ Bracketing + Apple 夜景交互）。
 */
data class AdaptiveNightPlan(
    val profile: NightSceneProfile,
    val stability: StabilityLevel,
    val durationMode: NightDurationMode,
    val shots: List<BracketShotSpec>,
    val totalExposureSec: Float,
    val estimatedCaptureSec: Float,
    val toneBoost: Float
) {
    val frameCount: Int get() = shots.size
    val shortFrameCount: Int get() = shots.count { it.role == ExposureFrameRole.SHORT_HIGHLIGHT }
    val longFrameCount: Int get() = shots.count { it.role == ExposureFrameRole.LONG_SHADOW }
}

/**
 * 多帧包围曝光 HDR+ 方案（-EV / 0EV / +EV 协同）。
 */
data class HdrBracketPlan(
    val shots: List<BracketShotSpec>,
    val evSpanStops: Float,
    val estimatedCaptureSec: Float,
    val stability: StabilityLevel
) {
    val frameCount: Int get() = shots.size
}

/**
 * 自适应夜景长短曝光规划器：
 *
 * 解决传统"锁 AE 连拍"的本质痛点（8×1/30s = 仅 0.27s 有效进光，其余全耗在编解码等待）：
 *  1. 依据实时 EV100 + 四档陀螺仪稳定度 + 是否人像模式 + 自动/延长偏好，动态规划
 *     **短曝（保高光灯牌）+ 基准（锚点对齐）+ 长曝（降 ISO + 真正拉长单帧积分时间）**序列；
 *  2. 单帧拉长快门时，优先把多余曝光预算用于**降低 ISO**（减少传感器模拟增益噪声），
 *     同时在暗场给予物理 `+0.5 ~ +1.3 EV` 真实进光增益；
 *  3. 拍摄中途若陀螺仪检测到明显抖动，调用 [adaptShotForShake] 动态缩短剩余长曝帧快门，
 *     防止单帧严重运动拖影。
 */
object NightExposurePlanner {

    private const val MS = 1_000_000L

    fun plan(
        telemetry: CameraExposureTelemetry,
        stability: StabilityLevel,
        portraitMode: Boolean = false,
        durationMode: NightDurationMode = NightDurationMode.LOCAL_3S
    ): AdaptiveNightPlan {
        val ev100 = telemetry.ev100
        val profile = when {
            portraitMode -> NightSceneProfile.NIGHT_PORTRAIT
            stability == StabilityLevel.TRIPOD && ev100 < 4.8f -> NightSceneProfile.TRIPOD_LONG
            ev100 < 0.4f -> NightSceneProfile.EXTREME_DARK
            ev100 < 2.2f -> NightSceneProfile.LOW_LIGHT
            else -> NightSceneProfile.CITY_NIGHT
        }

        // 3s 和 10s 共用基于场景（光线、机身稳定度、人像）的采集策略
        val maxFactor = 1.0f

        // 1) 按场景与稳定度决定：单帧长曝上限、帧数组合（短/中/长）与暗部物理提亮目标
        val maxSingleShutterNs: Long
        val shortCount: Int
        val midCount: Int
        val longCount: Int
        val shortEv: Float
        val longEvBoost: Float
        val toneBoost: Float

        when (profile) {
            NightSceneProfile.NIGHT_PORTRAIT -> {
                // 人像必须控制单帧快门 ≤ 1/15s（抖动时 ≤ 1/25s），避免人脸微动拖影和鬼影
                maxSingleShutterNs = when (stability) {
                    StabilityLevel.SHAKY -> 40L * MS
                    StabilityLevel.HANDHELD -> 66L * MS
                    else -> 80L * MS
                }
                shortCount = 1
                midCount = 1
                longCount = ((if (stability == StabilityLevel.SHAKY) 2 else 3) * maxFactor).roundToInt().coerceIn(2, 5)
                shortEv = -1.4f
                longEvBoost = 0.55f
                toneBoost = 1.18f
            }

            NightSceneProfile.TRIPOD_LONG -> {
                // 三脚架静置：可放心使用 0.5s 单帧真长曝 + 1 帧短曝压高光
                maxSingleShutterNs = 500L * MS
                shortCount = 1
                midCount = 1
                longCount = if (ev100 < 0.5f) 4 else 3
                shortEv = -1.8f
                longEvBoost = if (ev100 < 0.5f) 1.25f else 0.85f
                toneBoost = if (ev100 < 0.5f) 1.32f else 1.18f
            }

            NightSceneProfile.EXTREME_DARK -> {
                // 极暗环境：手持控制 2.2~3.8s 快速完成，延长档再加帧
                maxSingleShutterNs = when (stability) {
                    StabilityLevel.SHAKY -> 66L * MS
                    StabilityLevel.HANDHELD -> 150L * MS
                    StabilityLevel.STEADY, StabilityLevel.TRIPOD -> 250L * MS
                }
                shortCount = 1
                midCount = 1
                val baseLong = when (stability) {
                    StabilityLevel.SHAKY -> 3
                    StabilityLevel.HANDHELD -> 4
                    else -> 5
                }
                longCount = (baseLong * maxFactor).roundToInt().coerceIn(3, 8)
                shortEv = -1.2f
                longEvBoost = 1.10f
                toneBoost = 1.42f
            }

            NightSceneProfile.LOW_LIGHT -> {
                // 普通弱光：5~6 帧（约 1.8~2.8s），流畅不卡手
                maxSingleShutterNs = when (stability) {
                    StabilityLevel.SHAKY -> 66L * MS
                    StabilityLevel.HANDHELD -> 125L * MS
                    StabilityLevel.STEADY, StabilityLevel.TRIPOD -> 200L * MS
                }
                shortCount = 1
                midCount = 1
                val baseLong = when (stability) {
                    StabilityLevel.SHAKY -> 2
                    StabilityLevel.HANDHELD -> 3
                    else -> 4
                }
                longCount = (baseLong * maxFactor).roundToInt().coerceIn(2, 6)
                shortEv = -1.5f
                longEvBoost = 0.80f
                toneBoost = 1.28f
            }

            NightSceneProfile.CITY_NIGHT -> {
                // 城市夜景：1.2~2.0s 快速出片，短曝保霓虹 + 长曝提建筑纹理
                maxSingleShutterNs = when (stability) {
                    StabilityLevel.SHAKY -> 50L * MS
                    StabilityLevel.HANDHELD -> 100L * MS
                    StabilityLevel.STEADY, StabilityLevel.TRIPOD -> 166L * MS
                }
                shortCount = 1
                midCount = 1
                val baseLong = when (stability) {
                    StabilityLevel.SHAKY -> 2
                    StabilityLevel.HANDHELD -> 3
                    else -> 3
                }
                longCount = (baseLong * maxFactor).roundToInt().coerceIn(2, 5)
                shortEv = -1.7f
                longEvBoost = 0.55f
                toneBoost = 1.18f
            }
        }

        // 安排顺序：先拍「基准锚点帧」（保证第一时间拿到清晰参考帧，即便用户提前结束也能立刻出片）
        // → 再拍「短曝高光保护帧」→ 最后连续拍「长曝光子积累帧」（同组曝光连续拍零切换等待）
        val shots = ArrayList<BracketShotSpec>(shortCount + midCount + longCount)
        val anchorSpec = buildShotSpec(
            telemetry = telemetry,
            role = ExposureFrameRole.ANCHOR_MID,
            evOffset = 0f,
            maxShutterNs = (maxSingleShutterNs / 2L).coerceAtLeast(33L * MS),
            preferLowerIso = true
        )
        repeat(midCount) { shots += anchorSpec }

        val shortSpec = buildShotSpec(
            telemetry = telemetry,
            role = ExposureFrameRole.SHORT_HIGHLIGHT,
            evOffset = shortEv,
            maxShutterNs = 33L * MS,
            preferLowerIso = false
        )
        repeat(shortCount) { shots += shortSpec }

        val longSpec = buildShotSpec(
            telemetry = telemetry,
            role = ExposureFrameRole.LONG_SHADOW,
            evOffset = longEvBoost,
            maxShutterNs = maxSingleShutterNs,
            preferLowerIso = true
        )
        repeat(longCount) { shots += longSpec }

        val totalExpSec = shots.sumOf { it.targetExposureNs.toDouble() }.toFloat() / 1_000_000_000f
        // 估算真实拍摄耗时：累计物理曝光时间 + 每帧约 90ms 读出开销 + 2 次曝光切换开销 120ms
        val estCaptureSec = (totalExpSec + shots.size * 0.095f + 0.24f).coerceIn(0.8f, 15.0f)

        return AdaptiveNightPlan(
            profile = profile,
            stability = stability,
            durationMode = durationMode,
            shots = shots,
            totalExposureSec = totalExpSec,
            estimatedCaptureSec = estCaptureSec,
            toneBoost = toneBoost
        )
    }

    /**
     * 拍摄中途动态防抖降速：若用户在长曝期间突然手抖，立即将剩余长曝单帧快门压缩到安全上限，
     * 同时按等曝光原则补偿 ISO，避免整帧拖影被门控丢弃。
     */
    fun adaptShotForShake(
        spec: BracketShotSpec,
        telemetry: CameraExposureTelemetry,
        currentStability: StabilityLevel
    ): BracketShotSpec {
        if (currentStability != StabilityLevel.SHAKY || spec.role != ExposureFrameRole.LONG_SHADOW) {
            return spec
        }
        val safeCapNs = telemetry.clampExposureNs(66L * MS)
        if (spec.targetExposureNs <= safeCapNs) return spec
        val ratio = spec.targetExposureNs.toDouble() / safeCapNs.toDouble()
        val compensatedIso = telemetry.clampIso((spec.targetIso * ratio).roundToInt())
        return spec.copy(
            targetExposureNs = safeCapNs,
            targetIso = compensatedIso
        )
    }

    /**
     * 将目标 EV 偏移分配到物理 (shutter, ISO)：
     *  - `preferLowerIso = true`（基准/长曝帧）：尽量先拉长快门至 `maxShutterNs`，
     *    把富余的光线用来把 ISO 压低（压低 1 档 ISO = 读出噪声和模拟噪声减半！）；
     *  - `preferLowerIso = false`（短曝高光保护帧）：优先压短快门冻结运动，再降低 ISO。
     */
    internal fun buildShotSpec(
        telemetry: CameraExposureTelemetry,
        role: ExposureFrameRole,
        evOffset: Float,
        maxShutterNs: Long,
        preferLowerIso: Boolean
    ): BracketShotSpec {
        val useManual = telemetry.supportsManualSensor && telemetry.hasLiveMetering
        val targetProduct = telemetry.baseExposureProduct * 2.0.pow(evOffset.toDouble())
        val hwMaxShutter = telemetry.clampExposureNs(maxShutterNs)

        val chosenExpNs: Long
        val chosenIso: Int

        if (preferLowerIso) {
            // 基准/长曝帧：优先拉长快门至 hwMaxShutter，把多余曝光预算用于压低 ISO 提升物理信噪比；
            // 若快门触及硬件上限，合理封顶 ISO 避免强行推到 ISO 18000+ 纯数字噪点涂抹。
            val idealExpForMinIsoNs = ((targetProduct / telemetry.minIso.coerceAtLeast(50)) * 1_000_000_000.0).toLong()
            val desiredExpNs = idealExpForMinIsoNs.coerceIn(
                telemetry.exposureNs.coerceAtMost(hwMaxShutter),
                hwMaxShutter
            )
            chosenExpNs = telemetry.clampExposureNs(desiredExpNs)
            val expSec = chosenExpNs / 1_000_000_000.0
            val isoCap = minOf(telemetry.maxIso, maxOf(telemetry.iso * 2, 6400))
            chosenIso = (targetProduct / expSec).roundToInt().coerceIn(telemetry.minIso, isoCap)
        } else {
            // 短曝高光保护帧：严格不高于基准 ISO！先缩短快门冻结运动，再降 ISO，绝不把短曝推成超高 ISO 噪点帧。
            val scaledExp = (telemetry.exposureNs * 2.0.pow(evOffset.toDouble())).toLong()
            chosenExpNs = telemetry.clampExposureNs(scaledExp.coerceAtMost(hwMaxShutter))
            val expSec = chosenExpNs / 1_000_000_000.0
            val isoCeiling = telemetry.iso.coerceIn(telemetry.minIso, telemetry.maxIso)
            chosenIso = (targetProduct / expSec).roundToInt().coerceIn(telemetry.minIso, isoCeiling)
        }

        return BracketShotSpec(
            role = role,
            evOffset = evOffset,
            targetExposureNs = chosenExpNs,
            targetIso = chosenIso,
            useManualSensor = useManual
        )
    }
}

/**
 * 多帧包围曝光 HDR+ 规划器（Google HDR+ Bracketing 思路）：
 *
 * - **常规手持（5 帧）**：`0EV × 2（基准锚点降噪）+ -2.0EV × 1（高光保护）+ +1.7EV × 2（暗部提亮）`
 * - **明显抖动（3 帧极速 HDR）**：`0EV × 1 + -1.8EV × 1 + +1.5EV × 1`（~0.6s 极速完成防糊）
 * - **三脚架静置（6 帧高宽容度）**：`0EV × 2 + -2.2EV × 2 + +2.0EV × 2`（覆盖 4.2+ 档包围动态范围）
 */
object HdrBracketPlanner {

    private const val MS = 1_000_000L

    fun plan(
        telemetry: CameraExposureTelemetry,
        stability: StabilityLevel
    ): HdrBracketPlan {
        // 根据光照与手持稳定度限制 +EV 帧的单帧最长快门，避免逆光室内拉长快门导致人物/树叶糊掉
        val longShutterCapNs = when (stability) {
            StabilityLevel.TRIPOD -> 500L * MS
            StabilityLevel.STEADY -> 125L * MS
            StabilityLevel.HANDHELD -> 66L * MS
            StabilityLevel.SHAKY -> 40L * MS
        }
        val anchorShutterCapNs = when (stability) {
            StabilityLevel.TRIPOD -> 250L * MS
            StabilityLevel.STEADY -> 66L * MS
            else -> 40L * MS
        }

        val underEv: Float
        val overEv: Float
        val anchorCount: Int
        val underCount: Int
        val overCount: Int

        when (stability) {
            StabilityLevel.SHAKY -> {
                underEv = -1.8f
                overEv = 1.4f
                anchorCount = 1
                underCount = 1
                overCount = 1
            }
            StabilityLevel.TRIPOD -> {
                underEv = -2.2f
                overEv = 2.0f
                anchorCount = 2
                underCount = 2
                overCount = 2
            }
            else -> {
                // 充足日光下高光极易溢出，-2.0EV 重点压高光；暗室内外逆光适当加大 +EV
                underEv = if (telemetry.sceneTier == SceneTier.DAYLIGHT) -2.2f else -1.8f
                overEv = if (telemetry.sceneTier == SceneTier.DAYLIGHT) 1.5f else 1.8f
                anchorCount = 2
                underCount = 1
                overCount = 2
            }
        }

        val shots = ArrayList<BracketShotSpec>(anchorCount + underCount + overCount)
        val anchor = NightExposurePlanner.buildShotSpec(
            telemetry = telemetry,
            role = ExposureFrameRole.ANCHOR_MID,
            evOffset = 0f,
            maxShutterNs = anchorShutterCapNs,
            preferLowerIso = true
        )
        val under = NightExposurePlanner.buildShotSpec(
            telemetry = telemetry,
            role = ExposureFrameRole.SHORT_HIGHLIGHT,
            evOffset = underEv,
            maxShutterNs = 20L * MS,
            preferLowerIso = false
        )
        val over = NightExposurePlanner.buildShotSpec(
            telemetry = telemetry,
            role = ExposureFrameRole.LONG_SHADOW,
            evOffset = overEv,
            maxShutterNs = longShutterCapNs,
            preferLowerIso = true
        )

        repeat(anchorCount) { shots += anchor }
        repeat(underCount) { shots += under }
        repeat(overCount) { shots += over }

        val totalExpSec = shots.sumOf { it.targetExposureNs.toDouble() }.toFloat() / 1_000_000_000f
        val estSec = (totalExpSec + shots.size * 0.11f + 0.25f).coerceIn(0.45f, 6.0f)

        return HdrBracketPlan(
            shots = shots,
            evSpanStops = overEv - underEv,
            estimatedCaptureSec = estSec,
            stability = stability
        )
    }
}
