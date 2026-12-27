package com.example.mpfor200.screens.ai

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.SettingsContent
import com.example.mpfor200.screens.LocalFeed
import com.example.mpfor200.ui.theme.AppColor
import com.kyant.backdrop.backdrops.rememberLayerBackdrop

/** A manual handoff only. No countdown, simulated completion, automatic setting or return. */
internal class GuidedVisit(val command: AppShortcut) {
    var stopped by mutableStateOf(false)
}
internal class GuideSession {
    var pending by mutableStateOf<AppShortcut?>(null)
        private set
    var visit by mutableStateOf<GuidedVisit?>(null)
        private set
    var generation by mutableIntStateOf(0)
        private set
    fun offer(command: AppShortcut) { stop(); pending = command }
    fun open(command: AppShortcut) { stop(); visit = GuidedVisit(command) }
    fun stop() {
        generation++
        pending = null
        visit?.stopped = true
        visit = null
    }
}

@Composable
internal fun GuideOffer(guide: GuideSession, onOpen: (AppShortcut) -> Unit) {
    val command = guide.pending ?: return
    val generation = guide.generation
    val shape = RoundedCornerShape(21.dp)
    val colors = AppColor
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(shape)
        .background(colors.backgroundElevated).border(1.dp, colors.stroke, shape).padding(6.dp)
        .testTag("guideOffer"), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clip(shape).clickable {
            if (guide.pending === command && guide.generation == generation) onOpen(command)
        }.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(command.title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("前往" + command.path, fontSize = 11.sp, color = colors.textSecondary)
            }
            Icon(Icons.Rounded.ArrowForward, "打开", tint = colors.accent, modifier = Modifier.size(18.dp))
        }
        IconButton(onClick = { if (guide.pending === command && guide.generation == generation) guide.stop() }) {
            Icon(Icons.Rounded.Close, "关闭", tint = colors.textSecondary, modifier = Modifier.size(19.dp))
        }
    }
}

@Composable
internal fun GuideHost(guide: GuideSession, onBack: () -> Unit) {
    val visit = guide.visit
    BackHandler(visit != null) { if (guide.visit === visit) onBack() }
    AnimatedContent(
        modifier = Modifier.fillMaxSize(), targetState = visit,
        transitionSpec = {
            (fadeIn(tween(250)) + slideInHorizontally(tween(330)) { if (targetState == null) 0 else it / 3 })
                .togetherWith(fadeOut(tween(275)) + slideOutHorizontally(tween(290)) { it / 4 })
        }, label = "手动跳转"
    ) { step ->
        if (step != null) key(step) {
            VisitDestination(step, onBack = { if (guide.visit === step) onBack() })
        }
    }
}

@Composable
private fun VisitDestination(visit: GuidedVisit, onBack: () -> Unit) {
    val colors = AppColor
    val map = visit.command == AppShortcut.Map
    Box(Modifier.fillMaxSize().background(colors.background).testTag("guidedDestination")) {
        if (map) {
            val backdrop = rememberLayerBackdrop()
            val context = LocalContext.current
            LocalFeed(backdrop = backdrop, autoLocate = false,
                onOpenCameraWithStyle = { index ->
                    context.startActivity(android.content.Intent(context,
                        com.example.mpfor200.screens.CameraActivity::class.java).putExtra("cameraStyleIndex", index))
                })
            Row(Modifier.align(Alignment.TopCenter).systemBarsPadding().padding(16.dp)
                .clip(RoundedCornerShape(28.dp)).background(colors.backgroundElevated).padding(start = 18.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("本地地图", color = colors.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                TextButton(onClick = onBack) { Text("返回", color = colors.accent) }
            }
        } else {
            SettingsContent(onBack = onBack, visit = visit)
        }
    }
}
