package com.example.mpfor200.screens.ai

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.server.AiAstronomyBrief
import com.example.mpfor200.server.AiChatAction
import com.example.mpfor200.server.AiNearbySpot
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.StatusBadgeTone
import com.example.mpfor200.ui.effects.ThinkingOrb
import com.example.mpfor200.ui.theme.FontSize
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

internal data class DotChatTurn(
    val userText: String,
    val reply: String,
    val provider: String = "local",
    val refusedOffTopic: Boolean = false,
    val failed: Boolean = false,
    val actions: List<AiChatAction> = emptyList(),
    val nearbySpots: List<AiNearbySpot> = emptyList(),
    val astronomy: AiAstronomyBrief? = null,
    val toolsUsed: List<String> = emptyList()
)

internal data class SavedDotChatSession(
    val summary: String,
    val compressedUpTo: Int,
    val turns: List<DotChatTurn>
)

internal object DotChatSessionStore {
    private const val PREF = "ai_dot_chat_session_v1"
    private const val KEY_JSON = "dot_chat_json"
    private const val MAX_STORED_TURNS = 40

    fun save(ctx: Context, summary: String, compressedUpTo: Int, turns: List<DotChatTurn>) {
        runCatching {
            val trimmed = if (turns.size > MAX_STORED_TURNS) {
                val dropped = turns.size - MAX_STORED_TURNS
                turns.drop(dropped) to (compressedUpTo - dropped).coerceAtLeast(0)
            } else {
                turns to compressedUpTo.coerceAtLeast(0)
            }
            val root = JSONObject().apply {
                put("summary", summary)
                put("compressedUpTo", trimmed.second)
                val arr = JSONArray()
                trimmed.first.forEach { t ->
                    arr.put(
                        JSONObject().apply {
                            put("userText", t.userText)
                            put("reply", t.reply)
                            put("provider", t.provider)
                            put("refusedOffTopic", t.refusedOffTopic)
                            put("failed", t.failed)
                            put("toolsUsed", JSONArray(t.toolsUsed))
                            put(
                                "actions",
                                JSONArray().apply {
                                    t.actions.forEach { a ->
                                        put(
                                            JSONObject().apply {
                                                put("type", a.type)
                                                put("target", a.target)
                                                put("label", a.label)
                                                put("subtitle", a.subtitle)
                                                put("extra", a.extra)
                                            }
                                        )
                                    }
                                }
                            )
                            put(
                                "nearbySpots",
                                JSONArray().apply {
                                    t.nearbySpots.forEach { s ->
                                        put(
                                            JSONObject().apply {
                                                put("name", s.name)
                                                s.post_id?.let { put("post_id", it) }
                                                if (s.distance_km != null) put("distance_km", s.distance_km)
                                                put("post_count", s.post_count)
                                                put("styles", JSONArray(s.styles))
                                                put("tip", s.tip)
                                            }
                                        )
                                    }
                                }
                            )
                            t.astronomy?.let { astro ->
                                put(
                                    "astronomy",
                                    JSONObject().apply {
                                        put("date", astro.date)
                                        put("city", astro.city)
                                        put("sunrise", astro.sunrise)
                                        put("sunset", astro.sunset)
                                        put("golden_hour", astro.golden_hour)
                                        put("blue_hour", astro.blue_hour)
                                        put("sunset_azimuth", astro.sunset_azimuth)
                                        put("moon_phase", astro.moon_phase)
                                        put("upcoming_events", JSONArray(astro.upcoming_events))
                                    }
                                )
                            }
                        }
                    )
                }
                put("turns", arr)
            }
            ctx.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_JSON, root.toString())
                .apply()
        }
    }

    fun load(ctx: Context): SavedDotChatSession? = runCatching {
        val raw = ctx.applicationContext
            .getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY_JSON, null)
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val root = JSONObject(raw)
        val arr = root.optJSONArray("turns") ?: JSONArray()
        val turns = buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val actArr = o.optJSONArray("actions") ?: JSONArray()
                val actions = buildList {
                    for (j in 0 until actArr.length()) {
                        val a = actArr.optJSONObject(j) ?: continue
                        add(
                            AiChatAction(
                                type = a.optString("type", "navigate"),
                                target = a.optString("target", ""),
                                label = a.optString("label", ""),
                                subtitle = a.optString("subtitle", ""),
                                extra = a.optString("extra", "")
                            )
                        )
                    }
                }
                val spotArr = o.optJSONArray("nearbySpots") ?: JSONArray()
                val spots = buildList {
                    for (j in 0 until spotArr.length()) {
                        val s = spotArr.optJSONObject(j) ?: continue
                        val stArr = s.optJSONArray("styles") ?: JSONArray()
                        val styles = buildList {
                            for (k in 0 until stArr.length()) {
                                stArr.optString(k).takeIf { it.isNotBlank() }?.let(::add)
                            }
                        }
                        add(
                            AiNearbySpot(
                                name = s.optString("name", ""),
                                post_id = s.optInt("post_id", 0).takeIf { it > 0 },
                                distance_km = if (s.has("distance_km") && !s.isNull("distance_km")) {
                                    s.optDouble("distance_km")
                                } else null,
                                post_count = s.optInt("post_count", 0),
                                styles = styles,
                                tip = s.optString("tip", "")
                            )
                        )
                    }
                }
                val astro = o.optJSONObject("astronomy")?.let { a ->
                    val evArr = a.optJSONArray("upcoming_events") ?: JSONArray()
                    val events = buildList {
                        for (k in 0 until evArr.length()) {
                            evArr.optString(k).takeIf { it.isNotBlank() }?.let(::add)
                        }
                    }
                    AiAstronomyBrief(
                        date = a.optString("date", ""),
                        city = a.optString("city", ""),
                        sunrise = a.optString("sunrise", ""),
                        sunset = a.optString("sunset", ""),
                        golden_hour = a.optString("golden_hour", ""),
                        blue_hour = a.optString("blue_hour", ""),
                        sunset_azimuth = a.optString("sunset_azimuth", ""),
                        moon_phase = a.optString("moon_phase", ""),
                        upcoming_events = events
                    )
                }
                val toolsArr = o.optJSONArray("toolsUsed") ?: JSONArray()
                val toolsUsed = buildList {
                    for (k in 0 until toolsArr.length()) {
                        toolsArr.optString(k).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
                add(
                    DotChatTurn(
                        userText = o.optString("userText", ""),
                        reply = o.optString("reply", ""),
                        provider = o.optString("provider", "local"),
                        refusedOffTopic = o.optBoolean("refusedOffTopic", false),
                        failed = o.optBoolean("failed", false),
                        actions = actions,
                        nearbySpots = spots,
                        astronomy = astro,
                        toolsUsed = toolsUsed
                    )
                )
            }
        }
        SavedDotChatSession(
            summary = root.optString("summary", ""),
            compressedUpTo = root.optInt("compressedUpTo", 0),
            turns = turns
        )
    }.getOrNull()

    fun clear(ctx: Context) {
        runCatching {
            ctx.applicationContext
                .getSharedPreferences(PREF, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_JSON)
                .apply()
        }
    }
}

