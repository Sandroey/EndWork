package com.example.mpfor200.imaging

/**
 * 一次拍摄的构图会话。
 *
 * 这是为了解决"一移动就重新构图"的体验问题：
 * 取景框必须在**第一次稳定**时就定下来，之后无论用户怎么移动，
 * 框都钉在原地，只更新"主体现在在哪"和"还差多少"。
 *
 * 规则：
 *   · 只有稳定度 ≥ [stableThreshold] 的连续 [framesToLock] 帧才允许锁定；
 *   · 锁定之后 [onReport] 永远返回 false（不再产生新的取景框）；
 *   · [reset] 用于"重新构图"或拍完一张。
 */
class ComposeSession(
    private val stableThreshold: Float = 0.62f,
    private val framesToLock: Int = 2
) {

    var framing: FramingSuggestion? = null
        private set

    var locked: Boolean = false
        private set

    private var streak = 0

    /**
     * 消费一帧报告。
     * @return true 表示"这一帧完成了锁定"，调用方应当据此提示用户
     */
    fun onReport(report: CompositionReport): Boolean {
        if (locked) return false
        if (report.stability < stableThreshold) {
            streak = 0
            return false
        }
        streak++
        if (streak < framesToLock) return false

        framing = report.framing
        locked = true
        streak = 0
        return true
    }

    fun reset() {
        framing = null
        locked = false
        streak = 0
    }
}