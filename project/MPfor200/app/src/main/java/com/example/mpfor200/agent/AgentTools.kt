package com.example.mpfor200.agent

import android.graphics.Bitmap
import android.util.Base64
import com.example.mpfor200.imaging.AutoEnhancer
import com.example.mpfor200.imaging.CameraLook
import com.example.mpfor200.imaging.CameraPrompts
import com.example.mpfor200.imaging.CameraTone
import com.example.mpfor200.imaging.FilterProcessor
import com.example.mpfor200.imaging.HistogramMatcher
import com.example.mpfor200.imaging.ImageAnalyzer
import com.example.mpfor200.imaging.ImageIo
import com.example.mpfor200.imaging.ImagePipeline
import com.example.mpfor200.imaging.ImageQuality
import com.example.mpfor200.imaging.ImageStats
import com.example.mpfor200.imaging.PhotoStyle
import com.example.mpfor200.imaging.ToneOps
import com.example.mpfor200.imaging.Upscaler
import com.example.mpfor200.server.AiCaptionRequest
import com.example.mpfor200.server.AiChatRequest
import com.example.mpfor200.server.AiFilterCandidateDto
import com.example.mpfor200.server.AiRecommendFilterRequest
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.PostCreateRequest
import kotlinx.coroutines.CancellationException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * 内置工具集。
 *
 * 每一项都是"确定性执行 + 可读结果"，LLM 只负责挑选和排序。
 * 这样即使大模型不可用，规则规划器也能选出一套合理的组合，流程照样跑通。
 */
object AgentTools {

    // ==================== 图像工具 ====================

