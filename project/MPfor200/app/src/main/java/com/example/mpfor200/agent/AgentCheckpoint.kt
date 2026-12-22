package com.example.mpfor200.agent

import android.content.Context
import com.example.mpfor200.imaging.PhotoStyle
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Agent 断点。
 *
 * 为什么需要：一次"分析 → 处理 → 文案 → 上传"在 2K 图上要跑十几秒，
 * 中途断网、被来电打断、用户切后台都可能让流程停在半路。没有断点时，
 * 唯一的选项是从头再来 —— 既浪费时间，也没法解释"上次跑到哪了"。
 *
 * 这里把"跑到第几步、最后一张中间图在哪、计划是什么、上传到哪一步"
 * 落成一个 JSON 文件；恢复时解码那张中间图，从下一步继续。
 *
 * 只依赖 org.json（Android 自带），不额外引序列化库；
 * 中间图按步存成 workDir/step_<n>.jpg，断点文件本身很小。
 */
data class AgentCheckpoint(
    val runId: String,
    val createdAt: Long,
    /** 原图（workDir/source.jpg），恢复时需要它来重建 ToolContext */
    val sourcePath: String,
    /** 最后一张成功处理后的图（workDir/step_<n>.jpg） */
    val imagePath: String,
    /** 已经完成的执行步数（对应 plan + tail 合并后的下标） */
    val completed: Int,
    val plan: List<AgentPlanStep>,
    val tail: List<AgentPlanStep>,
    val options: AgentOptions,
    val caption: String = "",
    val uploadedUrl: String = "",
    val uploadedThumbUrl: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val locationName: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val styleLabel: String = ""
) {

    fun writeTo(file: File) {
        file.parentFile?.mkdirs()
        file.writeText(toJson().toString())
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", 1)
        put("runId", runId)
        put("createdAt", createdAt)
        put("sourcePath", sourcePath)
        put("imagePath", imagePath)
        put("completed", completed)
        put("plan", stepsToJson(plan))
        put("tail", stepsToJson(tail))
        put("caption", caption)
        put("uploadedUrl", uploadedUrl)
        put("uploadedThumbUrl", uploadedThumbUrl)
        put("width", width)
        put("height", height)
        put("locationName", locationName)
        put("latitude", latitude)
        put("longitude", longitude)
        put("styleLabel", styleLabel)
        put("options", JSONObject().apply {
            put("style", options.style?.label ?: "")
            put("upscale", options.upscale)
            put("caption", options.caption)
            put("upload", options.upload)
            put("autoPublish", options.autoPublish)
            put("maxEdge", options.maxEdge)
            put("userIntent", options.userIntent)
            put("watermark", options.watermark)
            put("watermarkText", options.watermarkText)
            put("autoSelectFilter", options.autoSelectFilter)
            put("deferCloudCommit", options.deferCloudCommit)
            put("defaultUpscaleTier", options.defaultUpscaleTier)
            put("autoCaptionOnPublish", options.autoCaptionOnPublish)
        })
    }

    companion object {

        const val FILE_NAME = "checkpoint.json"

        fun fileIn(workDir: File): File = File(workDir, FILE_NAME)

        fun stepsToJson(steps: List<AgentPlanStep>): JSONArray = JSONArray().apply {
            steps.forEach { step ->
                put(JSONObject().apply {
                    put("tool", step.tool)
                    put("reason", step.reason)
                    put("args", JSONObject(step.args as Map<*, *>))
                })
            }
        }

        fun stepsFromJson(array: JSONArray?): List<AgentPlanStep> {
            if (array == null) return emptyList()
            val out = mutableListOf<AgentPlanStep>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val args = mutableMapOf<String, Any>()
                obj.optJSONObject("args")?.let { a ->
                    a.keys().forEach { key -> args[key] = a.get(key) }
                }
                out += AgentPlanStep(
                    tool = obj.optString("tool"),
                    args = args,
                    reason = obj.optString("reason")
                )
            }
            return out
        }

        /** 读不出来就当没有断点：断点坏了不该拦住用户 */
        fun readFrom(file: File): AgentCheckpoint? {
            if (!file.exists()) return null
            return runCatching {
                val obj = JSONObject(file.readText())
                val opts = obj.optJSONObject("options") ?: JSONObject()
                AgentCheckpoint(
                    runId = obj.optString("runId"),
                    createdAt = obj.optLong("createdAt"),
                    sourcePath = obj.optString("sourcePath"),
                    imagePath = obj.optString("imagePath"),
                    completed = obj.optInt("completed"),
                    plan = stepsFromJson(obj.optJSONArray("plan")),
                    tail = stepsFromJson(obj.optJSONArray("tail")),
                    options = AgentOptions(
                        style = opts.optString("style").takeIf { it.isNotBlank() }
                            ?.let { PhotoStyle.fromLabel(it) },
                        upscale = opts.optBoolean("upscale"),
                        caption = opts.optBoolean("caption", true),
                        upload = opts.optBoolean("upload", true),
                        autoPublish = opts.optBoolean("autoPublish"),
                        maxEdge = opts.optInt("maxEdge", 2560),
                        userIntent = opts.optString("userIntent", "继续上次未完成的处理"),
                        watermark = opts.optBoolean("watermark"),
                        watermarkText = opts.optString("watermarkText"),
                        autoSelectFilter = opts.optBoolean("autoSelectFilter"),
                        deferCloudCommit = opts.optBoolean("deferCloudCommit"),
                        defaultUpscaleTier = opts.optString("defaultUpscaleTier", "12MP"),
                        autoCaptionOnPublish = opts.optBoolean("autoCaptionOnPublish")
                    ),
                    caption = obj.optString("caption"),
                    uploadedUrl = obj.optString("uploadedUrl"),
                    uploadedThumbUrl = obj.optString("uploadedThumbUrl"),
                    width = obj.optInt("width"),
                    height = obj.optInt("height"),
                    locationName = obj.optString("locationName"),
                    latitude = obj.optDouble("latitude", 0.0),
                    longitude = obj.optDouble("longitude", 0.0),
                    styleLabel = obj.optString("styleLabel")
                )
            }.getOrNull()
        }
    }
}

