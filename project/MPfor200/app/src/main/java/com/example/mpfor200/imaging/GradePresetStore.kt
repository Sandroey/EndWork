package com.example.mpfor200.imaging

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 调色盘（GradeParams）自定义方案持久化。
 *
 * 与 EditPresetStore 采用相同的扁平手写 JSON 策略：
 * 缺字段自动回落到 GradeParams 默认值，确保后续扩展参数不破坏旧方案。
 */
data class SavedGradePreset(
    val name: String,
    val params: GradeParams,
    val createdAt: Long = System.currentTimeMillis()
)

object GradePresetStore {

    private const val PREF = "bw_grade_presets_v1"
    private const val KEY_LIST = "user_grade_presets"
    private const val MAX_COUNT = 30

    fun list(ctx: Context): List<SavedGradePreset> {
        val raw = ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_LIST, null)
            ?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        return runCatching { parseList(raw) }.getOrDefault(emptyList())
    }

    fun save(ctx: Context, name: String, params: GradeParams): List<SavedGradePreset> {
        val trimmed = name.trim().ifBlank { "未命名方案" }
        val items = list(ctx).toMutableList()
        items.removeAll { it.name == trimmed }
        items.add(0, SavedGradePreset(name = trimmed, params = params))
        val capped = items.take(MAX_COUNT)
        persist(ctx, capped)
        return capped
    }

    fun delete(ctx: Context, name: String): List<SavedGradePreset> {
        val updated = list(ctx).filterNot { it.name == name }
        persist(ctx, updated)
        return updated
    }

    private fun persist(ctx: Context, items: List<SavedGradePreset>) {
        ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LIST, serializeList(items))
            .apply()
    }

    fun serializeList(items: List<SavedGradePreset>): String {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("name", item.name)
                    put("createdAt", item.createdAt)
                    put("params", toJson(item.params))
                }
            )
        }
        return arr.toString()
    }

    fun parseList(raw: String): List<SavedGradePreset> {
        val arr = JSONArray(raw)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name", "").trim()
                if (name.isBlank()) continue
                val pObj = obj.optJSONObject("params") ?: JSONObject()
                add(
                    SavedGradePreset(
                        name = name,
                        params = fromJson(pObj),
                        createdAt = obj.optLong("createdAt", 0L)
                    )
                )
            }
        }
    }

    fun toJson(p: GradeParams): JSONObject = JSONObject().apply {
        put("exposure", p.exposure.toDouble())
        put("contrast", p.contrast.toDouble())
        put("temperature", p.temperature.toDouble())
        put("tint", p.tint.toDouble())
        put("vibrance", p.vibrance.toDouble())
        put("saturation", p.saturation.toDouble())
        put("fade", p.fade.toDouble())
        put("shadowTint", p.shadowTint)
        put("shadowStrength", p.shadowStrength.toDouble())
        put("highlightTint", p.highlightTint)
        put("highlightStrength", p.highlightStrength.toDouble())
        put("grain", p.grain)
    }

    fun fromJson(o: JSONObject): GradeParams = GradeParams(
        exposure = o.optDouble("exposure", 0.0).toFloat(),
        contrast = o.optDouble("contrast", 0.0).toFloat(),
        temperature = o.optDouble("temperature", 0.0).toFloat(),
        tint = o.optDouble("tint", 0.0).toFloat(),
        vibrance = o.optDouble("vibrance", 0.0).toFloat(),
        saturation = o.optDouble("saturation", 0.0).toFloat(),
        fade = o.optDouble("fade", 0.0).toFloat(),
        shadowTint = o.optInt("shadowTint", 0),
        shadowStrength = o.optDouble("shadowStrength", 0.0).toFloat(),
        highlightTint = o.optInt("highlightTint", 0),
        highlightStrength = o.optDouble("highlightStrength", 0.0).toFloat(),
        grain = o.optInt("grain", 0)
    )
}
