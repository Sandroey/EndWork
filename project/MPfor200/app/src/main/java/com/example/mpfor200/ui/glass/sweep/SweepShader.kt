package com.example.mpfor200.ui.glass.sweep

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * 环形波的调色板，**从 Material 3 色板推导**，不写死颜色。
 *
 * MD3 的色调阶本来就是"同一个色相按 Tone 10 → 95 排开"，所以这里用 `primary` 作种子，
 * 分别向 `onSurface`（暗端）和 `surface/onSurface` 中较亮的一侧（亮端）插值，
 * 得到 深 → 鲜 → 浅 → 苍 四段。换主题、换种子色，波会自己跟着变。
 *
 * 余晖用 `primary` 本身：它在深色底上是发光青，在浅色底上是饱和青，两边都成立。
 */
object SweepPalette {

    fun tonalRamp(scheme: ColorScheme): IntArray {
        val primary = scheme.primary
        val surfaceLum = scheme.surface.luminance()
        val onSurfaceLum = scheme.onSurface.luminance()
        val lightTarget = if (surfaceLum >= onSurfaceLum) scheme.surface else scheme.onSurface
        val darkTarget = if (surfaceLum >= onSurfaceLum) scheme.onSurface else scheme.surface

        fun step(target: Color, fraction: Float): Int =
            lerp(primary, target, fraction).copy(alpha = 1f).toArgb()

        return intArrayOf(
            step(darkTarget, 0.35f),           // 深：primary 往暗端压
            primary.copy(alpha = 1f).toArgb(), // 鲜：primary 本尊
            step(lightTarget, 0.55f),          // 浅
            step(lightTarget, 0.85f)           // 苍
        )
    }

    /** 屏幕边缘那圈余晖的色 */
    fun rim(scheme: ColorScheme): Int = scheme.primary.copy(alpha = 1f).toArgb()
}

/**
 * 时间线与几何。数值取自 Liquid Glass UI `defaultStyle('center')`（pt 单位），
 * 这里统一换算成 px。
 *
 * 几个关键量：波前不是匀速扩，而是 cubic-bezier(0.22, 1, 0.36, 1) —— 快起、长缓收；
 * 折弯强度随进度衰减（0.2 → 0.55 之间收到 0），所以波跑到屏幕边缘时已经软下来了。
 */
internal object WaveSpec {

    /** 整个波跑完的时间 */
    const val DURATION_MS = 1800

    /** 波前自身的时钟长度（秒），只用来驱动波前的抖动和调色板漂移 */
    const val CLOCK = 2.41f

    /**
     * 扩张曲线：`p^0.72`。
     *
     * 网页用的是 cubic-bezier(0.22, 1, 0.36, 1)，再套一层 3.43s 的行程 —— 那是给
     * 1.7s 横穿留的余量。直接搬过来，环会在 40% 的进度就跑到屏幕角，后 60% 空转。
     * 这里换成温和的减速幂函数：整段都在扩，但越到后面越慢。
     */
    const val EXPAND_POWER = 0.72f

    const val AMPLITUDE_DP = 20.4f   // 透镜位移峰值
    const val LENS_WIDTH_DP = 140f   // 透镜作用带宽：波变宽了，折弯也要跟着变宽
    const val SWELL_DP = 13.2f       // 波前把内容往外推的量
    const val BLUR_DP = 10.8f        // 最大模糊
    const val BLUR_AHEAD_DP = 54f    // 波前前方的衰减域
    const val BLUR_BEHIND_DP = 144f  // 波前后方的衰减域
    const val NEAR_DP = 7f           // 近级模糊半径（和预模糊那一级对齐）

    /** 波前前方：窄亮边，太宽会糊成一片烟 */
    const val LEAD_DP = 60f
    /** 波前后方：主波的身体，要宽，才有"浪"的体量 */
    const val TAIL_DP = 110f
    /** 追随波与主波的间距；两道追随波让浪"一层一层" */
    const val SPACING_DP = 110f
    const val LINE_DP = 5f           // 波前那道白亮线

