package com.example.mpfor200.imaging

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 编辑预设的存取。
 *
 * 两类预设：
 *   · 内置 —— 代码里写死，不可删改，覆盖常见的风格取向（通透/胶片/青橙…）
 *   · 自定义 —— 用户把当前调色方案存起来，可命名、可删除，持久化在 SharedPreferences
 *
 * 为什么用 JSON 而不是 Gson/Moshi：
 *   参数结构是扁平的，字段数固定，手写序列化反而更可控 ——
 *   以后加参数时，缺字段的旧预设会自动回落到默认值，不会解析失败。
 */
object EditPresetStore {

    private const val PREF = "bw_edit_presets"
    private const val KEY_USER = "user_presets"

    // ==================== 内置预设 ====================

    val BUILTIN: List<EditPreset> = listOf(
        EditPreset(
            name = "原图",
            params = EditParams(),
            builtin = true
        ),
        EditPreset(
            name = "通透",
            params = EditParams(
                exposure = 6f, contrast = 14f, blackPoint = -8f,
                saturation = 8f, vibrance = 12f, definition = 18f,
                sharpness = 20f
            ),
            builtin = true
        ),
        EditPreset(
            name = "胶片",
            params = EditParams(
                contrast = -6f, blackPoint = 10f, warmth = 10f,
                saturation = -10f, vibrance = 6f, vignette = 12f,
                styleIndex = PhotoStyle.FILM.ordinal, styleStrength = 0.55f
            ),
            builtin = true
        ),
        EditPreset(
            name = "青橙",
            params = EditParams(
                contrast = 18f, warmth = 12f, tint = -6f,
                saturation = 6f, shadows = 8f, highlights = -10f,
                styleIndex = PhotoStyle.CINEMA.ordinal, styleStrength = 0.6f
            ),
            builtin = true
        ),
        EditPreset(
            name = "日系",
            params = EditParams(
                exposure = 10f, brilliance = 8f, highlights = 6f,
                shadows = 14f, contrast = -12f, saturation = -6f,
                warmth = -4f, vignette = 0f,
                styleIndex = PhotoStyle.JAPANESE.ordinal, styleStrength = 0.5f
            ),
            builtin = true
        ),
        EditPreset(
            name = "暗调",
            params = EditParams(
                exposure = -12f, contrast = 16f, blackPoint = -14f,
                saturation = -12f, definition = 12f, vignette = 26f,
                styleIndex = PhotoStyle.DARK.ordinal, styleStrength = 0.5f
            ),
            builtin = true
        ),
        EditPreset(
            name = "黑白",
            params = EditParams(
                contrast = 16f, blackPoint = -6f, definition = 22f,
                sharpness = 16f, saturation = -100f
            ),
            builtin = true
        )
    )

    // ==================== 自定义预设 ====================

