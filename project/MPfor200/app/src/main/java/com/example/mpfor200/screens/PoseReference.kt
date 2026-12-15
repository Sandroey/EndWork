package com.example.mpfor200.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.imaging.PortraitTarget
import com.example.mpfor200.imaging.pose.*
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.rememberPalette
import kotlin.math.abs

@Composable
private fun PoseChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text, color = if (selected) AppColor.accentOn else AppColor.textSecondary,
        fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clip(CircleShape)
            .background(if (selected) AppColor.accent else AppColor.surfaceRaised)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PoseSheet(
    selected: Int, angle: PoseView, mirror: Boolean, onDismiss: () -> Unit,
    onChoose: (Int, PoseView, Boolean) -> Unit
) {
    val poses = PoseLibrary.all
    var group by rememberSaveable { mutableStateOf(poses.getOrNull(selected)?.group ?: "全部") }
    var view by rememberSaveable { mutableStateOf(angle) }
    var mirrored by rememberSaveable { mutableStateOf(mirror) }
    var depth by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val bookmarks = remember(context) { PoseBookmarks(context) }
    var saved by remember { mutableStateOf(bookmarks.load()) }
    val favorites = group == "收藏"
    val choices = remember(group, view, mirrored, saved) {
        if (favorites) saved.sortedBy { it.key }
        else poses.filter { group == "全部" || it.group == group }.map { PosePreset(it, view, mirrored) }
    }
    val ink = AppColor.textPrimary
    val accent = AppColor.accent
    val paper = lerp(AppColor.backgroundElevated, ink, 0.045f)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = AppColor.backgroundElevated, dragHandle = null
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.84f).navigationBarsPadding().testTag("poseGallery")) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp)
                .size(38.dp, 4.dp).background(AppColor.strokeStrong, CircleShape))
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("动作库", color = ink, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Text("  ${choices.size}", color = AppColor.textMuted, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                PoseChip(if (depth) "深度" else "线稿", depth) { depth = !depth }
                Spacer(Modifier.width(6.dp))
                if (!favorites) PoseChip("镜像", mirrored) { mirrored = !mirrored }
                Icon(Icons.Rounded.Close, contentDescription = "关闭姿势库", tint = ink,
                    modifier = Modifier.size(42.dp).clip(CircleShape).clickable(onClick = onDismiss).padding(9.dp))
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                for (item in listOf("全部", "收藏") + PoseLibrary.groups) {
                    PoseChip(item, group == item) { group = item }
                }
            }
            if (favorites) {
                Text(
                    if (choices.isEmpty()) "点击动作卡片的书签，保存当前角度和镜像方向" else "保留收藏时的角度和镜像方向",
                    color = AppColor.textSecondary, fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
            } else Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).background(paper, CircleShape).padding(3.dp)) {
                PoseView.entries.forEach { option ->
                    Box(
                        Modifier.weight(1f).clip(CircleShape)
                            .background(if (view == option) AppColor.backgroundElevated else Color.Transparent)
                            .clickable { view = option }.padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(option.title, fontSize = 12.sp, color = if (view == option) accent else AppColor.textSecondary,
                            fontWeight = if (view == option) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            key(group) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(100.dp), modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 30.dp),
                    horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(choices, key = { it.key }) { choice ->
                        val pose = choice.pose
                        val index = poses.indexOf(pose)
                        val current = selected == index && choice.view == angle && choice.mirrored == mirror
                        val diagram = remember(choice) { choice.diagram }
                        Column(
                            Modifier.clip(RoundedCornerShape(15.dp)).background(paper)
                                .border(1.dp, if (current) accent else AppColor.stroke, RoundedCornerShape(15.dp))
                                .clickable { onChoose(index, choice.view, choice.mirrored) },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.fillMaxWidth().aspectRatio(0.85f)) {
                                Canvas(Modifier.fillMaxSize()) {
                                    drawPose(diagram, diagram.fit(size.width, size.height, 0.84f, Offset.Zero),
                                        ink, paper, accent, false, depth)
                                }
                                val marked = choice in saved
                                Icon(if (marked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = if (marked) "取消收藏${pose.name}" else "收藏${pose.name}",
                                    tint = if (marked) accent else AppColor.textMuted,
                                    modifier = Modifier.align(Alignment.TopStart).size(34.dp).clip(CircleShape)
                                        .clickable { saved = bookmarks.toggle(choice) }.padding(8.dp))
                                if (current) {
                                    Icon(Icons.Rounded.Check, contentDescription = "当前姿势", tint = AppColor.accentOn,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                                            .size(18.dp).background(accent, CircleShape).padding(3.dp))
                                }
                            }
                            if (favorites) Text(
                                choice.view.title + if (choice.mirrored) " · 镜像" else "",
                                color = accent, fontSize = 10.sp
                            )
                            Text(pose.name, color = ink, fontSize = 12.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 10.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PoseOverlay(
    advice: PoseAdvice, manual: Boolean, people: PortraitTarget?, body: BodyPose?, scene: SceneTransform?,
    onAdjust: (PosePreset) -> Unit
) {
    val preset = advice.preset
    val (pose, view, mirrored) = preset
    val accent = rememberPalette(dark = true).accent
    val diagram = remember(preset) { preset.diagram }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("poseReference")) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val placement = remember(advice, diagram, width, height) { advice.place(diagram, width / height) }
        val projection = if (scene != null) placement?.project(diagram, scene, width, height) else null
        val eyes = projection?.map(diagram.eyes)
        val message = when {
            scene == null && (advice.anchor != null || advice.ground != null) -> "请转回原来的场景"
            projection == null && advice.ground != null -> "此处不适合该动作，仅展示小样"
            projection == null && people == null -> "动作参考 · 等待人物入镜"
            projection == null -> "请参考小样调整姿势"
            eyes == null || eyes.x !in 0f..width || eyes.y !in 0f..height -> "站位在画面外，请转回原处"
            people == null -> "站位已固定 · 请按轮廓入镜"
            people.count != 1 -> "站位已固定 · 按轮廓调整"
            abs(people.eyesX - eyes.x / width) > 0.065f ->
                if (people.eyesX > eyes.x / width) "人物向画面左侧移" else "人物向画面右侧移"
            abs(people.eyesY - eyes.y / height) > 0.07f -> "请对照轮廓调整站姿"
            else -> {
                // 只对有检测值的手腕给方向提示，左右以当前画面为准。
                val wrist = listOf(Joint.L_WRIST, Joint.R_WRIST).mapNotNull { joint ->
                    val actual = body?.points?.get(joint) ?: return@mapNotNull null
                    val goal = diagram.joints[joint] ?: return@mapNotNull null
                    joint to (actual.y - projection.map(goal).y / height)
                }.maxByOrNull { abs(it.second) }
                if (wrist == null || abs(wrist.second) < 0.09f) "头部已对齐，放松肩膀"
                else (if (wrist.first == Joint.L_WRIST) "画面左侧手臂" else "画面右侧手臂") +
                    if (wrist.second > 0f) "抬高一点" else "放低一点"
            }
        }
        if (projection != null) Canvas(Modifier.fillMaxSize().testTag("poseOutline")) {
            drawPose(diagram, projection, Color.White, Color.Black, accent, true)
        }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)
                .background(Color.Black.copy(alpha = 0.58f), RoundedCornerShape(16.dp)).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (projection == null) {
                Canvas(Modifier.size(40.dp, 50.dp).testTag("poseSample")) {
                    drawPose(diagram, diagram.fit(size.width, size.height, 0.88f, Offset.Zero),
                        Color.White, Color.Black, accent, true)
                }
            }
            Column(Modifier.weight(1f).padding(start = 6.dp, top = 6.dp, bottom = 6.dp)) {
                val origin = when {
                    manual -> "自选"
                    advice.matched -> "相近动作"
                    advice.cloud -> "AI 推荐"
                    else -> "推荐"
                }
                Text("$origin · ${pose.name}", color = Color.White, fontSize = 13.sp, maxLines = 1,
                    fontWeight = FontWeight.Medium, overflow = TextOverflow.Ellipsis)
                Text(message, color = Color.White.copy(alpha = 0.86f),
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(view.title, color = accent, fontSize = 12.sp,
                modifier = Modifier.clip(CircleShape).clickable {
                    onAdjust(preset.copy(view = PoseView.entries[(view.ordinal + 1) % PoseView.entries.size]))
                }.padding(9.dp))
            Icon(Icons.Rounded.Flip, contentDescription = "镜像姿势", tint = if (mirrored) accent else Color.White,
                modifier = Modifier.size(38.dp).clip(CircleShape).clickable {
                    onAdjust(preset.copy(mirrored = !mirrored))
                }.padding(9.dp))
        }
    }
}