    /** 屏幕四周的余晖：宽度、强度、不均匀程度（不规则光的来源） */
    const val RIM_DP = 32f
    const val RIM_STRENGTH = 0.9f
    const val RIM_UNEVEN = 1f

    /**
     * 余晖在波后能拖多长（dp）。
     * 太长（>200dp）整圈边几乎同时亮着，看不出"扫过去"；太短像一条跟着跑的细边。
     * 130dp 大约是"一段会移动的弧"。
     */
    const val RIM_TRAIL_DP = 130f

    /**
     * 快照在波后让位给真页面的距离。
     *
     * 网页的波后面永远是"新页面"（第二张纹理），所以没有这个概念；
     * 我们波后是活的 Compose 页面，快照必须**几乎立刻**退场，否则波后会糊上一层
     * 模糊过的旧页 —— 那层雾就是它。
     */
    const val RELEASE_DP = 20f

    const val OVERSHOOT_DP = 100f    // 冲过头，让波干净地离开屏幕
    const val COVER_DP = 60f         // 计算 reach 时留的安全边

    /** 颜色带峰值不透明度。网页 center 是 0.6，这里要更实，否则浅底上会发灰 */
    const val BAND_STRENGTH = 0.95f
}

/**
 * 把「进度 0..1」翻译成这一帧要吐给 shader 的 uniform。
 *
 * 和网页一样：所有画面都是 progress 的纯函数，所以这里不持有任何动画状态，
 * 帧率掉了也只是跳几帧，不会越跑越偏。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class SweepPainter(
    frame: SweepFrame,
    colors: IntArray,
    rimColor: Int,
    private val density: Float
) {

    private val shader = RuntimeShader(AGSL)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { this.shader = this@SweepPainter.shader }

    private val origin = frame.origin
    private val width = frame.windowSize.width.toFloat()
    private val height = frame.windowSize.height.toFloat()
    private val startRadius = frame.startRadius

    /** 从波源到最远角的距离（px）：波至少要跑到这里才算"扫完" */
    private val reach = max(
        max(hypot(origin.x, origin.y), hypot(width - origin.x, origin.y)),
        max(hypot(origin.x, height - origin.y), hypot(width - origin.x, height - origin.y))
    )

    private val crossed = reach + (WaveSpec.SWELL_DP + WaveSpec.COVER_DP) * density

    init {
        // 模糊版是 1/downscale 的，用 localMatrix 把坐标映射回去，采样位置才对得上
        val matrix = Matrix().apply { setScale(1f / frame.downscale, 1f / frame.downscale) }
        shader.setInputShader("sharp", BitmapShader(frame.sharp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
        shader.setInputShader("nearCopy", BitmapShader(frame.near, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(matrix)
        })
        shader.setInputShader("farCopy", BitmapShader(frame.far, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(matrix)
        })

        shader.setFloatUniform("uSize", width, height)
        shader.setFloatUniform("uOrigin", origin.x, origin.y)
        shader.setFloatUniform("uPt", density)
        shader.setFloatUniform("uAmplitude", WaveSpec.AMPLITUDE_DP * density)
        shader.setFloatUniform("uLensWidth", WaveSpec.LENS_WIDTH_DP * density)
        shader.setFloatUniform("uBlur", WaveSpec.BLUR_DP * density)
        shader.setFloatUniform("uNear", WaveSpec.NEAR_DP * density)
        shader.setFloatUniform("uBlurAhead", WaveSpec.BLUR_AHEAD_DP * density)
        shader.setFloatUniform("uBlurBehind", WaveSpec.BLUR_BEHIND_DP * density)
        shader.setFloatUniform("uLead", WaveSpec.LEAD_DP * density)
        shader.setFloatUniform("uLine", WaveSpec.LINE_DP * density)
        shader.setFloatUniform("uTail", WaveSpec.TAIL_DP * density)
        shader.setFloatUniform("uSpacing", WaveSpec.SPACING_DP * density)
        shader.setFloatUniform("uRim", WaveSpec.RIM_DP * density)
        shader.setFloatUniform("uRimStrength", WaveSpec.RIM_STRENGTH)
        shader.setFloatUniform("uRimUneven", WaveSpec.RIM_UNEVEN)
        shader.setFloatUniform("uRimTrail", WaveSpec.RIM_TRAIL_DP * density)
        // 边缘余晖的色：直接用 MD3 的 primary
        shader.setFloatUniform(
            "uRimCol",
            ((rimColor shr 16) and 0xFF) / 255f,
            ((rimColor shr 8) and 0xFF) / 255f,
            (rimColor and 0xFF) / 255f,
            1f
        )
        shader.setFloatUniform("uRelease", WaveSpec.RELEASE_DP * density)
        shader.setFloatUniform("uStrength", WaveSpec.BAND_STRENGTH)
        shader.setFloatUniform("uFade", 1f)

        for (i in 0 until 4) {
            val c = colors[i % colors.size]
            shader.setFloatUniform(
                "uC$i",
                ((c shr 16) and 0xFF) / 255f,
                ((c shr 8) and 0xFF) / 255f,
                (c and 0xFF) / 255f,
                1f
            )
        }
    }

    /**
     * 每帧调用一次：推 uniform，返回这一帧波的外半径（px）。
     *
     * 时间轴分两段：前 72% 是波本身，后 28% 只剩四周的余晖在按顺序熄灭。
     */
    fun prepare(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        // 波形只占前 72% 的时间轴：剩下 28% 留给"波走完了、四周的光还在"
        val w = (p / 0.72f).coerceAtMost(1f)

        // 环的扩张：整段都在往前推，但越到后面越慢
        val moved = w.toDouble().pow(WaveSpec.EXPAND_POWER.toDouble()).toFloat()

        // 折弯和颜色都要活到最后，只在收尾时淡出，否则波还没出屏就先"没劲"了
        val energy = smooth(0f, 0.04f, w) * (1f - smooth(0.78f, 1f, w))
        val glow = smooth(0.02f, 0.1f, w) * (1f - smooth(0.82f, 1f, w))
        val swell = WaveSpec.SWELL_DP * density * smooth(0f, 0.2f, moved)
        val fade = 1f - smooth(0.96f, 1f, p)

        val radius = startRadius + (crossed + WaveSpec.OVERSHOOT_DP * density - startRadius) * moved

        shader.setFloatUniform("uRadius", radius)
        shader.setFloatUniform("uEnergy", energy)
        shader.setFloatUniform("uSwell", swell)
        shader.setFloatUniform("uStrength", WaveSpec.BAND_STRENGTH * glow * fade)
        shader.setFloatUniform("uFade", fade)
        shader.setFloatUniform("uProgress", p)
        shader.setFloatUniform("uTime", w * WaveSpec.CLOCK)

        return radius
    }

    fun drawTo(canvas: android.graphics.Canvas) {
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        private fun smooth(a: Float, b: Float, x: Float): Float {
            val t = min(max((x - a) / (b - a), 0f), 1f)
            return t * t * (3f - 2f * t)
        }
    }
}

/**
 * AGSL。
 *
 * 结构照着 `glass-wave-renderer.ts` 的 MAIN_FRAG 走，砍掉了这里用不上的东西：
 *  · 双屏（旧页 + 新页）→ 只有旧页快照，波后面直接露真页面（省一半采样）
 *  · 色散（5 次光谱采样）→ 环形默认就是 aberration: 0，不做，也避开 Adreno 的渲染线程崩溃
 *  · 粒子 pass → 不做（见评估文档）
 *  · 屏幕边缘光 / 发丝线 → 不做（会压在手势条和状态栏上）
 */
private const val AGSL = """
uniform shader sharp;
uniform shader nearCopy;
uniform shader farCopy;

uniform float2 uSize;
uniform float2 uOrigin;
uniform float uRadius;
uniform float uTime;
uniform float uEnergy;
uniform float uStrength;
uniform float uAmplitude;
uniform float uLensWidth;
uniform float uSwell;
uniform float uBlur;
uniform float uNear;
uniform float uBlurAhead;
uniform float uBlurBehind;
uniform float uLead;
uniform float uLine;
uniform float uTail;
uniform float uSpacing;
uniform float uRim;
uniform float uRimStrength;
uniform float uRimUneven;
uniform float uRimTrail;
uniform float uProgress;
uniform float4 uRimCol;
uniform float uRelease;
uniform float uPt;
uniform float uFade;

uniform float4 uC0;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;

const float TAU = 6.2831853;

float4 paletteAt(float t) {
    float f = fract(t) * 4.0;
    float m = fract(f);
    m = m * m * (3.0 - 2.0 * m);
    int i = int(floor(f));
    if (i == 0) return mix(uC0, uC1, m);
    if (i == 1) return mix(uC1, uC2, m);
    if (i == 2) return mix(uC2, uC3, m);
    return mix(uC3, uC0, m);
}

// 一道波峰：前方 lead 内是一条陡的爬升，后方 tail 内是长尾；沿环的疏密不均匀
float crest(float dd, float lead, float tail, float ang) {
    if (dd >= lead) return 0.0;
    if (dd >= 0.0) {
        float k = 1.0 - dd / lead;
        return k * k * k * (k * (k * 6.0 - 15.0) + 10.0);
    }
    float lobes = mix(0.6, 1.3, 0.5 + 0.5 * sin(2.0 * ang + uTime * 1.4) * cos(ang - uTime * 0.7 + 1.2));
    return pow(1.0 - clamp(-dd / (tail * lobes), 0.0, 1.0), 1.7);
}

half4 main(float2 p) {
    float2 q = p - uOrigin;
    float r = length(q);
    float ang = atan(q.y, q.x);
    float2 n = r > 0.001 ? q / r : float2(1.0, 0.0);

    // 环的距离场：半径之外为正。bend 是网页里那两条正弦，让波前不是一个死圈
    float bend = 0.62 * sin(2.0 * ang + uTime * 1.1) + 0.38 * sin(3.0 * ang - uTime * 1.5 + 1.7);
    float d = (r - uRadius) + uSwell * uEnergy * bend;

    // 透镜：沿法线把画面推出去，峰值在波前上，两边指数衰减
    float lu = d / (uLensWidth * (d > 0.0 ? 0.85 : 1.5));
    float lift = exp(-lu * lu);
    float2 s = clamp(p - n * (uEnergy * uAmplitude * lift), float2(0.0), uSize);

    // 渐进模糊：波前上最糊，前后按各自的距离衰减；三级之间做平滑过渡
    float bu = d / (d > 0.0 ? uBlurAhead : uBlurBehind);
    float sigma = uEnergy * uBlur * exp(-bu * bu);
    float tn = smoothstep(0.0, 0.5, sigma / max(uNear, 1.0));
    float tf = smoothstep(0.5, 1.0, sigma / max(uBlur, 1.0));
    float4 col = sharp.eval(s);
    col = mix(col, nearCopy.eval(s), tn);
    col = mix(col, farCopy.eval(s), tf);

    // 波已经过去很久的地方，快照让位给真实页面
    float behind = max(-d, 0.0);
    float cov = 1.0 - smoothstep(uRelease * 0.3, uRelease, behind);

    // ── 波：主波 + 两道追随波，叠出"一层一层"的浪 ──
    float a0 = crest(d, uLead, uTail, ang);
    float a1 = crest(d + uSpacing, uLead * 0.8, uTail * 0.9, ang) * 0.55;
    float a2 = crest(d + uSpacing * 2.0, uLead * 0.7, uTail * 0.85, ang) * 0.30;
    float bandA = max(max(a0, a1), a2) * uStrength;

    // ── 屏幕四周的余晖：波扫过哪里，哪一段边才亮，跟着波前从左下走到右上 ──
    float inset = min(min(p.x, uSize.x - p.x), min(p.y, uSize.y - p.y));
    float aroundAng = atan(p.y - uSize.y * 0.5, p.x - uSize.x * 0.5);
    float lump = 1.0 + (0.55 * sin(aroundAng * 3.0 + uTime * 0.7)
                      + 0.30 * sin(aroundAng * 7.0 - uTime * 1.1)) * uRimUneven;
    float rimW0 = uRim * max(lump, 0.35);

    // 关键：按"波前已经过去多远"取值，而不是按全局进度。
    // 扫过的那一段边先亮起来，然后随波远去衰减 —— 于是余晖是跟着波走的。
    float behindPx = -d;
    float trail = smoothstep(0.0, 80.0, behindPx) * exp(-behindPx / max(uRimTrail, 1.0));

    // 消失：不是一刀切，而是**贴着边往里收** ——
    // 光带越来越窄，最后并到屏幕边缘上化掉；收缩顺序也跟着波，左下先收、右上后收。
    float maxDist = length(float2(max(uOrigin.x, uSize.x - uOrigin.x),
                                  max(uOrigin.y, uSize.y - uOrigin.y)));
    float order = smoothstep(0.70, 1.0, uProgress - (1.0 - clamp(r / maxDist, 0.0, 1.0)) * 0.12);
    float shrink = 1.0 - order;

    float rimW = rimW0 * max(shrink, 0.02);
    float hug = exp(-(inset * inset) / max(rimW * rimW, 1.0));

    float residual = smoothstep(0.50, 0.72, uProgress);
    float rimA = hug * uRimStrength * max(trail, residual) * pow(max(shrink, 0.0), 0.6);

    if (bandA <= 0.0001 && rimA <= 0.0001) {
        return half4(col * cov * uFade);
    }

    // 颜色按"离波前多远"铺：贴着前缘是苍，往后依次浅、鲜、深。
    // 原版的 wake 就是这么读的；按角度循环会让整条带子糊成一片灰。
    float uu = clamp(-d / (uTail * 2.0), 0.0, 1.0);
    float4 band;
    if (uu < 0.12) {
        band = mix(uC3, uC2, uu / 0.12);
    } else if (uu < 0.40) {
        band = mix(uC2, uC1, (uu - 0.12) / 0.28);
    } else {
        band = mix(uC1, uC0, clamp((uu - 0.40) / 0.60, 0.0, 1.0));
    }
    // 一点点沿环的分色，别让带子死板
    band = mix(band, paletteAt(fract(ang / TAU + uTime * 0.13)), 0.18);

    // 波前那道白亮线：**每道波峰各有一条**，这是"一层一层"看得出来的关键
    float l0 = exp(-(d * d) / max(uLine * uLine, 1.0));
    float l1 = exp(-((d + uSpacing) * (d + uSpacing)) / max(uLine * uLine, 1.0)) * 0.60;
    float e2 = d + uSpacing * 2.0;
    float l2 = exp(-(e2 * e2) / max(uLine * uLine, 1.0)) * 0.32;
    float lk = max(max(l0, l1), l2);
    band = mix(band, float4(1.0), lk * 0.65);
    bandA = clamp(max(bandA, lk * uStrength), 0.0, 1.0);

    // 边缘余晖叠一层冷光
    band = mix(band, uRimCol, clamp(rimA / max(bandA + rimA, 0.0001), 0.0, 1.0));

    float total = 1.0 - (1.0 - bandA) * (1.0 - clamp(rimA, 0.0, 1.0));
    // 颜色既要压在快照上，也要压在**快照已经让位之后**的活页面上。
    // （之前这里整体乘了 cov，结果波后一过颜色就被乘成 0：尾迹和边缘余晖全没了）
    float outA = cov + total * (1.0 - cov);
    float4 outRgb = col * (cov * (1.0 - total)) + band * total;
    return half4(outRgb.r * uFade, outRgb.g * uFade, outRgb.b * uFade, outA * uFade);
}
"""