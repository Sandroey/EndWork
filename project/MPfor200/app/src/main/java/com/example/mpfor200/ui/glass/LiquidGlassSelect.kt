package com.example.mpfor200.ui.glass

import android.graphics.RenderEffect
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawPlainBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.effect
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

@Immutable
data class LiquidSelectOption<T>(
    val value: T,
    val label: String,
    val icon: ImageVector? = null
)

@Immutable
data class LiquidMenuAction(
    val label: String,
    val icon: ImageVector,
    val tint: Color? = null,
    val selected: Boolean? = null,
    val onClick: () -> Unit
)

/**
 * AGSL 液态融合水滴（Metaball）玻璃着色器：
 *  - 用平滑并集 smin(sdRoundBox(trigger), sdRoundBox(menu), smoothK) 将触发胶囊与正在凝结分离的下拉水滴
 *    融合为同一团实时折射的液态玻璃；
 *  - 拉伸期（liquidPhase 高）呈现晶莹高折射、强菲涅尔光泽与彩虹色散的水滴液桥；
 *  - 颈桥拉断后，下拉水滴在缓慢摊开的过程中平滑过渡为磨砂玻璃卡片（Card frost + 细高光边 + 轻投影）。
 */
private const val MetaballSelectShaderString = """
uniform shader content;

uniform float2 offset;
uniform float4 rectA;
uniform float radiusA;
uniform float4 rectB;
uniform float radiusB;
uniform float smoothK;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float dispersion;
uniform float frostTintAlpha;
uniform float liquidGloss;
uniform float4 tintColor;
uniform float isDark;
uniform float shadowStrength;
uniform float shadowBlur;
uniform float shadowOffsetY;

float sdRoundBox(float2 p, float4 rect, float r) {
    float2 q = abs(p - rect.xy) - (rect.zw - float2(r));
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float smin(float a, float b, float k) {
    if (k <= 0.001) return min(a, b);
    float h = max(k - abs(a - b), 0.0) / k;
    return min(a, b) - h * h * k * 0.25;
}

float evalSDF(float2 p) {
    float dA = sdRoundBox(p, rectA, radiusA);
    float dB = sdRoundBox(p, rectB, radiusB);
    return smin(dA, dB, smoothK);
}

half4 main(float2 coord) {
    float2 p = coord + offset;
    float dA = sdRoundBox(p, rectA, radiusA);
    float dB = sdRoundBox(p, rectB, radiusB);
    float d = smin(dA, dB, smoothK);

    // 柔和外投影：主菜单下方更有层次，触发按钮下方更克制轻盈
    float2 sp = p - float2(0.0, shadowOffsetY);
    float dShadowA = sdRoundBox(sp, rectA, radiusA);
    float dShadowB = sdRoundBox(sp, rectB, radiusB);
    float dShadow = smin(dShadowA, dShadowB, smoothK);
    float bWeight = smoothstep(-20.0, 20.0, dA - dB);
    float localStrength = mix(shadowStrength * 0.42, shadowStrength, bWeight);
    float sAlpha = smoothstep(shadowBlur, 0.0, max(dShadow, 0.0)) * localStrength;
    half4 shadowCol = half4(0.0, 0.0, 0.0, half(sAlpha));

    if (d > 1.2) {
        return shadowCol;
    }

    // 精确数值梯度：沿触发胶囊、凹弧液桥、下拉水滴各处连续平滑
    float eps = 1.2;
    float2 grad = normalize(float2(
        evalSDF(p + float2(eps, 0.0)) - evalSDF(p - float2(eps, 0.0)),
        evalSDF(p + float2(0.0, eps)) - evalSDF(p - float2(0.0, eps))
    ) + float2(1e-5, 0.0));

    float depth = max(-d, 0.0);
    float edgeT = clamp(1.0 - depth / max(refractionHeight, 1.0), 0.0, 1.0);
    float lensCurve = 1.0 - sqrt(max(0.0, 1.0 - edgeT * edgeT));

    // 边缘光学折射 + RGB 色散
    float2 shift = -grad * (lensCurve * refractionAmount);
    float ca = lensCurve * dispersion * 4.2;
    half4 cR = content.eval(coord + shift - grad * ca);
    half4 cG = content.eval(coord + shift);
    half4 cB = content.eval(coord + shift + grad * ca);
    half3 refracted = half3(cR.r, cG.g, cB.b);

    // 液滴通透态 → 磨砂卡片态平滑过渡
    half3 tinted = mix(refracted, half3(tintColor.rgb), half(frostTintAlpha));

    // 菲涅尔高光集中在玻璃外缘，避免中心泛白发雾，保持高度通透的水晶质感
    float2 lightDir = normalize(float2(-0.40, -0.92));
    float topLight = max(dot(-grad, lightDir), 0.0);
    float fresnel = pow(edgeT, 3.6) * (0.25 + 0.75 * topLight);
    float rimLine = smoothstep(2.0, 0.0, depth);
    float bottomBounce = pow(edgeT, 3.8) * max(dot(grad, lightDir), 0.0) * 0.30;

    float glossBoost = 1.0 + 0.45 * liquidGloss;
    float specPower = mix(0.55, 0.36, isDark) * glossBoost;
    float rimPower = mix(0.72, 0.46, isDark) * glossBoost;
    half3 glassRgb = tinted
        + half3(1.0) * half((fresnel * specPower + bottomBounce * 0.36 + rimLine * rimPower) * 0.48);

    // 边缘极轻内阴影勾勒液滴轮廓，不压暗中心通透感
    float innerEdge = smoothstep(4.2, 0.0, depth) * (1.0 - topLight)
        * mix(0.08, 0.18, isDark) * (0.85 + 0.40 * liquidGloss);
    glassRgb = max(glassRgb - half3(innerEdge), half3(0.0));

    float mask = smoothstep(0.85, -0.85, d);
    return mix(shadowCol, half4(glassRgb, 1.0), half(mask));
}
"""