    /** 分析：写入 ctx.stats，作为后续工具的参数来源 */
    object Analyze : AgentTool {
        override val id = "analyze"
        override val title = "分析画面"
        override val description = "统计亮度分布、对比度、色偏、噪声、清晰度，输出诊断结论"
        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val stats = ImageAnalyzer.analyze(ctx.current)
            ctx.stats = stats
            return ToolOutcome.Success(
                note = stats.diagnosis,
                metrics = "亮度 ${fmt(stats.meanLuma)} · 对比度 ${fmt(stats.contrast)} · " +
                        "清晰度 ${stats.sharpness.toInt()} · 质量 ${stats.qualityScore}"
            )
        }
    }

    /** 自动曝光 */
    object AutoExposure : AgentTool {
        override val id = "auto_exposure"
        override val title = "自动曝光"
        override val description = "把平均亮度拉到 0.45 附近，gamma 校正，保护高光"
        override val argsDoc = """{"target_luma": 0.35~0.55}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            if (args["skip"] == true) return ToolOutcome.Skip("已手动跳过自动曝光")
            val stats = ctx.stats ?: ImageAnalyzer.analyze(ctx.current)
            val target = (args["target_luma"] as? Number)?.toFloat() ?: 0.45f
            val gamma = AutoEnhancer.gammaForLuma(stats.meanLuma, target)
            if (kotlin.math.abs(gamma - 1f) < 0.03f) {
                return ToolOutcome.Skip("曝光已经合适（亮度 ${fmt(stats.meanLuma)}）")
            }
            val newImage = mapPixels(ctx.current) { pix, w, h ->
                ToneOps.adjustExposure(pix, gamma, 1f)
            }
            return ToolOutcome.Success(
                newImage = newImage,
                note = if (gamma < 1f) "提亮画面" else "压暗画面",
                metrics = "γ=${
                    String.format(java.util.Locale.US, "%.2f", gamma)
                } 亮度 ${fmt(stats.meanLuma)} → ${fmt(target)}"
            )
        }
    }

    /** 自动白平衡 */
    object AutoWhiteBalance : AgentTool {
        override val id = "auto_white_balance"
        override val title = "校准白平衡"
        override val description = "灰度世界假设，修正整体色偏"

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            if (args["skip"] == true) return ToolOutcome.Skip("已手动跳过白平衡")
            val stats = ctx.stats ?: ImageAnalyzer.analyze(ctx.current)
            if (!stats.isColorCast) {
                return ToolOutcome.Skip("色偏 ${fmt(stats.colorCast)} 在容差内")
            }
            val newImage = mapPixels(ctx.current) { pix, w, h ->
                ToneOps.whiteBalance(pix, stats.wbGainR, stats.wbGainG, stats.wbGainB, 0.75f)
            }
            return ToolOutcome.Success(
                newImage = newImage,
                note = "修正色偏",
                metrics = "色偏 ${fmt(stats.colorCast)} · 增益 R${fmt(stats.wbGainR)} G${
                    fmt(stats.wbGainG)
                } B${fmt(stats.wbGainB)}"
            )
        }
    }

    /** 降噪 */
    object Denoise : AgentTool {
        override val id = "denoise"
        override val title = "降噪"
        override val description = "保边平滑，抑制夜景/高感光噪点"
        override val argsDoc = """{"level": 1~3}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            if (args["skip"] == true) return ToolOutcome.Skip("已手动跳过降噪")
            val stats = ctx.stats ?: ImageAnalyzer.analyze(ctx.current)
            val level = (args["level"] as? Number)?.toInt()
                ?: when {
                    stats.noise > 0.055f -> 3
                    stats.noise > 0.038f -> 2
                    else -> 1
                }
            val newImage = mapPixels(ctx.current) { pix, w, h ->
                ToneOps.denoise(pix, w, h, level)
            }
            val after = ImageAnalyzer.analyze(newImage)
            return ToolOutcome.Success(
                newImage = newImage,
                note = "保边降噪 等级 $level",
                metrics = "噪声 ${fmt(stats.noise)} → ${fmt(after.noise)}"
            )
        }
    }

    /** 局部对比度 */
    object LocalContrast : AgentTool {
        override val id = "clahe"
        override val title = "局部对比度"
        override val description = "CLAHE，拉开暗部细节，大光比场景利器"
        override val argsDoc = """{"strength": 0~1}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            if (args["skip"] == true) return ToolOutcome.Skip("已手动跳过局部对比度")
            val stats = ctx.stats ?: ImageAnalyzer.analyze(ctx.current)
            val strength = (args["strength"] as? Number)?.toFloat()
                ?: if (stats.isHighContrast) 0.5f else 0.3f
            if (strength <= 0.02f) return ToolOutcome.Skip("不需要局部对比度")
            val newImage = mapPixels(ctx.current) { pix, w, h ->
                ToneOps.clahe(pix, w, h, 8, 2.2f, strength)
            }
            return ToolOutcome.Success(
                newImage = newImage,
                note = "CLAHE 强度 ${fmt(strength)}",
                metrics = "对比度 ${fmt(stats.contrast)}（原）"
            )
        }
    }

    /** 锐化 */
    object Sharpen : AgentTool {
        override val id = "sharpen"
        override val title = "锐化"
        override val description = "USM 反锐化掩模，真正提升边缘清晰度"
        override val argsDoc = """{"amount": 0.3~1.2}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            if (args["skip"] == true) return ToolOutcome.Skip("已手动跳过锐化")
            val stats = ctx.stats ?: ImageAnalyzer.analyze(ctx.current)
            var amount = (args["amount"] as? Number)?.toFloat()
                ?: when {
                    stats.sharpness < 60f -> 0.9f
                    stats.sharpness < 110f -> 0.65f
                    else -> 0.35f
                }
            // 噪点大的图先降噪再锐化，否则锐化会把噪声放大
            if (stats.isNoisy) amount *= 0.7f
            val newImage = mapPixels(ctx.current) { pix, w, h ->
                ToneOps.unsharpMask(pix, w, h, 2, amount, 0.01f)
            }
            val after = ImageAnalyzer.analyze(newImage)
            return ToolOutcome.Success(
                newImage = newImage,
                note = "USM 锐化 ${fmt(amount)}",
                metrics = "清晰度 ${stats.sharpness.toInt()} → ${after.sharpness.toInt()}"
            )
        }
    }

    /**
     * AI 自动滤镜选择：
     *  - 首次运行：把轻量 512px 缩略图交给 DeepSeek / 视觉模型筛选最适合的 CameraLook 滤镜并生成微调提示词；
     *  - 步骤重跑：当 args["look_id"] 显式指定了其他滤镜时，直接切换该滤镜并重新整合即梦提示词；
     *  - 预览阶段只做端侧近似预览，绝不在此阶段上传原图或调用即梦（即梦一律延后到确认保存/发布后执行）。
     */
    object AutoFilter : AgentTool {
        override val id = "auto_filter"
        override val title = "AI 滤镜"
        override val description = "缩略图交由 DeepSeek 筛选最适合的滤镜并整合即梦精修提示词"
        override val argsDoc = """{"look_id": "S08", "tweak_prompt": "..."}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val forceRecommend = args["re_recommend"] == true
            val explicitLookId = if (forceRecommend) "" else (args["look_id"] as? String)?.trim().orEmpty()
            val existingTweak = (args["tweak_prompt"] as? String)?.trim().orEmpty()

            var look: CameraLook
            var reason: String
            var tweakPrompt: String
            var provider = "manual"

            if (explicitLookId.isNotEmpty()) {
                look = CameraLook.at(explicitLookId)
                // 手动选「原图」时清空之前滤镜的调色微调词，确保即梦只做纯净画质精修
                tweakPrompt = if (look == CameraLook.original) "" else existingTweak
                reason = if (look == CameraLook.original) "已切换为原图，仅做画质优化" else "手动切换为「${look.label}」"
            } else {
                val stats = ctx.stats ?: ImageAnalyzer.analyze(ctx.current)
                val candidates = CameraLook.options(cloud = true).map {
                    AiFilterCandidateDto(id = it.id, label = it.label, desc = it.desc)
                }
                val thumbB64 = runCatching {
                    val bytes = ImageIo.compressToJpeg(ctx.original, maxEdge = 512, quality = 80)
                    Base64.encodeToString(bytes, Base64.NO_WRAP)
                }.getOrDefault("")
                val remote = try {
                    ApiClient.api.aiRecommendFilter(
                        body = AiRecommendFilterRequest(
                            image_b64 = thumbB64,
                            stats = stats.toMap(),
                            candidates = candidates,
                            intent = (args["intent"] as? String).orEmpty()
                        )
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    null
                }
                if (remote != null) {
                    look = CameraLook.at(remote.look_id)
                    reason = remote.reason.ifBlank { look.desc }
                    tweakPrompt = remote.tweak_prompt.trim()
                    provider = remote.provider.ifBlank { "deepseek" }
                } else {
                    val suggested = AutoEnhancer.suggestStyle(stats)
                    look = CameraLook.fromLegacyIndex(PhotoStyle.ALL.indexOf(suggested))
                    reason = "离线规则匹配「${look.label}」"
                    tweakPrompt = "抑制暗部噪点与灰雾，保留自然光影层次与清晰质感。"
                    provider = "local"
                }
            }

            val combinedPrompt = CameraPrompts.combine(look, tweakPrompt)
            val previewBmp = if (look != CameraLook.original && !look.cloudOnly) {
                runCatching { CameraTone.render(ctx.current, look, 1f) }.getOrNull()
            } else null

            val noteText = when {
                look == CameraLook.original -> "「原图」· 确认后交即梦做画质精修"
                look.cloudOnly -> "「${look.label}」（云端专属）· $reason"
                else -> "「${look.label}」· $reason"
            }
            val metricsText = buildString {
                append(if (provider == "manual") "已切换滤镜" else "DeepSeek($provider)")
                if (tweakPrompt.isNotBlank()) append(" · 微调已整合")
                append(" · 待确认后交即梦")
            }

            return ToolOutcome.Success(
                newImage = previewBmp,
                note = noteText,
                metrics = metricsText,
                data = mapOf(
                    "look_id" to look.id,
                    "look_label" to look.label,
                    "filter_reason" to reason,
                    "tweak_prompt" to tweakPrompt,
                    "jimeng_prompt" to combinedPrompt
                )
            )
        }
    }

    /** 套滤镜（确定性调色） */
    object ApplyFilter : AgentTool {
        override val id = "apply_filter"
        override val title = "套用影调"
        override val description = "按风格做确定性调色（原图=不处理；日系/胶片/通透/电影/暗调/莱卡/富士/哈苏）"
        override val argsDoc = """{"style": "通透", "strength": 0~1}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val explicitLookId = (args["look_id"] as? String)?.trim().orEmpty()
            if (explicitLookId.isNotEmpty()) {
                val look = CameraLook.at(explicitLookId)
                val combinedPrompt = CameraPrompts.combine(look, "")
                if (look == CameraLook.original) {
                    return ToolOutcome.Success(
                        note = "「原图」· 保留原始色彩",
                        metrics = "已切换为原图",
                        data = mapOf(
                            "look_id" to look.id,
                            "look_label" to look.label,
                            "filter_reason" to "保留原始色彩",
                            "tweak_prompt" to "",
                            "jimeng_prompt" to combinedPrompt
                        )
                    )
                }
                val previewBmp = if (!look.cloudOnly) {
                    runCatching { CameraTone.render(ctx.current, look, 1f) }.getOrNull()
                } else null
                return ToolOutcome.Success(
                    newImage = previewBmp,
                    note = "「${look.label}」",
                    metrics = look.desc,
                    data = mapOf(
                        "look_id" to look.id,
                        "look_label" to look.label,
                        "filter_reason" to look.desc,
                        "jimeng_prompt" to combinedPrompt
                    )
                )
            }
            val styleName = (args["style"] as? String) ?: ctx.preferredStyle?.label
            val style = if (styleName.isNullOrBlank()) {
                AutoEnhancer.suggestStyle(ctx.stats ?: ImageAnalyzer.analyze(ctx.current))
            } else {
                PhotoStyle.fromLabel(styleName)
            }
            val strength = (args["strength"] as? Number)?.toFloat() ?: style.defaultStrength
            if (style == PhotoStyle.ORIGINAL) {
                return ToolOutcome.Skip("选择的是原图，不做影调处理")
            }
            val newImage = FilterProcessor.apply(ctx.current, style, strength)
            return ToolOutcome.Success(
                newImage = newImage,
                note = "「${style.label}」强度 ${fmt(strength)}",
                metrics = style.desc
            )
        }
    }

    /** 风格参考匹配（CDF） */
    object MatchStyle : AgentTool {
        override val id = "match_style"
        override val title = "影调匹配"
        override val description = "用直方图匹配把出片调子对齐到目标影调分布"
        override val argsDoc = """{"style": "胶片", "strength": 0~1}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val style = PhotoStyle.fromLabel(args["style"] as? String)
            val strength = (args["strength"] as? Number)?.toFloat() ?: 0.6f
            val w = ctx.current.width
            val h = ctx.current.height
            val pixels = IntArray(w * h)
            ctx.current.getPixels(pixels, 0, w, 0, 0, w, h)
            val before = HistogramMatcher.profile(pixels)
            val target = HistogramMatcher.profileOfBuiltin(style)
            HistogramMatcher.match(pixels, target, strength)
            val after = HistogramMatcher.profile(pixels)
            val distance = after.distanceTo(target)
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            out.setPixels(pixels, 0, w, 0, 0, w, h)
            return ToolOutcome.Success(
                newImage = out,
                note = "对齐「${style.label}」影调",
                metrics = "影调距离 ${String.format(java.util.Locale.US, "%.4f", distance)}"
            )
        }
    }

    /** 暗角 */
    object Vignette : AgentTool {
        override val id = "vignette"
        override val title = "添加暗角"
        override val description = "径向暗角，强化中心视觉引导"
        override val argsDoc = """{"strength": 0~0.6}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            if (args["skip"] == true) return ToolOutcome.Skip("已手动跳过暗角")
            val strength = (args["strength"] as? Number)?.toFloat() ?: 0.25f
            if (strength <= 0.02f) return ToolOutcome.Skip("不需要暗角")
            val newImage = mapPixels(ctx.current) { pix, w, h ->
                ToneOps.vignette(pix, w, h, strength, 0.55f)
            }
            return ToolOutcome.Success(
                newImage = newImage,
                note = "径向暗角 ${fmt(strength)}",
                metrics = ""
            )
        }
    }

    /** 超分（支持 12MP 原分辨率 / 32MP 端侧超分 / 50MP & 200MP 确认后云端超分） */
    object Upscale : AgentTool {
        override val id = "upscale"
        override val title = "超分辨率"
        override val description = "支持 12MP 原图、32MP 端侧超分或 50MP/200MP 云端超分"
        override val argsDoc = """{"scale": 2, "tier": "32MP|50MP|200MP|12MP"}"""

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val rawTier = (args["tier"] as? String)?.trim()?.uppercase().orEmpty()
            val tier = when (rawTier) {
                "12MP", "SKIP", "NONE" -> "12MP"
                "32MP" -> "32MP"
                "50MP" -> "50MP"
                "200MP" -> "200MP"
                else -> if (args["skip"] == true) "12MP" else "32MP"
            }
            if (tier == "12MP") {
                return ToolOutcome.Success(
                    note = "保持原分辨率（12MP）",
                    metrics = "${ctx.current.width}×${ctx.current.height}",
                    data = mapOf("upscale_tier" to "12MP")
                )
            }
            if (tier == "50MP" || tier == "200MP") {
                return ToolOutcome.Success(
                    note = "已选 $tier 云端超分（确认保存/发布后在即梦精修图上执行）",
                    metrics = "目标 $tier · 待确认后执行",
                    data = mapOf("upscale_tier" to tier)
                )
            }
            // 延迟提交模式（AI 沉浸拍摄）：先记录 32MP 档位，待确认后在即梦滤镜精修图上做条带 32MP 超分，
            // 既避免预览期 128MB 位图 OOM，也防止即梦出图把分辨率打回 4.7MP。
            if (args["defer_upscale"] == true) {
                return ToolOutcome.Success(
                    note = "已选 32MP 超分（确认保存/发布后在即梦精修图上执行）",
                    metrics = "目标 32MP · 待确认后执行",
                    data = mapOf("upscale_tier" to "32MP")
                )
            }
            val srcW = ctx.current.width
            val srcH = ctx.current.height
            if (srcW.toLong() * srcH.toLong() >= 28_000_000L) {
                return ToolOutcome.Success(
                    note = "原图已达高像素（${srcW}×${srcH}）",
                    metrics = "${srcW}×${srcH}",
                    data = mapOf("upscale_tier" to "32MP")
                )
            }
            val (dw, dh) = Upscaler.targetSize(srcW, srcH, 32f)
            val needBytes = Upscaler.estimatePeakBytes(srcW, srcH, dw, dh)
            val budget = Runtime.getRuntime().maxMemory() * 7L / 10L
            val targetMp = if (needBytes <= budget) 32f else 20f
            val out = Upscaler.upscaleSuperTo(ctx.current, targetMp)
            return ToolOutcome.Success(
                newImage = out,
                note = "32MP 条带超分",
                metrics = "${srcW}×${srcH} → ${out.width}×${out.height}",
                data = mapOf("upscale_tier" to "32MP")
            )
        }
    }

    // ==================== 网络 / 发布工具 ====================

    /** 生成文案（后端优先用视觉大模型，未配置时走确定性本地模板） */
    object Caption : AgentTool {
        override val id = "caption"
        override val title = "生成文案"
        override val description = "结合图片与地点生成候选文案"

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val styleName = ctx.preferredStyle?.label ?: ""
            return try {
                val resp = ApiClient.api.aiCaption(
                    body = AiCaptionRequest(
                        image_url = "",
                        location_name = ctx.locationName,
                        style = styleName,
                        count = 3
                    )
                )
                val list = resp.candidates.ifEmpty { listOf(resp.caption).filter { it.isNotBlank() } }
                if (list.isEmpty()) {
                    ToolOutcome.Failure("文案生成返回空结果", retryable = true)
                } else {
                    ToolOutcome.Success(
                        note = list.first(),
                        metrics = "供应商 ${resp.provider} · ${list.size} 个候选",
                        data = mapOf(
                            "caption" to list.first(),
                            "candidates" to list,
                            "provider" to resp.provider
                        )
                    )
                }
            } catch (ce: CancellationException) {
                // 取消不是"失败后重试一次"：必须原样抛回编排器，
                // 否则用户点了取消，重试循环还会再打一次网络请求。
                throw ce
            } catch (e: Exception) {
                ToolOutcome.Failure("文案生成失败：${e.message}", retryable = true)
            }
        }
    }

    /** 上传成品图，拿回服务端 URL */
    object Upload : AgentTool {
        override val id = "upload"
        override val title = "上传图片"
        override val description = "把处理后的成品图上传到服务端，换取可被他人访问的 URL"

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            return try {
                val bytes = ImageIo.compressToJpeg(ctx.current, maxEdge = ctx.maxEdge, quality = 92)
                val body = bytes.toRequestBody("image/jpeg".toMediaType())
                val part = MultipartBody.Part.createFormData("file", "agent_${System.currentTimeMillis()}.jpg", body)
                if (bytes.size > 19 * 1024 * 1024) {
                    return ToolOutcome.Failure("图片超过 20MB 限制（${bytes.size / 1024 / 1024}MB）", retryable = true)
                }
                val result = ApiClient.api.uploadImage(file = part)
                ToolOutcome.Success(
                    note = "上传成功",
                    metrics = "${result.width}×${result.height} · ${bytes.size / 1024}KB",
                    data = mapOf(
                        "url" to result.url,
                        "thumbnail_url" to result.thumbnail_url,
                        "width" to result.width,
                        "height" to result.height
                    )
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                ToolOutcome.Failure("上传失败：${e.message}", retryable = true)
            }
        }
    }

    /** 发布作品 */
    object Publish : AgentTool {
        override val id = "publish"
        override val title = "发布作品"
        override val description = "把成品与文案发布到社区，写入拍摄参数和 GPS"

        /** 发布所需的上下文由编排器通过 args 传入 */
        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val imageUrl = args["image_url"] as? String ?: return ToolOutcome.Failure("缺少 image_url")
            val thumbUrl = args["thumbnail_url"] as? String ?: imageUrl
            val caption = args["caption"] as? String ?: ""
            return try {
                val post = ApiClient.api.createPost(
                    body = PostCreateRequest(
                        image_url = imageUrl,
                        thumbnail_url = thumbUrl,
                        ai_caption = caption,
                        description = caption,
                        ai_enhanced = true,
                        location_name = ctx.locationName,
                        latitude = (args["latitude"] as? Number)?.toDouble() ?: 0.0,
                        longitude = (args["longitude"] as? Number)?.toDouble() ?: 0.0,
                        style = args["style"] as? String ?: "",
                        shutter_speed = ctx.exifNote["shutter"] ?: "",
                        iso = ctx.exifNote["iso"]?.toIntOrNull() ?: 100,
                        focal_length = ctx.exifNote["focal"] ?: "",
                        ev_value = ctx.exifNote["ev"] ?: "",
                        pixel_width = args["width"] as? Int ?: 0,
                        pixel_height = args["height"] as? Int ?: 0
                    )
                )
                ToolOutcome.Success(
                    note = "已发布 #${post.id}",
                    metrics = "「${post.description.take(16)}」",
                    data = mapOf("post_id" to post.id)
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                ToolOutcome.Failure("发布失败：${e.message}", retryable = true)
            }
        }
    }

    /** 与后端 Agent 对话（可选，用于解释性追问） */
    object Chat : AgentTool {
        override val id = "chat"
        override val title = "向助手提问"
        override val description = "把当前画面统计与问题发给 LLM，拿回建议"

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val message = args["message"] as? String ?: return ToolOutcome.Skip("没有提问")
            return try {
                val stats = ctx.stats?.toMap() ?: emptyMap()
                val resp = ApiClient.api.chatWithAi(
                    body = AiChatRequest(message = message, image_stats = stats)
                )
                ToolOutcome.Success(note = resp.reply, metrics = "供应商 ${resp.provider}")
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                ToolOutcome.Failure("对话失败：${e.message}", retryable = true)
            }
        }
    }

    /** 一键自适应增强（统一接通 ImagePipeline 门面，消除孤立代码） */
    object OneTapEnhance : AgentTool {
        override val id = "one_tap_enhance"
        override val title = "一键自适应增强"
        override val description = "通过 ImagePipeline 门面完成分析→决策→增强→评估闭环"

        override suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome {
            val result = ImagePipeline.autoEnhance(
                source = ctx.current,
                preferredStyle = ctx.preferredStyle,
                maxEdge = ctx.maxEdge
            )
            ctx.stats = result.statsAfter
            return ToolOutcome.Success(
                newImage = result.output,
                note = result.steps.lastOrNull() ?: "自适应增强完成",
                metrics = "质量 ${result.statsBefore.qualityScore} → ${result.statsAfter.qualityScore} · ${result.elapsedMs}ms"
            )
        }
    }

    // ==================== 注册表 ====================

    val ALL: List<AgentTool> = listOf(
        Analyze, OneTapEnhance, AutoExposure, AutoWhiteBalance, Denoise, LocalContrast,
        Sharpen, AutoFilter, ApplyFilter, MatchStyle, Vignette, Upscale,
        Caption, Upload, Publish, Chat
    )

    private val byId: Map<String, AgentTool> = ALL.associateBy { it.id }

    fun find(id: String): AgentTool? = byId[id]

    fun ids(): List<String> = ALL.map { it.id }

    /** 给 LLM 的工具清单描述（也可以直接当论文的"Agent 能力表"） */
    fun describeAll(): String = ALL.joinToString("\n") { "- ${it.id}: ${it.description}" }

    // ==================== 工具函数 ====================

    private inline fun mapPixels(
        src: Bitmap,
        crossinline block: (IntArray, Int, Int) -> Unit
    ): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        block(pixels, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun fmt(v: Float): String = String.format(java.util.Locale.US, "%.2f", v)

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.3f", v)

    /** 供外部计算指标 */
    fun qualityStats(bitmap: Bitmap): ImageStats = ImageAnalyzer.analyze(bitmap)

    fun imageDistance(a: Bitmap, b: Bitmap): Double =
        if (a.width == b.width && a.height == b.height) ImageQuality.psnr(a, b) else 0.0
}