    fun userPresets(ctx: Context): List<EditPreset> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_USER, null) ?: return emptyList()
        return runCatching { parseList(raw) }.getOrDefault(emptyList())
    }

    /** 保存一条自定义预设；同名会覆盖，最多保留 30 条。 */
    fun save(ctx: Context, name: String, params: EditParams) {
        val trimmed = name.trim().ifBlank { "未命名" }
        val list = userPresets(ctx).toMutableList()
        list.removeAll { it.name == trimmed }
        list.add(0, EditPreset(name = trimmed, params = params.copy(styleIndex = params.styleIndex)))
        val capped = list.take(30)
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER, serializeList(capped))
            .apply()
    }

    fun delete(ctx: Context, name: String) {
        val list = userPresets(ctx).filterNot { it.name == name }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USER, serializeList(list))
            .apply()
    }

    // ==================== 序列化 ====================

    private fun serializeList(list: List<EditPreset>): String {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("params", paramsToJson(p.params))
                }
            )
        }
        return arr.toString()
    }

    private fun parseList(raw: String): List<EditPreset> {
        val arr = JSONArray(raw)
        val out = ArrayList<EditPreset>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("name", "").ifBlank { continue }
            out.add(EditPreset(name = name, params = paramsFromJson(o.optJSONObject("params"))))
        }
        return out
    }

    /** 参数 → JSON。字段名与 [EditParams] 属性一一对应。 */
    private fun paramsToJson(p: EditParams): JSONObject = JSONObject().apply {
        put("exposure", p.exposure.toDouble())
        put("brilliance", p.brilliance.toDouble())
        put("highlights", p.highlights.toDouble())
        put("shadows", p.shadows.toDouble())
        put("brightness", p.brightness.toDouble())
        put("contrast", p.contrast.toDouble())
        put("blackPoint", p.blackPoint.toDouble())
        put("saturation", p.saturation.toDouble())
        put("vibrance", p.vibrance.toDouble())
        put("warmth", p.warmth.toDouble())
        put("tint", p.tint.toDouble())
        put("definition", p.definition.toDouble())
        put("sharpness", p.sharpness.toDouble())
        put("noiseReduction", p.noiseReduction.toDouble())
        put("vignette", p.vignette.toDouble())
        put("styleIndex", p.styleIndex)
        put("styleStrength", p.styleStrength.toDouble())
        put("rotation", p.rotation)
        put("flipH", p.flipH)
        put("flipV", p.flipV)
        put("cropL", p.cropL.toDouble())
        put("cropT", p.cropT.toDouble())
        put("cropR", p.cropR.toDouble())
        put("cropB", p.cropB.toDouble())

        val bands = JSONArray()
        p.hsl.bands.forEach { b ->
            bands.put(
                JSONObject().apply {
                    put("hue", b.hue.toDouble())
                    put("sat", b.saturation.toDouble())
                    put("lum", b.luminance.toDouble())
                }
            )
        }
        put("hsl", bands)
    }

    /** JSON → 参数。缺字段一律回落默认值，保证旧预设仍然可读。 */
    private fun paramsFromJson(o: JSONObject?): EditParams {
        val d = EditParams()
        if (o == null) return d

        val hslObj = o.optJSONArray("hsl")
        val bands = HslParams.DEFAULT_BANDS.mapIndexed { i, fallback ->
            val b = hslObj?.optJSONObject(i) ?: return@mapIndexed fallback
            HslBand(
                hue = b.optDouble("hue", 0.0).toFloat(),
                saturation = b.optDouble("sat", 0.0).toFloat(),
                luminance = b.optDouble("lum", 0.0).toFloat()
            )
        }

        return EditParams(
            exposure = o.optDouble("exposure", 0.0).toFloat(),
            brilliance = o.optDouble("brilliance", 0.0).toFloat(),
            highlights = o.optDouble("highlights", 0.0).toFloat(),
            shadows = o.optDouble("shadows", 0.0).toFloat(),
            brightness = o.optDouble("brightness", 0.0).toFloat(),
            contrast = o.optDouble("contrast", 0.0).toFloat(),
            blackPoint = o.optDouble("blackPoint", 0.0).toFloat(),
            saturation = o.optDouble("saturation", 0.0).toFloat(),
            vibrance = o.optDouble("vibrance", 0.0).toFloat(),
            warmth = o.optDouble("warmth", 0.0).toFloat(),
            tint = o.optDouble("tint", 0.0).toFloat(),
            definition = o.optDouble("definition", 0.0).toFloat(),
            sharpness = o.optDouble("sharpness", 0.0).toFloat(),
            noiseReduction = o.optDouble("noiseReduction", 0.0).toFloat(),
            vignette = o.optDouble("vignette", 0.0).toFloat(),
            styleIndex = o.optInt("styleIndex", -1),
            styleStrength = o.optDouble("styleStrength", 1.0).toFloat(),
            rotation = o.optInt("rotation", 0),
            flipH = o.optBoolean("flipH", false),
            flipV = o.optBoolean("flipV", false),
            cropL = o.optDouble("cropL", 0.0).toFloat(),
            cropT = o.optDouble("cropT", 0.0).toFloat(),
            cropR = o.optDouble("cropR", 1.0).toFloat(),
            cropB = o.optDouble("cropB", 1.0).toFloat(),
            hsl = HslParams(bands)
        )
    }
}