private fun smoothStep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

private fun easeOutCubic(t: Float): Float {
    val c = t.coerceIn(0f, 1f)
    val inv = 1f - c
    return 1f - inv * inv * inv
}

private fun easeOutBackSoft(t: Float, overshoot: Float = 0.72f): Float {
    val c = t.coerceIn(0f, 1f)
    val c1 = overshoot
    val c3 = c1 + 1f
    val m = c - 1f
    return 1f + c3 * m * m * m + c1 * m * m
}

/**
 * 液态玻璃下拉选择器的触发胶囊（位于设置行右侧）。
 */
@Composable
fun LiquidGlassSelectTrigger(
    label: String,
    expanded: Boolean,
    snapJolt: Float,
    morphActive: Boolean,
    onClick: () -> Unit,
    onPositioned: (LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null
) {
    val dark = AppColor.isDark
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 620f),
        label = "select_trigger_press"
    )
    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 320f),
        label = "select_chevron"
    )
    val pillShape = remember { RoundedCornerShape(percent = 50) }
    val bgColor = if (dark) {
        Color.White.copy(alpha = 0.09f)
    } else {
        Color.Black.copy(alpha = 0.045f)
    }
    val borderBrush = Brush.verticalGradient(
        0f to if (dark) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.88f),
        1f to if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.10f)
    )

    Row(
        modifier = modifier
            .onGloballyPositioned(onPositioned)
            .graphicsLayer {
                alpha = if (morphActive) 0f else 1f
                scaleX = pressScale
                scaleY = pressScale
            }
            .height(34.dp)
            .widthIn(min = 96.dp)
            .clip(pillShape)
            .background(bgColor)
            .border(0.8.dp, borderBrush, pillShape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TriggerInnerContent(
            label = label,
            leadingIcon = leadingIcon,
            active = expanded,
            chevronRot = chevronRot
        )
    }
}

@Composable
private fun TriggerInnerContent(
    label: String,
    leadingIcon: ImageVector?,
    active: Boolean,
    chevronRot: Float
) {
    if (leadingIcon != null) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = AppColor.accent,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))
    }
    Text(
        text = label,
        fontSize = 13.5.sp,
        fontWeight = FontWeight.Medium,
        color = if (active) AppColor.accent else AppColor.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
    Spacer(Modifier.width(4.dp))
    Icon(
        imageVector = Icons.Rounded.KeyboardArrowDown,
        contentDescription = null,
        tint = if (active) AppColor.accent else AppColor.textMuted,
        modifier = Modifier
            .size(18.dp)
            .graphicsLayer { rotationZ = chevronRot }
    )
}

/**
 * 液态玻璃下拉选择器浮层（四段细腻液态水滴分离 + 缓慢摊开成磨砂卡片 + 逐帧逆播融回）。
 *
 * 时间轴（线性 860ms 展开 / 580ms 逆播收起，确保每一段都能被肉眼清晰欣赏）：
 *  - Stage 1（0.00 → 0.16）：蓄力凝滴 —— 圆润小水滴从按钮底腹鼓出，二者融成饱满梨形液滴；
 *  - Stage 2（0.16 → 0.50）：细腻拉丝 —— 紧凑水滴缓缓下滑，凹弧液桥在张力下清晰拉长、收细至晶莹细丝；
 *  - Stage 3（≈ 0.50）：临界拉断 —— 液丝清脆断开并触发震动，按钮向上轻弹、水滴向下承接弹性惯性；
 *  - Stage 4（0.50 → 0.94）：缓缓摊开 —— 脱离后的水滴像落在玻璃上的水珠般平滑舒展变宽变高，
 *    材质从清澈高折射液滴柔化为磨砂玻璃卡片，各选项按顺序涟漪浮现。
 */
