package com.example.mpfor200.ui.glass

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.theme.Glass
import com.example.mpfor200.ui.theme.GlassRole
import com.example.mpfor200.ui.theme.Motion

/**
 * 液态玻璃表面注册表
 * ============================================================
 * Compose 只能描述"玻璃长什么样"，真正的折射 / 色散必须由原生 `LiquidGlassView`
 * 在窗口层完成（它要抓取整棵视图树的渲染结果做位移采样）。
 *
 * 因此把职责拆开：
 *   · Compose 侧：[LiquidGlassBox] 上报自己的窗口坐标 + 角色
 *   · 原生侧：MainActivity 监听本注册表，在 ComposeView 之上维护对应的
 *            LiquidGlassView（尺寸、圆角、折射参数按角色取值）
 *
 * 这样任意数量的玻璃表面都能复用同一套机制，而不是像改造前那样只硬编码
 * 底部导航 + 首页顶栏两个位置。
 */
data class GlassEntry(
    val id: String,
    val left: Int,
    val top: Int,
    val width: Int,
    val height: Int,
    val role: GlassRole,
    val cornerDp: Float,
    val visible: Boolean
)

object GlassRegistry {

    /** 原生折射层是否可用（API 33+ 且开关打开）。由 MainActivity 写入。 */
    @Volatile
    var nativeEnabled: Boolean = false

    /** 哪些角色交给原生层绘制；这些角色在 Compose 侧只留很薄的染色 */
    val nativeRoles: MutableSet<GlassRole> = java.util.Collections.synchronizedSet(mutableSetOf())

    private val entries = mutableStateMapOf<String, GlassEntry>()
    private var listener: ((List<GlassEntry>) -> Unit)? = null
    private var counter = 0

    fun nextId(): String = "glass-surface-${counter++}"

    fun attachListener(l: (List<GlassEntry>) -> Unit) {
        listener = l
        l(snapshot())
    }

    fun detachListener() {
        listener = null
    }

    fun snapshot(): List<GlassEntry> = entries.values.toList()

    fun update(entry: GlassEntry) {
        entries[entry.id] = entry
        listener?.invoke(snapshot())
    }

    fun remove(id: String) {
        if (entries.remove(id) != null) listener?.invoke(snapshot())
    }

    fun clear() {
        entries.clear()
        listener?.invoke(emptyList())
    }
}

/**
 * 液态玻璃容器。
 *
 * 视觉分两层：
 *   1. Compose 层（始终存在）：半透明染色 + 高光描边 + 顶部镜面反射渐变。
 *      API < 33 没有折射，但这层保证视觉语言一致；
 *   2. 原生层（API 33+）：LiquidGlassView 叠加折射 / 色散 / 边缘位移。
 *
 * 交互：按下时整体轻微内缩（spring）+ 镜面高光增强，模拟液体受压；
 * Material 3 的水波纹留给列表与非玻璃控件，二者不叠加以免观感杂乱。
 */
@Composable
fun LiquidGlassBox(
    role: GlassRole,
    modifier: Modifier = Modifier,
    cornerRadius: Dp? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    onClick: (() -> Unit)? = null,
    onClickLabel: String? = null,
    interactionSource: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable BoxScope.() -> Unit
) {
    val glassId = remember { GlassRegistry.nextId() }
    val params = Glass.of(role)
    // 原生层负责真实折射时，Compose 只铺一层极薄的染色 + 高光描边；
    // 否则 0.5+ 的白色会把折射彻底糊成一块实心胶囊（这正是"看不出玻璃"的原因）。
    val nativeActive = GlassRegistry.nativeEnabled && role in GlassRegistry.nativeRoles
    val veilAlpha = if (nativeActive) params.tintAlpha * 0.22f else params.tintAlpha
    val radius: Dp = cornerRadius ?: params.cornerRadius.dp
    val shape: Shape = RoundedCornerShape(radius)

    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && params.pressElastic) 0.975f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 900f),
        label = "glass_press_scale"
    )
    val specular by animateFloatAsState(
        targetValue = if (pressed) 1.9f else 1f,
        animationSpec = tween(Motion.fast),
        label = "glass_specular"
    )

    DisposableEffect(glassId) {
        onDispose { GlassRegistry.remove(glassId) }
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .onGloballyPositioned { coords ->
                val b = coords.boundsInWindow()
                GlassRegistry.update(
                    GlassEntry(
                        id = glassId,
                        left = b.left.toInt(),
                        top = b.top.toInt(),
                        width = b.width.toInt(),
                        height = b.height.toInt(),
                        role = role,
                        cornerDp = radius.value,
                        visible = b.width > 1f && b.height > 1f
                    )
                )
            }
            .clip(shape)
            .background(params.tint.copy(alpha = veilAlpha))
            .background(
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = (params.specularColor.alpha * specular).coerceAtMost(0.6f)),
                    0.35f to Color.White.copy(alpha = (params.specularColor.alpha * 0.25f * specular).coerceAtMost(0.3f)),
                    0.5f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.06f)
                )
            )
            .border(
                width = params.borderWidth.dp,
                brush = Brush.verticalGradient(
                    0f to params.borderColor,
                    0.45f to params.borderColor.copy(alpha = params.borderColor.alpha * 0.45f),
                    1f to params.borderColor.copy(alpha = params.borderColor.alpha * 0.7f)
                ),
                shape = shape
            )
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClickLabel = onClickLabel,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            )
            .padding(contentPadding)
    ) {
        content()
    }
}

/** 细线玻璃描边，用于叠在图片之上的角标 / 汉堡按钮 */
@Composable
fun GlassHairline(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp
) {
    val params = Glass.of(GlassRole.Action)
    Box(
        modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(params.tint.copy(alpha = params.tintAlpha))
            .border(0.9.dp, params.borderColor, RoundedCornerShape(cornerRadius))
    )
}

/** 供自定义绘制使用的镜面渐变 */
fun specularBrush(role: GlassRole): Brush {
    val p = Glass.of(role)
    return Brush.verticalGradient(
        0f to Color.White.copy(alpha = p.specularColor.alpha),
        0.4f to Color.White.copy(alpha = p.specularColor.alpha * 0.3f),
        1f to Color.Transparent
    )
}
