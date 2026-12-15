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

    private val recent = ArrayDeque<CompositionReport>()

    /** 先确认画面和主体都稳定，再用窗口内实际出现过的候选做多数表决。 */
    fun onReport(report: CompositionReport): Boolean {
        if (locked) return false
        if (!report.hasDetail || !report.stability.isFinite() || report.stability < stableThreshold) {
            recent.clear()
            return false
        }
        val first = recent.firstOrNull()
        val people = first?.portrait
        if (people != null && (report.portrait == null || !people.consistentWith(report.portrait, 0.045f))) {
            recent.clear()
        }
        if (first != null && (first.width != report.width || first.height != report.height ||
            kotlin.math.hypot(first.subjectX - report.subjectX, first.subjectY - report.subjectY) > 0.055f)) {
            recent.clear()
        }
        recent.addLast(report)
        if (recent.size < framesToLock) return false

        val choices = recent.mapNotNull { it.framing }
        fun votes(f: FramingSuggestion) = choices.count {
            kotlin.math.hypot(it.centerX - f.centerX, it.centerY - f.centerY) < 0.045f &&
                kotlin.math.abs(it.width - f.width) < 0.075f
        }
        framing = choices.maxByOrNull(::votes)?.takeIf { votes(it) > recent.size / 2 }
        locked = true
        recent.clear()
        return true
    }

    fun reset() {
        framing = null
        locked = false
        recent.clear()
    }
}