internal val DOT_QUICK_PROMPTS = listOf(
    "今天日落几点，附近哪拍最好看？",
    "近期有流星雨、月食或日全食吗？",
    "帮我规划一条附近半日外拍路线",
    "索尼 A7C2 和富士 X-T5 参数价格对比",
    "软件里的署名水印和云端滤镜怎么开？"
)

internal val TASK_QUICK_PROMPTS = listOf(
    "去掉背景里多余的路人",
    "让夕阳光线更温暖通透",
    "把天空换成淡淡的晚霞云层",
    "把衣服颜色换成低饱和藏蓝色"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DotChatEmptyHero(
    username: String,
    locationLabel: String,
    onQuickPrompt: (String) -> Unit
) {
    val greeting = remember {
        when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 5..11 -> "早上好"
            in 12..17 -> "下午好"
            else -> "晚上好"
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.AutoAwesome,
            contentDescription = null,
            tint = AppColor.accent,
            modifier = Modifier.size(54.dp)
        )
        Spacer(Modifier.height(Space.l))
        Text(
            text = if (username.isNotBlank()) "$greeting，$username" else "$greeting，准备去哪拍？",
            color = AppColor.textPrimary,
            fontSize = 27.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Space.xs))
        Text(
            text = "拍摄路线 · 附近打卡地 · 日落天象 · 器材参数 · 软件指南",
            color = AppColor.textMuted,
            fontSize = FontSize.caption,
            textAlign = TextAlign.Center
        )
        if (locationLabel.isNotBlank()) {
            Spacer(Modifier.height(Space.m))
            Row(
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.72f else 0.86f))
                    .border(0.6.dp, AppColor.stroke.copy(alpha = 0.55f), RoundedCornerShape(percent = 50))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = AppColor.accent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = locationLabel,
                    color = AppColor.textSecondary,
                    fontSize = FontSize.micro,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(Space.xxl))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DOT_QUICK_PROMPTS.forEach { prompt ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(percent = 50))
                        .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.76f else 0.88f))
                        .border(0.7.dp, AppColor.stroke.copy(alpha = 0.55f), RoundedCornerShape(percent = 50))
                        .clickable { onQuickPrompt(prompt) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) {
                    Text(
                        text = prompt,
                        color = AppColor.textPrimary,
                        fontSize = FontSize.caption,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun DotMemoryBanner(summary: String) {
    if (summary.isBlank()) return
    var expanded by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.78f else 0.88f))
            .border(0.6.dp, AppColor.accent.copy(alpha = 0.30f), RoundedCornerShape(Radius.l))
            .clickable { expanded = !expanded }
            .padding(horizontal = Space.m, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Compress,
                contentDescription = null,
                tint = AppColor.accent,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "已自动压缩早期上下文 · 持续记住你的摄影偏好",
                color = AppColor.textSecondary,
                fontSize = FontSize.micro,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = AppColor.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
        AnimatedVisibility(visible = expanded) {
            Text(
                text = summary,
                color = AppColor.textMuted,
                fontSize = FontSize.micro,
                lineHeight = 18.sp,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
internal fun DotChatAiBlock(
    turn: DotChatTurn,
    onActionClick: (AiChatAction) -> Unit,
    onSpotClick: (AiNearbySpot) -> Unit,
    progress: String? = null,
    displayReply: String? = null,
    animateNewParagraph: Boolean = false,
    onReplyLongPress: (() -> Unit)? = null
) {
    val palette = AppColor
    val tone = when {
        turn.failed -> StatusBadgeTone.Error
        turn.refusedOffTopic -> StatusBadgeTone.Warning
        else -> StatusBadgeTone.Accent
    }
    val badge = remember(palette, tone) { palette.statusBadge(tone) }
    Column(Modifier.fillMaxWidth().padding(vertical = Space.xs)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)) {
            if (progress != null) ThinkingOrb(Modifier.size(24.dp))
            else Icon(Icons.Rounded.AutoAwesome, null, tint = badge.content, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text("Dot", color = AppColor.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            if (progress != null) {
                Spacer(Modifier.width(8.dp))
                Text(ChatPresentationState.progressLabel(turn.reply.isNotBlank(),progress),
                    color = AppColor.textSecondary, fontSize = 12.sp)
            }
        }
        if (turn.toolsUsed.isNotEmpty() && !turn.refusedOffTopic && !turn.failed) {
            var expanded by remember { mutableStateOf(false) }
            Column(Modifier.clip(RoundedCornerShape(14.dp))
                .background(AppColor.backgroundElevated.copy(alpha = .68f))
                .clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("已调用 · " + turn.toolsUsed.joinToString("  /  "), color = AppColor.textSecondary,
                        fontSize = 12.sp, modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(4.dp))
                    Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        if (expanded) "收起工具" else "查看工具", tint = AppColor.textSecondary, modifier = Modifier.size(16.dp))
                }
                AnimatedVisibility(expanded) {
                    Column(Modifier.padding(top = 5.dp)) {
                        turn.toolsUsed.forEach { name ->
                            val detail = when (name) {
                                "意图识别" -> "识别了拍摄或应用操作需求"
                                "匹配拍摄预设" -> "准备拍摄参数，点卡片后生效"
                                "查找入口", "页面直达" -> "匹配应用内的功能入口"
                                "承接上轮建议" -> "根据上一条提议继续回答"
                                "天文推算" -> "按日期和地点计算日出、日落与蓝调时间"
                                "附近打卡地" -> "检索社区已公开的实拍作品"
                                "手机定位" -> "获取当前拍摄位置"
                                else -> "已返回结果"
                            }
                            Text("·  $name  $detail", color = AppColor.textSecondary, fontSize = 12.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(7.dp))
        }

        if (turn.refusedOffTopic || turn.failed) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(percent = 50))
                    .background(badge.container)
                    .padding(horizontal = Space.s, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Rounded.Info,
                    contentDescription = null,
                    tint = badge.content,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (turn.failed) "连接异常" else "仅回答摄影与留白相关话题",
                    color = badge.content,
                    fontSize = FontSize.label,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(Space.xs))
        }

        // Only the ordinary live reply may supply a visible prefix. Actual turn
        // data, status, action cards and historical messages retain their original values.
        val visibleReply = displayReply ?: turn.reply
        val messages = remember(visibleReply) { dotParagraphs(visibleReply) }
        // Only a final, complete plain reply may expose the optional quote action.
        // The actual caller still independently rechecks the selected canonical turn.
        val quoteCallback = rememberUpdatedState(onReplyLongPress)
        val canQuote = onReplyLongPress != null && progress.isNullOrBlank() &&
            !animateNewParagraph && visibleReply == turn.reply && visibleReply.isNotBlank() &&
            !turn.failed && !turn.refusedOffTopic && turn.actions.isEmpty() &&
            turn.nearbySpots.isEmpty() && turn.astronomy == null && turn.toolsUsed.isEmpty()
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            messages.forEachIndexed { index, paragraph ->
                key(index) {
                    val tail = index == messages.lastIndex
                    val paragraphOpacity = if (animateNewParagraph && tail) {
                        val fade = remember { Animatable(0.78f) }
                        LaunchedEffect(Unit) { fade.animateTo(1f,tween(180)) }
                        fade.value
                    } else 1f
                    Text(
                        text = paragraph,
                        color = AppColor.textPrimary,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        modifier = Modifier.padding(end = 18.dp)
                            .graphicsLayer { alpha = paragraphOpacity }
                            .clip(RoundedCornerShape(if (index == 0) 18.dp else 6.dp, 18.dp, 18.dp, if (tail) 18.dp else 6.dp))
                            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) .89f else .81f))
                            .then(if (canQuote) Modifier
                                .pointerInput(turn) {
                                    detectTapGestures(onLongPress = { quoteCallback.value?.invoke() })
                                }
                                .semantics {
                                    onLongClick(label = "精确回复") {
                                        quoteCallback.value?.invoke()
                                        true
                                    }
                                } else Modifier)
                            .padding(horizontal = 15.dp, vertical = 11.dp)
                    )
                }
            }
        }

        turn.astronomy?.let { astro ->
            Spacer(Modifier.height(Space.m))
            AstronomyBriefCard(astro)
        }

        if (turn.nearbySpots.isNotEmpty()) {
            Spacer(Modifier.height(Space.m))
            NearbySpotsCard(spots = turn.nearbySpots, onSpotClick = onSpotClick)
        }

        if (turn.actions.isNotEmpty()) {
            Spacer(Modifier.height(Space.m))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                turn.actions.forEach { action ->
                    ChatActionCard(action = action, onClick = { onActionClick(action) })
                }
            }
        }
    }
}

