package com.example.mpfor200.agent.task

import com.example.mpfor200.imaging.ToneOps
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Explicit M1 subset, fixed local tonal operators; no remote or generative fallback. */
internal object LocalPixelOperations {
    val tools = setOf("analyze","auto_exposure","denoise","sharpen","apply_filter")
    fun supports(step: LocalToolStep) =
        step.tool in tools && PhotoTaskPolicy.validLocalArgs(step.tool,step.args)

    /** In-place, full resolution, opaque sRGB pixel buffer; returns whether actual pixels changed. */
    fun apply(step: LocalToolStep, pixels: IntArray,width: Int,height: Int): Boolean {
        require(supports(step) && width > 0 && height > 0 &&
            width.toLong()*height == pixels.size.toLong() && pixels.size <= LocalImageDecodeLimits.MAX_PROCESS_PIXELS &&
            pixels.all { it ushr 24 == 255 })
        if (step.tool == "analyze") return false
        val before = pixels.clone()
        fun number(name: String,default: Double) = (step.args[name] as? Number)?.toDouble() ?: default
        when (step.tool) {
            "auto_exposure" -> {
                val mean = pixels.fold(0.0) { sum,p -> sum + ToneOps.lumaOf(p) } / (pixels.size*255.0)
                if (mean in 0.02..0.98) {
                    val gamma = (ln(number("target_luma",0.45))/ln(mean)).coerceIn(0.85,1.15)
                    if (abs(gamma - 1.0) > 0.015) ToneOps.adjustExposure(pixels,gamma.toFloat())
                }
            }
            "denoise" -> {
                val level = (step.args["level"] as? Int) ?: 1
                neighborhood(before,pixels,width,height,level=level,sharpen=0.0)
            }
            "sharpen" -> neighborhood(before,pixels,width,height,level=0,
                sharpen=number("amount",0.45).coerceAtMost(0.8))
            "apply_filter" -> {
                val strength = number("strength",0.35).toFloat()
                when (step.args["style"] ?: "original") {
                    "original" -> Unit
                    "warm" -> ToneOps.whiteBalance(pixels,1.06f,1.0f,0.94f,strength)
                    "neutral" -> ToneOps.saturation(pixels,1f-0.03f*strength)
                    "film" -> {
                        ToneOps.contrastCurve(pixels,0.2f,strength)
                        ToneOps.saturation(pixels,1f-0.12f*strength)
                    }
                    else -> error("unsupported_filter")
                }
            }
        }
        return !pixels.contentEquals(before)
    }

    /** Four-neighbor light smoothing / bounded local detail. Two arrays only, not a large float pyramid. */
    private fun neighborhood(source: IntArray, output: IntArray,w: Int,h: Int,level: Int,sharpen: Double) {
        if (w < 3 || h < 3) return
        for (y in 1 until h-1) for (x in 1 until w-1) {
            val i = y*w+x
            val center = source[i]
            val centerLuma = ToneOps.lumaOf(center)
            var sumR = (center shr 16) and 255
            var sumG = (center shr 8) and 255
            var sumB = center and 255
            var sumLuma = centerLuma
            var count = 1
            for (k in 0..3) {
                val j = when (k) { 0 -> i-1; 1 -> i+1; 2 -> i-w; else -> i+w }
                val p = source[j]
                val luma = ToneOps.lumaOf(p)
                if (level > 0 && abs(luma-centerLuma) > 8+level*6) continue
                sumR += (p shr 16) and 255
                sumG += (p shr 8) and 255
                sumB += p and 255
                sumLuma += luma
                count++
            }
            if (count <= 1) continue
            val r = (center shr 16) and 255
            val g = (center shr 8) and 255
            val b = center and 255
            fun pack(rr: Double,gg: Double,bb: Double) = (255 shl 24) or
                (rr.roundToInt().coerceIn(0,255) shl 16) or
                (gg.roundToInt().coerceIn(0,255) shl 8) or bb.roundToInt().coerceIn(0,255)
            output[i] = if (level > 0) {
                val blend = 0.15+level*0.12
                pack(r+(sumR/count.toDouble()-r)*blend,g+(sumG/count.toDouble()-g)*blend,b+(sumB/count.toDouble()-b)*blend)
            } else {
                val delta = ((centerLuma-sumLuma/count)*sharpen).coerceIn(-16.0,16.0)
                pack(r+delta,g+delta,b+delta)
            }
        }
    }
}

/** Reject unsupported/oversized input rather than silently resizing or degrading it. */
internal object LocalImageDecodeLimits {
    const val MAX_ENCODED_BYTES = 64*1024*1024
    const val MAX_DECODE_PIXELS = 24_000_000
    const val MAX_PROCESS_PIXELS = 16_000_000
    private const val MAX_DIMENSION = 12000
    private val mimes = setOf("image/jpeg","image/png","image/webp")
    fun accepts(bytes: Int,width: Int,height: Int,mime: String,processing: Boolean = false,animated: Boolean = false) =
        bytes in 1..MAX_ENCODED_BYTES && width in 1..MAX_DIMENSION && height in 1..MAX_DIMENSION &&
            width.toLong()*height <= (if (processing) MAX_PROCESS_PIXELS else MAX_DECODE_PIXELS) &&
            mime in mimes && !animated
}