@Composable
fun <T> LiquidGlassSelectPopup(
    expanded: Boolean,
    anchorBounds: Rect?,
    backdrop: LayerBackdrop,
    options: List<LiquidSelectOption<T>>,
    selectedValue: T,
    selectedLabel: String,
    selectedIcon: ImageVector?,
    onSelect: (T) -> Unit,
    onToggleTrigger: () -> Unit,
    onDismiss: () -> Unit,
    onMorphActiveChange: (Boolean) -> Unit,
    onSnapJoltChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    menuWidth: Dp = 184.dp,
    guidedOptionValue: T? = null,
    guidedOptionModifier: Modifier = Modifier,
    onGuidedMenuPositioned: ((LayoutCoordinates?) -> Unit)? = null,
    onGuidedOptionPositioned: ((LayoutCoordinates?, Boolean) -> Unit)? = null,
    onMenuSettledChange: ((Boolean) -> Unit)? = null
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val dark = AppColor.isDark
    val pageBg = AppColor.background
    val surfaceBase = AppColor.backgroundElevated
    val supportsMetaball = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    // 用 LinearEasing 精确驱动四段物理时间轴，不让前端缓动把水滴分离阶段压缩掉
    val progressAnim = remember { Animatable(0f) }
    var snapHapticFired by remember { mutableStateOf(false) }

    LaunchedEffect(expanded) {
        if (expanded) {
            snapHapticFired = false
            progressAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 860, easing = LinearEasing)
            )
        } else if (progressAnim.value > 0.001f) {
            progressAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 580, easing = LinearEasing)
            )
        }
    }

    val p = progressAnim.value
    val isActive = p > 0.004f && anchorBounds != null
    LaunchedEffect(isActive) {
        onMorphActiveChange(isActive)
    }
    val menuSettled = expanded && p >= 0.99f
    LaunchedEffect(menuSettled) {
        onMenuSettledChange?.invoke(menuSettled)
    }

    val snapPoint = 0.50f
    LaunchedEffect(p, expanded) {
        if (expanded && !snapHapticFired && p >= snapPoint) {
            snapHapticFired = true
            AppHaptics.dropletPop(view)
        }
    }

    // 颈桥拉断后的双向阻尼果冻回弹（jolt）
    val jolt = remember(p) {
        if (p <= snapPoint) {
            0f
        } else {
            val dt = ((p - snapPoint) / (1f - snapPoint)).coerceIn(0f, 1f)
            (sin(dt * PI * 2.6).toFloat() * exp(-dt * 4.2f)).coerceIn(-0.4f, 1f)
        }
    }
    LaunchedEffect(jolt) {
        onSnapJoltChange(jolt)
    }

    val bounds = anchorBounds
    if (p <= 0.004f || bounds == null) return

    val itemHeight = 46.dp
    val menuVerticalPad = 6.dp
    val menuFullHeightDp = itemHeight * options.size + menuVerticalPad * 2
    // 略微拉大脱离间隙（18dp），给液态凹弧颈桥留足舒展拉丝的视觉空间
    val gapDp = 18.dp

    val menuFullW = with(density) { menuWidth.toPx() }
    val menuFullH = with(density) { menuFullHeightDp.toPx() }
    val gapPx = with(density) { gapDp.toPx() }
    val marginPx = with(density) { 16.dp.toPx() }
    val shadowMarginPx = with(density) { 30.dp.toPx() }

    // ---------- Stage 1 & 2：凝滴 + 细腻拉丝（p = 0.00 .. 0.50） ----------
    // 拉伸期触发胶囊底部略微受张力下坠；拉断瞬间向上轻盈反冲
    val pullDownTension = if (p < snapPoint) {
        sin((p / snapPoint) * PI).toFloat()
    } else {
        0f
    }
    val pullDownPx = pullDownTension * with(density) { 3.2.dp.toPx() }
    val triggerShiftY = pullDownPx - with(density) { 4.2.dp.toPx() } * jolt
    val triggerW = anchorBounds.width * (1f - 0.03f * pullDownTension + 0.04f * jolt)
    val triggerH = anchorBounds.height * (1f + 0.05f * pullDownTension - 0.05f * jolt)
    val triggerCX = anchorBounds.left + anchorBounds.width * 0.5f
    val triggerCY = anchorBounds.top + anchorBounds.height * 0.5f + triggerShiftY

    // 水滴脱离位移：在 0.02..0.58 平滑下拉穿过间隙，脱离后微弹落位
    val dropMoveT = smoothStep(0.02f, 0.56f, p)
    val targetTop = anchorBounds.bottom + gapPx
    val curTop = anchorBounds.top + (targetTop - anchorBounds.top) * dropMoveT +
        with(density) { 6.5.dp.toPx() } * jolt

    // ---------- Stage 4：脱离后再缓缓展开摊开（p = 0.44 .. 0.92） ----------
    // 拉丝期保持紧凑小水滴体态（约触发按钮的 76%→102% 宽、34dp→54dp 高）；
    // 颈桥拉断后，像水珠落到玻璃上一样先横向舒展、稍滞后纵向铺开，呈现“慢慢摊开”的柔滑节奏
    val budW = anchorBounds.width * 0.74f
    val budH = with(density) { 32.dp.toPx() }
    val detachW = anchorBounds.width * 1.04f
    val detachH = with(density) { 54.dp.toPx() }

    val preSpreadT = smoothStep(0.04f, 0.48f, p)
    val spreadWT = easeOutBackSoft(((p - 0.44f) / 0.44f).coerceIn(0f, 1f), overshoot = 0.55f)
    val spreadHT = easeOutBackSoft(((p - 0.48f) / 0.46f).coerceIn(0f, 1f), overshoot = 0.48f)

    val rawW = if (p < 0.44f) {
        budW + (detachW - budW) * preSpreadT
    } else {
        detachW + (menuFullW - detachW) * spreadWT
    }
    val rawH = if (p < 0.48f) {
        budH + (detachH - budH) * smoothStep(0.06f, 0.48f, p)
    } else {
        detachH + (menuFullH - detachH) * spreadHT
    }

    val curW = (rawW * (1f - 0.025f * jolt)).coerceAtLeast(with(density) { 28.dp.toPx() })
    val curH = (rawH * (1f + 0.038f * jolt)).coerceAtLeast(with(density) { 28.dp.toPx() })

    // 凝滴拉丝期：水滴中心紧贴触发按钮正下方拉出；
    // 脱离摊开期：平滑向右对齐至最终卡片边界，摊开轨迹自然不突兀
    val alignedLeft = (anchorBounds.right - curW).coerceAtLeast(marginPx)
    val centeredLeft = (triggerCX - curW * 0.5f).coerceAtLeast(marginPx)
    val alignBlend = easeOutCubic(((p - 0.44f) / 0.42f).coerceIn(0f, 1f))
    val menuLeft = centeredLeft + (alignedLeft - centeredLeft) * alignBlend
    val menuCX = menuLeft + curW * 0.5f
    val menuCY = curTop + curH * 0.5f

    // 圆角由饱满圆水滴（半高圆角）缓缓舒展为卡片圆角（20dp）
    val cornerSpread = easeOutCubic(((p - 0.46f) / 0.44f).coerceIn(0f, 1f))
    val dropletRadiusPx = minOf(curW, curH) * 0.5f
    val cardRadiusPx = with(density) { 20.dp.toPx() }
    val curCornerPx = (dropletRadiusPx + (cardRadiusPx - dropletRadiusPx) * cornerSpread)
        .coerceAtMost(minOf(curW, curH) * 0.5f)
    val curCornerDp = with(density) { curCornerPx.toDp() }

    // smoothK：饱满的液态融合颈桥，0.00..0.12 蓄力增大，0.12..0.38 保持丰满凹弧液桥，0.38..0.50 细腻拉细至拉断
    val maxKPx = with(density) { 44.dp.toPx() }
    val smoothKPx = when {
        p >= snapPoint -> 0f
        p < 0.10f -> maxKPx * smoothStep(0f, 0.10f, p)
        p < 0.36f -> {
            val t = (p - 0.10f) / 0.26f
            maxKPx * (1f - 0.24f * t)
        }
        else -> {
            val t = ((p - 0.36f) / (snapPoint - 0.36f)).coerceIn(0f, 1f)
            val remain = 1f - t.pow(1.65f)
            maxKPx * 0.76f * remain
        }
    }

    // 材质渐变：拉丝脱离期近乎零雾纯水晶折射（0dp 模糊 + 极低底色）；
    // 摊开后保持高通透轻磨砂液态玻璃（5.5dp 轻柔模糊 + 18%~24% 底色），清晰透出下方开关与卡片轮廓
    val frostBlend = smoothStep(0.48f, 0.94f, p)
    val liquidGloss = 1f - frostBlend
    val blurDp = 5.5f * frostBlend
    val refractHeightDp = 21f - 7f * frostBlend
    val refractAmountDp = 24f - 9f * frostBlend
    val dispersionStrength = 1.55f - 0.85f * frostBlend
    val frostTintAlpha = if (dark) {
        0.04f + 0.20f * frostBlend
    } else {
        0.02f + 0.16f * frostBlend
    }

    val chevronRot by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 320f),
        label = "select_overlay_chevron"
    )

    val overlayLeft = (minOf(anchorBounds.left, menuLeft) - shadowMarginPx).coerceAtLeast(0f)
    val overlayTop = (anchorBounds.top - shadowMarginPx).coerceAtLeast(0f)
    val overlayRight = maxOf(anchorBounds.right, menuLeft + curW) + shadowMarginPx
    val overlayBottom = maxOf(anchorBounds.bottom, curTop + curH) + shadowMarginPx
    val overlayW = (overlayRight - overlayLeft).coerceAtLeast(1f)
    val overlayH = (overlayBottom - overlayTop).coerceAtLeast(1f)

    Box(modifier = modifier.fillMaxSize()) {
        // 0. 点击空白处收起（反向播放水滴融回动画）
        if (expanded) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        // 1. 统一 AGSL Metaball 液态玻璃水滴层
        if (supportsMetaball) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(overlayLeft.roundToInt(), overlayTop.roundToInt()) }
                    .size(
                        width = with(density) { overlayW.toDp() },
                        height = with(density) { overlayH.toDp() }
                    )
                    .drawPlainBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            // 显式读取动画进度确保每帧驱动 RenderEffect 刷新
                            val frameProgress = progressAnim.value
                            val blurPx = blurDp.dp.toPx()
                            val refHeightPx = refractHeightDp.dp.toPx()
                            val refAmountPx = refractAmountDp.dp.toPx()
                            vibrancy()
                            if (blurPx > 0.5f && frameProgress > 0f) {
                                blur(blurPx)
                            }
                            val neededPad = maxOf(padding, blurPx, refAmountPx + 10.dp.toPx())
                            padding = neededPad

                            val shader = obtainRuntimeShader(
                                "MetaballSelectV2",
                                MetaballSelectShaderString
                            )
                            val localAX = triggerCX - overlayLeft
                            val localAY = triggerCY - overlayTop
                            val localBX = menuCX - overlayLeft
                            val localBY = menuCY - overlayTop
                            shader.apply {
                                setFloatUniform("offset", -padding, -padding)
                                setFloatUniform("rectA", localAX, localAY, triggerW * 0.5f, triggerH * 0.5f)
                                setFloatUniform("radiusA", minOf(triggerW, triggerH) * 0.5f)
                                setFloatUniform("rectB", localBX, localBY, curW * 0.5f, curH * 0.5f)
                                setFloatUniform("radiusB", curCornerPx)
                                setFloatUniform("smoothK", smoothKPx)
                                setFloatUniform("refractionHeight", refHeightPx)
                                setFloatUniform("refractionAmount", refAmountPx)
                                setFloatUniform("dispersion", dispersionStrength)
                                setFloatUniform("frostTintAlpha", frostTintAlpha)
                                setFloatUniform("liquidGloss", liquidGloss)
                                setFloatUniform(
                                    "tintColor",
                                    surfaceBase.red,
                                    surfaceBase.green,
                                    surfaceBase.blue,
                                    1f
                                )
                                setFloatUniform("isDark", if (dark) 1f else 0f)
                                setFloatUniform("shadowStrength", if (dark) 0.44f else 0.16f)
                                setFloatUniform("shadowBlur", (14f + 12f * frostBlend).dp.toPx())
                                setFloatUniform("shadowOffsetY", (5f + 5f * frostBlend).dp.toPx())
                            }
                            effect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
                        },
                        onDrawBackdrop = { drawPage ->
                            val pad = 40.dp.toPx()
                            drawRect(
                                color = pageBg,
                                topLeft = Offset(-pad, -pad),
                                size = Size(size.width + pad * 2f, size.height + pad * 2f)
                            )
                            drawPage()
                        }
                    )
            )
        } else {
            val fallbackShape = RoundedCornerShape(curCornerDp)
            Box(
                modifier = Modifier
                    .offset { IntOffset(menuLeft.roundToInt(), curTop.roundToInt()) }
                    .size(
                        width = with(density) { curW.toDp() },
                        height = with(density) { curH.toDp() }
                    )
                    .clip(fallbackShape)
                    .background(surfaceBase.copy(alpha = 0.92f))
                    .border(0.8.dp, AppColor.stroke, fallbackShape)
            )
        }

        // 2. 触发胶囊前景文字层（始终锐利，与液态触发体同步受张力下坠与拉断回弹）
        Row(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (triggerCX - triggerW * 0.5f).roundToInt(),
                        (triggerCY - triggerH * 0.5f).roundToInt()
                    )
                }
                .size(
                    width = with(density) { triggerW.toDp() },
                    height = with(density) { triggerH.toDp() }
                )
                .clip(RoundedCornerShape(percent = 50))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleTrigger
                )
                .padding(start = 12.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TriggerInnerContent(
                label = selectedLabel,
                leadingIcon = selectedIcon,
                active = true,
                chevronRot = chevronRot
            )
        }

        // 3. 下拉选项交互层（等水滴开始摊开后再按顺序涟漪浮现）
        if (p > 0.52f) {
            val menuObserver = rememberUpdatedState(onGuidedMenuPositioned)
            if (onGuidedMenuPositioned != null) DisposableEffect(Unit) {
                onDispose { menuObserver.value?.invoke(null) }
            }
            Column(
                modifier = Modifier
                    .offset { IntOffset(menuLeft.roundToInt(), curTop.roundToInt()) }
                    .size(
                        width = with(density) { curW.toDp() },
                        height = with(density) { curH.toDp() }
                    )
                    .clip(RoundedCornerShape(curCornerDp))
                    .then(if (onGuidedMenuPositioned != null) Modifier.onGloballyPositioned {
                        menuObserver.value?.invoke(it.takeIf { coords -> coords.isAttached })
                    } else Modifier)
                    .padding(horizontal = 6.dp, vertical = menuVerticalPad)
            ) {
                options.forEachIndexed { index, option ->
                    val start = 0.56f + index * 0.10f
                    val itemT = ((p - start) / 0.24f).coerceIn(0f, 1f)
                    val easedItem = easeOutCubic(itemT)
                    val selected = option.value == selectedValue
                    // Reporting geometry does not click or authorize the option. The
                    // guided caller must verify attachment, clipping, actual visual
                    // draw and its exact permit before invoking the shared setter.
                    val guided = guidedOptionValue != null && option.value == guidedOptionValue &&
                        onGuidedOptionPositioned != null
                    val optionReady = guided && expanded && p >= 1f && itemT >= 1f
                    val optionObserver = rememberUpdatedState(onGuidedOptionPositioned)
                    var optionCoords by remember(option.value) { mutableStateOf<LayoutCoordinates?>(null) }
                    if (guided) {
                        LaunchedEffect(optionReady,optionCoords) {
                            val coords = optionCoords?.takeIf { it.isAttached }
                            optionObserver.value?.invoke(coords,optionReady && coords != null)
                        }
                        DisposableEffect(Unit) { onDispose { optionObserver.value?.invoke(null,false) } }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .graphicsLayer {
                                alpha = easedItem
                                translationY = with(density) { (-9.dp).toPx() } * (1f - easedItem)
                                scaleX = 0.94f + 0.06f * easedItem
                                scaleY = 0.94f + 0.06f * easedItem
                                transformOrigin = TransformOrigin(0.5f, 0.15f)
                            }
                            .clip(RoundedCornerShape(13.dp))
                            .then(if (guided) Modifier
                                .then(guidedOptionModifier)
                                .onGloballyPositioned { coords ->
                                    optionCoords = coords
                                    optionObserver.value?.invoke(coords.takeIf { it.isAttached },
                                        optionReady && coords.isAttached)
                                } else Modifier)
                            .background(
                                if (selected) {
                                    AppColor.accent.copy(alpha = (if (dark) 0.22f else 0.13f) * easedItem)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .clickable(
                                enabled = expanded && itemT > 0.25f,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                AppHaptics.tap(view)
                                onSelect(option.value)
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (option.icon != null) {
                            Icon(
                                imageVector = option.icon,
                                contentDescription = null,
                                tint = if (selected) AppColor.accent else AppColor.textSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(Modifier.width(9.dp))
                        }
                        Text(
                            text = option.label,
                            fontSize = 14.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) AppColor.accent else AppColor.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "已选中",
                                tint = AppColor.accent,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 圆形「更多」按钮专用的液态玻璃下拉菜单浮层（帖子详情右上角 `⋯`、全屏看图右上角 `⋮` 共用）。
 *
 * 与 [LiquidGlassSelectPopup] 共享同一套 AGSL Metaball 水滴融合分离着色器与四段式缓慢摊开动效：
 *  - Stage 1（0%–16%）：从圆形更多按钮底腹凝结出一颗圆润水滴；
 *  - Stage 2（16%–50%）：水滴向下拉出晶莹透明的凹弧液态颈桥并逐步拉细；
 *  - Stage 3（50%）：颈桥清脆拉断并触发 `CLOCK_TICK` 震动，圆形按钮向上轻弹、水滴向下弹性承接；
 *  - Stage 4（50%–96%）：水滴向左下缓缓摊开成通透轻磨砂液态玻璃菜单卡，各菜单项依次涟漪浮现；
 *  - 收起时逐帧逆播，重新拉出液桥并融回圆形按钮。
 */
@Composable
fun LiquidGlassMenuPopup(
    expanded: Boolean,
    anchorBounds: Rect?,
    backdrop: LayerBackdrop,
    items: List<LiquidMenuAction>,
    triggerIcon: ImageVector,
    onToggleTrigger: () -> Unit,
    onDismiss: () -> Unit,
    onMorphActiveChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    triggerIconSize: Dp = 18.dp,
    triggerIconTint: Color = AppColor.textPrimary,
    dark: Boolean = AppColor.isDark,
    pageBg: Color = AppColor.background,
    surfaceBase: Color = AppColor.backgroundElevated,
    textColor: Color = AppColor.textPrimary,
    onPhotoBackdrop: Boolean = false,
    menuWidth: Dp = 204.dp,
    itemHeight: Dp = 46.dp,
    triggerContentDescription: String = "更多"
) {
    val density = LocalDensity.current
    val view = LocalView.current
    val supportsMetaball = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    val progressAnim = remember { Animatable(0f) }
    var snapHapticFired by remember { mutableStateOf(false) }

    LaunchedEffect(expanded) {
        if (expanded) {
            snapHapticFired = false
            progressAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 840, easing = LinearEasing)
            )
        } else if (progressAnim.value > 0.001f) {
            progressAnim.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 560, easing = LinearEasing)
            )
        }
    }

    val p = progressAnim.value
    val bounds = anchorBounds
    val isActive = p > 0.004f && bounds != null
    LaunchedEffect(isActive) {
        onMorphActiveChange(isActive)
    }

    val snapPoint = 0.50f
    LaunchedEffect(p, expanded) {
        if (expanded && !snapHapticFired && p >= snapPoint) {
            snapHapticFired = true
            AppHaptics.dropletPop(view)
        }
    }

    val jolt = remember(p) {
        if (p <= snapPoint) {
            0f
        } else {
            val dt = ((p - snapPoint) / (1f - snapPoint)).coerceIn(0f, 1f)
            (sin(dt * PI * 2.6).toFloat() * exp(-dt * 4.2f)).coerceIn(-0.4f, 1f)
        }
    }

    if (p <= 0.004f || bounds == null) return

    val menuVerticalPad = 6.dp
    val menuFullHeightDp = itemHeight * items.size + menuVerticalPad * 2
    val gapDp = 16.dp

    val menuFullW = with(density) { menuWidth.toPx() }
    val menuFullH = with(density) { menuFullHeightDp.toPx() }
    val gapPx = with(density) { gapDp.toPx() }
    val marginPx = with(density) { 14.dp.toPx() }
    val shadowMarginPx = with(density) { 30.dp.toPx() }

    // 圆形按钮的张力下坠与拉断反冲
    val pullDownTension = if (p < snapPoint) {
        sin((p / snapPoint) * PI).toFloat()
    } else {
        0f
    }
    val pullDownPx = pullDownTension * with(density) { 3.0.dp.toPx() }
    val triggerShiftY = pullDownPx - with(density) { 4.0.dp.toPx() } * jolt
    val triggerW = bounds.width * (1f - 0.04f * pullDownTension + 0.05f * jolt)
    val triggerH = bounds.height * (1f + 0.06f * pullDownTension - 0.05f * jolt)
    val triggerCX = bounds.left + bounds.width * 0.5f
    val triggerCY = bounds.top + bounds.height * 0.5f + triggerShiftY

    // 水滴位移与四段式缓慢摊开
    val dropMoveT = smoothStep(0.02f, 0.56f, p)
    val targetTop = bounds.bottom + gapPx
    val curTop = bounds.top + (targetTop - bounds.top) * dropMoveT +
        with(density) { 6.5.dp.toPx() } * jolt

    val budD = minOf(bounds.width, bounds.height) * 0.88f
    val detachW = bounds.width * 1.24f
    val detachH = bounds.height * 1.30f

    val preSpreadT = smoothStep(0.04f, 0.48f, p)
    val spreadWT = easeOutBackSoft(((p - 0.44f) / 0.44f).coerceIn(0f, 1f), overshoot = 0.52f)
    val spreadHT = easeOutBackSoft(((p - 0.48f) / 0.46f).coerceIn(0f, 1f), overshoot = 0.46f)

    val rawW = if (p < 0.44f) {
        budD + (detachW - budD) * preSpreadT
    } else {
        detachW + (menuFullW - detachW) * spreadWT
    }
    val rawH = if (p < 0.48f) {
        budD + (detachH - budD) * smoothStep(0.06f, 0.48f, p)
    } else {
        detachH + (menuFullH - detachH) * spreadHT
    }

    val curW = (rawW * (1f - 0.025f * jolt)).coerceAtLeast(with(density) { 26.dp.toPx() })
    val curH = (rawH * (1f + 0.036f * jolt)).coerceAtLeast(with(density) { 26.dp.toPx() })

    // 凝滴拉丝期从圆按钮正下方垂出，脱离后向左平滑展开且右缘对齐按钮右侧
    val alignedLeft = (bounds.right - curW).coerceAtLeast(marginPx)
    val centeredLeft = (triggerCX - curW * 0.5f).coerceAtLeast(marginPx)
    val alignBlend = easeOutCubic(((p - 0.44f) / 0.42f).coerceIn(0f, 1f))
    val menuLeft = centeredLeft + (alignedLeft - centeredLeft) * alignBlend
    val menuCX = menuLeft + curW * 0.5f
    val menuCY = curTop + curH * 0.5f

    val cornerSpread = easeOutCubic(((p - 0.46f) / 0.44f).coerceIn(0f, 1f))
    val dropletRadiusPx = minOf(curW, curH) * 0.5f
    val cardRadiusPx = with(density) { 20.dp.toPx() }
    val curCornerPx = (dropletRadiusPx + (cardRadiusPx - dropletRadiusPx) * cornerSpread)
        .coerceAtMost(minOf(curW, curH) * 0.5f)
    val curCornerDp = with(density) { curCornerPx.toDp() }

    val maxKPx = with(density) { 36.dp.toPx() }
    val smoothKPx = when {
        p >= snapPoint -> 0f
        p < 0.10f -> maxKPx * smoothStep(0f, 0.10f, p)
        p < 0.36f -> {
            val t = (p - 0.10f) / 0.26f
            maxKPx * (1f - 0.24f * t)
        }
        else -> {
            val t = ((p - 0.36f) / (snapPoint - 0.36f)).coerceIn(0f, 1f)
            maxKPx * 0.76f * (1f - t.pow(1.65f))
        }
    }

    val frostBlend = smoothStep(0.48f, 0.94f, p)
    val liquidGloss = 1f - frostBlend
    val blurDp = (if (onPhotoBackdrop) 7.5f else 5.5f) * frostBlend
    val refractHeightDp = 20f - 7f * frostBlend
    val refractAmountDp = 22f - 8f * frostBlend
    val dispersionStrength = 1.55f - 0.85f * frostBlend
    val frostTintAlpha = when {
        onPhotoBackdrop -> 0.08f + 0.36f * frostBlend
        dark -> 0.04f + 0.22f * frostBlend
        else -> 0.02f + 0.16f * frostBlend
    }

    val overlayLeft = (minOf(bounds.left, menuLeft) - shadowMarginPx).coerceAtLeast(0f)
    val overlayTop = (bounds.top - shadowMarginPx).coerceAtLeast(0f)
    val overlayRight = maxOf(bounds.right, menuLeft + curW) + shadowMarginPx
    val overlayBottom = maxOf(bounds.bottom, curTop + curH) + shadowMarginPx
    val overlayW = (overlayRight - overlayLeft).coerceAtLeast(1f)
    val overlayH = (overlayBottom - overlayTop).coerceAtLeast(1f)

    Box(modifier = modifier.fillMaxSize()) {
        if (expanded) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )
        }

        // 1. 统一 AGSL Metaball 液态玻璃层
        if (supportsMetaball) {
            Box(
                modifier = Modifier
                    .offset { IntOffset(overlayLeft.roundToInt(), overlayTop.roundToInt()) }
                    .size(
                        width = with(density) { overlayW.toDp() },
                        height = with(density) { overlayH.toDp() }
                    )
                    .drawPlainBackdrop(
                        backdrop = backdrop,
                        shape = { RectangleShape },
                        effects = {
                            val frameProgress = progressAnim.value
                            val blurPx = blurDp.dp.toPx()
                            val refHeightPx = refractHeightDp.dp.toPx()
                            val refAmountPx = refractAmountDp.dp.toPx()
                            vibrancy()
                            if (blurPx > 0.5f && frameProgress > 0f) {
                                blur(blurPx)
                            }
                            val neededPad = maxOf(padding, blurPx, refAmountPx + 10.dp.toPx())
                            padding = neededPad

                            val shader = obtainRuntimeShader(
                                "MetaballSelectV2",
                                MetaballSelectShaderString
                            )
                            val localAX = triggerCX - overlayLeft
                            val localAY = triggerCY - overlayTop
                            val localBX = menuCX - overlayLeft
                            val localBY = menuCY - overlayTop
                            shader.apply {
                                setFloatUniform("offset", -padding, -padding)
                                setFloatUniform("rectA", localAX, localAY, triggerW * 0.5f, triggerH * 0.5f)
                                setFloatUniform("radiusA", minOf(triggerW, triggerH) * 0.5f)
                                setFloatUniform("rectB", localBX, localBY, curW * 0.5f, curH * 0.5f)
                                setFloatUniform("radiusB", curCornerPx)
                                setFloatUniform("smoothK", smoothKPx)
                                setFloatUniform("refractionHeight", refHeightPx)
                                setFloatUniform("refractionAmount", refAmountPx)
                                setFloatUniform("dispersion", dispersionStrength)
                                setFloatUniform("frostTintAlpha", frostTintAlpha)
                                setFloatUniform("liquidGloss", liquidGloss)
                                setFloatUniform(
                                    "tintColor",
                                    surfaceBase.red,
                                    surfaceBase.green,
                                    surfaceBase.blue,
                                    1f
                                )
                                setFloatUniform("isDark", if (dark) 1f else 0f)
                                setFloatUniform("shadowStrength", if (dark) 0.44f else 0.16f)
                                setFloatUniform("shadowBlur", (14f + 12f * frostBlend).dp.toPx())
                                setFloatUniform("shadowOffsetY", (5f + 5f * frostBlend).dp.toPx())
                            }
                            effect(RenderEffect.createRuntimeShaderEffect(shader, "content"))
                        },
                        onDrawBackdrop = { drawPage ->
                            val pad = 40.dp.toPx()
                            drawRect(
                                color = pageBg,
                                topLeft = Offset(-pad, -pad),
                                size = Size(size.width + pad * 2f, size.height + pad * 2f)
                            )
                            drawPage()
                        }
                    )
            )
        } else {
            val fallbackShape = RoundedCornerShape(curCornerDp)
            Box(
                modifier = Modifier
                    .offset { IntOffset(menuLeft.roundToInt(), curTop.roundToInt()) }
                    .size(
                        width = with(density) { curW.toDp() },
                        height = with(density) { curH.toDp() }
                    )
                    .clip(fallbackShape)
                    .background(surfaceBase.copy(alpha = 0.90f))
                    .border(0.8.dp, AppColor.stroke, fallbackShape)
            )
        }

        // 2. 圆形触发图标前景层（随液态圆按钮同步上下弹性回弹，点击可再次收起）
        Box(
            modifier = Modifier
                .offset {
                    IntOffset(
                        (triggerCX - triggerW * 0.5f).roundToInt(),
                        (triggerCY - triggerH * 0.5f).roundToInt()
                    )
                }
                .size(
                    width = with(density) { triggerW.toDp() },
                    height = with(density) { triggerH.toDp() }
                )
                .clip(RoundedCornerShape(percent = 50))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleTrigger
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = triggerIcon,
                contentDescription = triggerContentDescription,
                tint = triggerIconTint,
                modifier = Modifier.size(triggerIconSize)
            )
        }

        // 3. 菜单项交互层（水滴摊开时依次涟漪浮现）
        if (p > 0.52f) {
            Column(
                modifier = Modifier
                    .offset { IntOffset(menuLeft.roundToInt(), curTop.roundToInt()) }
                    .size(
                        width = with(density) { curW.toDp() },
                        height = with(density) { curH.toDp() }
                    )
                    .clip(RoundedCornerShape(curCornerDp))
                    .padding(horizontal = 6.dp, vertical = menuVerticalPad)
            ) {
                val staggerSpan = (0.28f / items.size.coerceAtLeast(1)).coerceIn(0.055f, 0.10f)
                items.forEachIndexed { index, item ->
                    val start = 0.55f + index * staggerSpan
                    val itemT = ((p - start) / 0.22f).coerceIn(0f, 1f)
                    val easedItem = easeOutCubic(itemT)
                    val tint = item.tint ?: textColor

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .graphicsLayer {
                                alpha = easedItem
                                translationY = with(density) { (-9.dp).toPx() } * (1f - easedItem)
                                scaleX = 0.94f + 0.06f * easedItem
                                scaleY = 0.94f + 0.06f * easedItem
                                transformOrigin = TransformOrigin(0.5f, 0.15f)
                            }
                            .clip(RoundedCornerShape(13.dp))
                            .then(item.selected?.let { chosen -> Modifier.semantics { selected = chosen } } ?: Modifier)
                            .clickable(
                                enabled = expanded && itemT > 0.25f,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                AppHaptics.tap(view)
                                item.onClick()
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = item.label,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = tint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}