@Composable
private fun AstronomyBriefCard(astro: AiAstronomyBrief) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.82f else 0.90f))
            .border(0.7.dp, AppColor.accent.copy(alpha = 0.32f), RoundedCornerShape(Radius.l))
            .padding(Space.m),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.WbTwilight,
                contentDescription = null,
                tint = AppColor.accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "${astro.city} · ${astro.date} 光线与天象",
                color = AppColor.textPrimary,
                fontSize = FontSize.caption,
                fontWeight = FontWeight.SemiBold
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.m)) {
            Text("日出 ${astro.sunrise}", color = AppColor.textSecondary, fontSize = FontSize.micro)
            Text("日落 ${astro.sunset}", color = AppColor.accent, fontSize = FontSize.micro, fontWeight = FontWeight.Medium)
            if (astro.sunset_azimuth.isNotBlank()) {
                Text(
                    astro.sunset_azimuth,
                    color = AppColor.textMuted,
                    fontSize = FontSize.micro,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Text(
            text = "黄金时刻 ${astro.golden_hour}  ·  蓝调时刻 ${astro.blue_hour}",
            color = AppColor.textSecondary,
            fontSize = FontSize.micro
        )
        if (astro.moon_phase.isNotBlank()) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Rounded.NightsStay,
                    contentDescription = null,
                    tint = AppColor.textMuted,
                    modifier = Modifier.padding(top = 2.dp).size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = astro.moon_phase,
                    color = AppColor.textMuted,
                    fontSize = FontSize.micro,
                    lineHeight = 17.sp
                )
            }
        }
        if (astro.upcoming_events.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            astro.upcoming_events.take(3).forEach { ev ->
                Text(
                    text = "• $ev",
                    color = AppColor.textSecondary,
                    fontSize = FontSize.micro,
                    lineHeight = 17.sp
                )
            }
        }
    }
}