/**
 * 自定义处理配方：把一次满意的时间线存成"下次照着跑"的步骤序列。
 *
 * 和"滤镜预设"的区别：配方存的是**工具 + 参数 + 理由**，
 * 所以它可以跨图复用，也仍然保留可解释性；换一张图时，
 * 规则规划器不会介入（配方优先），但工具仍然做安全兜底
 * （未知工具过滤 / 步数上限 / 超分置末）。
 */
data class AgentRecipe(
    val name: String,
    val steps: List<AgentPlanStep>,
    val createdAt: Long = System.currentTimeMillis(),
    val usesStyle: Boolean = steps.any { it.tool == "apply_filter" || it.tool == "match_style" }
) {
    fun summary(): String = steps.joinToString(" → ") { step ->
        val style = (step.args["style"] as? String)?.takeIf { it.isNotBlank() }
        if (style != null) "${step.tool}($style)" else step.tool
    }
}

object AgentRecipes {

    private const val PREF = "bw_recipes"
    private const val KEY = "recipes"

    fun list(ctx: Context): List<AgentRecipe> {
        val raw = prefs(ctx).getString(KEY, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val steps = AgentCheckpoint.stepsFromJson(obj.optJSONArray("steps"))
                    if (steps.isEmpty()) continue
                    add(
                        AgentRecipe(
                            name = obj.optString("name"),
                            steps = steps,
                            createdAt = obj.optLong("createdAt"),
                            usesStyle = obj.optBoolean(
                                "usesStyle",
                                steps.any { it.tool == "apply_filter" || it.tool == "match_style" }
                            )
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 同名配方覆盖，避免列表里堆一串重复名字 */
    fun save(ctx: Context, name: String, steps: List<AgentPlanStep>): Boolean {
        val clean = name.trim()
        if (clean.isEmpty() || steps.isEmpty()) return false
        val next = list(ctx).filterNot { it.name == clean } + AgentRecipe(clean, steps)
        return write(ctx, next)
    }

    fun delete(ctx: Context, name: String): Boolean =
        write(ctx, list(ctx).filterNot { it.name == name })

    private fun write(ctx: Context, recipes: List<AgentRecipe>): Boolean = runCatching {
        val arr = JSONArray()
        recipes.forEach { recipe ->
            arr.put(JSONObject().apply {
                put("name", recipe.name)
                put("createdAt", recipe.createdAt)
                put("usesStyle", recipe.usesStyle)
                put("steps", AgentCheckpoint.stepsToJson(recipe.steps))
            })
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
        true
    }.getOrDefault(false)

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
}