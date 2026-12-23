package com.example.mpfor200.ui.glass.sweep

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity

/**
 * 新页面上的波层。
 *
 * 它画在真页面**上面**，只负责"旧的一帧怎么碎掉"：
 *   · 波前之外 —— 是按下那一刻的截图，被折弯、被模糊、被染色
 *   · 波前之内 —— 快照退场，露出下面真实的 AI 页
 *
 * 所以这个组件永远不需要知道新页面长什么样，也不用等它画完。
 * 第一帧就把整屏盖住（p=0 时整屏都是快照），AI 页的冷启动空窗被藏掉了。
 */
@Composable
fun SweepRing(
    frame: SweepFrame,
    modifier: Modifier = Modifier,
    durationMs: Int = WaveSpec.DURATION_MS,
    onFinished: () -> Unit
) {
    val density = LocalDensity.current.density
    val scheme = MaterialTheme.colorScheme
    val colors = remember(scheme) { SweepPalette.tonalRamp(scheme) }
    val rimColor = remember(scheme) { SweepPalette.rim(scheme) }
    // shader 编译失败（个别驱动会）不能让整个页面崩：直接放弃这一波，页面照常
    val painter = remember(frame, colors, rimColor) {
        runCatching { SweepPainter(frame, colors, rimColor, density) }.getOrNull()
    }
    if (painter == null) {
        LaunchedEffect(frame) { onFinished() }
        return
    }
    val progress = remember(frame) { Animatable(0f) }

    LaunchedEffect(frame) {
        // 让新页面先完成一次布局和绘制，再起波；否则环里露出的是没排版的内容
        withFrameNanos { }
        progress.animateTo(1f, tween(durationMs, easing = LinearEasing))
        onFinished()
    }

    Canvas(modifier.fillMaxSize()) {
        val p = progress.value
        painter.prepare(p)

        // 整屏都可能是"旧页"（环**外**全是），所以不能按环的外接矩形裁 ——
        // 越裁越少，正好把该画旧页的那一大片裁掉。透明区域交给 shader 输出 alpha=0。
        drawIntoCanvas { canvas -> painter.drawTo(canvas.nativeCanvas) }
    }
}

/**
 * 挂在页面上的一层：有交接物就播，没有就什么都不做（比如从别处进来的 AI 页）。
 *
 * [initialFrame] 是关键：调用方在 `onCreate` 里就把快照取到手、并设成窗口背景，
 * 这样**第一帧**就有波层压着。靠 `LaunchedEffect` 去取会晚一帧 ——
 * 那一帧里 AI 页是露着的，用户看到的就是"闪一下"。
 */
@Composable
fun SweepHost(
    initialFrame: SweepFrame? = null,
    externalFrame: SweepFrame? = null,
    durationMs: Int = WaveSpec.DURATION_MS,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {},
    content: @Composable () -> Unit
) {
    var frame by remember { mutableStateOf(initialFrame) }

    LaunchedEffect(externalFrame) {
        if (externalFrame != null) {
            val prev = frame
            frame = externalFrame
            if (prev != null && prev !== externalFrame) prev.recycle()
        }
    }

    LaunchedEffect(Unit) {
        if (frame != null) return@LaunchedEffect
        // 兜底：按下时没抓到（比如手点得太快），这里再等等
        if (SweepLaunch.isBusy()) frame = SweepHandoff.await(700)
    }

    Box(modifier.fillMaxSize()) {
        content()

        val current = frame
        if (current != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                key(current) {
                    SweepRing(
                        frame = current,
                        durationMs = durationMs,
                        onFinished = {
                            // 先通知外面（通常是把窗口背景从旧截图换成页面色），再回收位图
                            onFinished()
                            frame = null
                            current.recycle()
                        }
                    )
                }
            } else {
                // 没有 RuntimeShader 的机器：不播，直接放行（和网页无 WebGL2 时的降级一致）
                LaunchedEffect(current) {
                    frame = null
                    current.recycle()
                    onFinished()
                }
            }
        }
    }
}