@Composable
private fun NearbySpotsCard(
    spots: List<AiNearbySpot>,
    onSpotClick: (AiNearbySpot) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(AppColor.backgroundElevated.copy(alpha = if (AppColor.isDark) 0.80f else 0.88f))
            .border(0.7.dp, AppColor.stroke.copy(alpha = 0.55f), RoundedCornerShape(Radius.l))
            .padding(Space.m),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.LocationOn,
                contentDescription = null,
                tint = AppColor.accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "社区实拍机位",
                color = AppColor.textPrimary,
                fontSize = FontSize.caption,
                fontWeight = FontWeight.SemiBold
            )
        }
        spots.forEach { spot ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.m))
                    .background(AppColor.surfaceSunken.copy(alpha = 0.7f))
                    .clickable { onSpotClick(spot) }
                    .padding(horizontal = Space.m, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = spot.name,
                        color = AppColor.textPrimary,
                        fontSize = FontSize.caption,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (spot.tip.isNotBlank()) {
                        Text(
                            text = "${spot.tip} · ${spot.post_count} 篇实拍",
                            color = AppColor.textMuted,
                            fontSize = FontSize.micro,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = AppColor.textMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun ChatActionCard(
    action: AiChatAction,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(AppColor.backgroundElevated.copy(alpha = .91f))
            .border(0.7.dp, AppColor.accent.copy(alpha = 0.35f), RoundedCornerShape(Radius.l))
            .clickable(onClick = onClick)
            .padding(horizontal = Space.m, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(AppColor.accent.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = iconForActionTarget(action.target),
                contentDescription = null,
                tint = AppColor.accent,
                modifier = Modifier.size(17.dp)
            )
        }
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f)) {
            Text(
                text = action.label.ifBlank { "前往查看" },
                color = AppColor.textPrimary,
                fontSize = FontSize.label,
                fontWeight = FontWeight.Medium
            )
            if (action.subtitle.isNotBlank()) {
                Text(
                    text = action.subtitle,
                    color = AppColor.textSecondary,
                    fontSize = FontSize.micro,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = AppColor.accent,
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun iconForActionTarget(target: String): ImageVector = when (target) {
    "settings" -> Icons.Rounded.Settings
    "camera" -> Icons.Rounded.CameraAlt
    "ai_task" -> Icons.Rounded.AutoAwesome
    "map", "local_map" -> Icons.Rounded.LocationOn
    "photo_editor" -> Icons.Rounded.Tune
    "create_post" -> Icons.Rounded.Publish
    "search" -> Icons.Rounded.Explore
    "gallery" -> Icons.Rounded.PhotoLibrary
    "my_photos" -> Icons.Rounded.Image
    "my_favorites" -> Icons.Rounded.FavoriteBorder
    "user_info" -> Icons.Rounded.Person
    else -> Icons.Rounded.AutoAwesome
}
