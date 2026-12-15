package com.example.mpfor200.ui.haptics

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import kotlin.math.roundToInt

/**
 * 全站统一线性马达触感反馈引擎（AppHaptics）。
 *
 * 三级硬件自适应（进程级缓存探测，零 IPC 抖动）：
 * 1. **Tier 1**：支持 `VibrationEffect.Composition` 原语的机型（Pixel/部分旗舰）—— 走原语组合；
 * 2. **Tier 2**：支持 `AMPLITUDE_CONTROL` 的线性马达机型（如本机 `motorola edge 70`）——
 *    走毫秒级精确振幅单脉冲/多段波形（6ms 微震棘轮、四连升调 AI 涟漪、双拍心跳点赞、双帘机械快门），
 *    配合 `USAGE_TOUCH` 自动遵循系统触感设置；
 * 3. **Tier 3**：老旧无振幅控制设备 —— 平滑回退到 `View.performHapticFeedback`。
 */
object AppHaptics {

    @Volatile private var initialized = false
    private var vibrator: Vibrator? = null
    private var hasAmplitude = false
    private var hasLowTick = false
    private var hasTick = false
    private var hasClick = false
    private var hasThud = false
    private var hasQuickRise = false

    @Volatile private var lastMicroTickMs = 0L

    private fun ensureInit(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appCtx = context.applicationContext
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                appCtx.getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator = if (vib?.hasVibrator() == true) vib else null
            hasAmplitude = vibrator?.hasAmplitudeControl() == true

            if (vibrator != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val v = vibrator!!
                val rSupport = runCatching {
                    v.arePrimitivesSupported(
                        VibrationEffect.Composition.PRIMITIVE_TICK,
                        VibrationEffect.Composition.PRIMITIVE_CLICK,
                        VibrationEffect.Composition.PRIMITIVE_QUICK_RISE
                    )
                }.getOrNull()
                if (rSupport != null && rSupport.size == 3) {
                    hasTick = rSupport[0]
                    hasClick = rSupport[1]
                    hasQuickRise = rSupport[2]
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val sSupport = runCatching {
                        v.arePrimitivesSupported(
                            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                            VibrationEffect.Composition.PRIMITIVE_THUD
                        )
                    }.getOrNull()
                    if (sSupport != null && sSupport.size == 2) {
                        hasLowTick = sSupport[0]
                        hasThud = sSupport[1]
                    }
                }
            }
            initialized = true
        }
    }

    private fun play(effect: VibrationEffect): Boolean {
        val v = vibrator ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_TOUCH)
                    .build()
                v.vibrate(effect, attrs)
            } else {
                v.vibrate(effect)
            }
            true
        }.getOrDefault(false)
    }

    private fun playOneShot(durationMs: Long, amplitude: Int): Boolean {
        if (!hasAmplitude) return false
        return play(VibrationEffect.createOneShot(durationMs, amplitude.coerceIn(1, 255)))
    }

    private fun playWaveform(timings: LongArray, amplitudes: IntArray): Boolean {
        if (!hasAmplitude) return false
        return play(VibrationEffect.createWaveform(timings, amplitudes, -1))
    }

    /**
     * 持续密集的轻微震动（表冠/拨盘棘轮质感）。
     * 内置最小间隔节流（默认 18ms），快速拖动时密集细腻而不糊成嗡鸣。
     */
    fun microTick(view: View, intensity: Float = 0.28f, minIntervalMs: Long = 18L) {
        val now = SystemClock.uptimeMillis()
        if (now - lastMicroTickMs < minIntervalMs) return
        lastMicroTickMs = now

        ensureInit(view.context)
        val clamped = intensity.coerceIn(0.12f, 0.72f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, clamped)
                .compose()
            if (play(effect)) return
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, (clamped * 0.85f).coerceIn(0.12f, 0.65f))
                .compose()
            if (play(effect)) return
        }
        // Tier 2：6ms 极短轻振幅微震（振幅 38..135 随 intensity 线性递增）
        val amp = (28f + clamped * 150f).roundToInt().coerceIn(36, 140)
        if (playOneShot(6L, amp)) return

        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            HapticFeedbackConstants.SEGMENT_FREQUENT_TICK
        } else {
            HapticFeedbackConstants.CLOCK_TICK
        }
        view.performHapticFeedback(flag)
    }

    /** 磁吸卡点（滑块归零、Tab 跨界、变焦切换） */
    fun detent(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.56f)
                .compose()
            if (play(effect)) return
        }
        if (playOneShot(9L, 128)) return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** 轻盈轻触（卡片、标签、返回按钮、次要图标） */
    fun lightTap(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.36f)
                .compose()
            if (play(effect)) return
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.34f)
                .compose()
            if (play(effect)) return
        }
        if (playOneShot(7L, 64)) return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** 清脆点击（主按钮、设置项、导航切换、菜单选项） */
    fun tap(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.46f)
                .compose()
            if (play(effect)) return
        }
        if (playOneShot(10L, 114)) return
        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    }

    /** 拨动开关（开启：升调双振扣合；关闭：干脆单振释放） */
    fun toggle(view: View, checked: Boolean) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClick) {
            val comp = VibrationEffect.startComposition()
            if (checked) {
                val lead = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTick) {
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                } else {
                    VibrationEffect.Composition.PRIMITIVE_TICK
                }
                comp.addPrimitive(lead, 0.28f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.58f, 22)
            } else {
                comp.addPrimitive(
                    if (hasTick) VibrationEffect.Composition.PRIMITIVE_TICK
                    else VibrationEffect.Composition.PRIMITIVE_CLICK,
                    0.42f
                )
            }
            if (play(comp.compose())) return
        }
        if (checked) {
            if (playWaveform(longArrayOf(0, 7, 22, 11), intArrayOf(0, 68, 0, 146))) return
        } else {
            if (playOneShot(8L, 92)) return
        }
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** 点赞心跳反馈（点赞：双拍心跳；取消：轻点一下） */
    fun like(view: View, liked: Boolean) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClick) {
            val comp = VibrationEffect.startComposition()
            if (liked) {
                val soft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTick) {
                    VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                } else {
                    VibrationEffect.Composition.PRIMITIVE_TICK
                }
                comp.addPrimitive(soft, 0.34f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.68f, 52)
            } else {
                comp.addPrimitive(
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTick)
                        VibrationEffect.Composition.PRIMITIVE_LOW_TICK
                    else VibrationEffect.Composition.PRIMITIVE_TICK,
                    0.26f
                )
            }
            if (play(comp.compose())) return
        }
        if (liked) {
            if (playWaveform(longArrayOf(0, 8, 52, 13), intArrayOf(0, 84, 0, 174))) return
        } else {
            if (playOneShot(7L, 56)) return
        }
        view.performHapticFeedback(
            if (liked) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK
        )
    }

    /** 液态水滴分离弹感（菜单水滴凝结拉断瞬间） */
    fun dropletPop(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasQuickRise && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.36f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.50f, 16)
                .compose()
            if (play(effect)) return
        }
        if (playWaveform(longArrayOf(0, 6, 16, 10), intArrayOf(0, 64, 0, 138))) return
        detent(view)
    }

    /** AI 波纹密集微震（进入 AI / 发送修图指令：4 连升调轻柔密集涟漪） */
    fun aiRipple(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasLowTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.18f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.26f, 24)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.36f, 24)
                .addPrimitive(
                    if (hasClick) VibrationEffect.Composition.PRIMITIVE_CLICK
                    else VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
                    0.46f,
                    26
                )
                .compose()
            if (play(effect)) return
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.22f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.34f, 26)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.46f, 26)
                .compose()
            if (play(effect)) return
        }
        if (playWaveform(
                longArrayOf(0, 6, 22, 6, 22, 7, 24, 10),
                intArrayOf(0, 44, 0, 68, 0, 96, 0, 134)
            )
        ) return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    /** 相机机械快门双帘反馈 */
    fun shutter(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClick) {
            val comp = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.78f)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasThud) {
                comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.46f, 36)
            } else if (hasTick) {
                comp.addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.42f, 36)
            }
            if (play(comp.compose())) return
        }
        if (playWaveform(longArrayOf(0, 12, 34, 9), intArrayOf(0, 192, 0, 112))) return
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    /** 重要操作确认（滑动确认完成、发布、保存、上拉返回触发） */
    fun confirm(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClick && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.44f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.76f, 44)
                .compose()
            if (play(effect)) return
        }
        if (playWaveform(longArrayOf(0, 9, 42, 14), intArrayOf(0, 106, 0, 196))) return
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    /** 长按唤起菜单 */
    fun longPress(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasClick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.62f)
                .compose()
            if (play(effect)) return
        }
        if (playOneShot(14L, 155)) return
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    /** 轻度错误/拒止提示（双连顿挫） */
    fun error(view: View) {
        ensureInit(view.context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && hasTick) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.52f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.52f, 58)
                .compose()
            if (play(effect)) return
        }
        if (playWaveform(longArrayOf(0, 12, 55, 12), intArrayOf(0, 145, 0, 145))) return
        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
    }
}
