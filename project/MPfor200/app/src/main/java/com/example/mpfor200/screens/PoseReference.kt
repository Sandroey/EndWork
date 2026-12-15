package com.example.mpfor200.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.input.pointer.pointerInput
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
    pose: Pose, view: PoseView, mirrored: Boolean, people: PortraitTarget?,
    onPick: () -> Unit, onView: (PoseView) -> Unit, onFlip: () -> Unit, onExit: () -> Unit
) {
    val accent = rememberPalette(dark = true).accent
    val diagram = remember(pose, view, mirrored) { PoseSkeleton.project(pose, view, mirrored) }
    var zoom by remember(pose, view) { mutableFloatStateOf(0.77f) }
    var pan by remember(pose, view) { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val projection = diagram.fit(width, height, zoom, pan)
        val eyes = projection.map(diagram.eyes)
        val message = when {
            people == null -> "拖动或双指缩放参考线"
            people.count != 1 -> "多人入镜，按参考线手动调整"
            abs(people.eyesX - eyes.x / width) > 0.06f ->
                if (people.eyesX > eyes.x / width) "脸部向画面左侧移一点" else "脸部向画面右侧移一点"
            abs(people.eyesY - eyes.y / height) > 0.05f ->
                if (people.eyesY > eyes.y / height) "脸部向画面上方移一点" else "脸部向画面下方移一点"
            else -> "头部位置合适，按参考线调整四肢"
        }
        Canvas(
            Modifier.fillMaxSize().pointerInput(pose, view, width, height) {
                detectTransformGestures { centroid, delta, scale, _ ->
                    val next = (zoom * scale).coerceIn(0.35f, 1.8f)
                    val pivot = Offset(centroid.x / width - 0.5f, centroid.y / height - 0.5f)
                    val adjusted = pivot + (pan - pivot) * (next / zoom) + Offset(delta.x / width, delta.y / height)
                    pan = Offset(adjusted.x.coerceIn(-0.42f, 0.42f), adjusted.y.coerceIn(-0.42f, 0.42f))
                    zoom = next
                }
            }
        ) {
            drawPose(diagram, projection, Color.White, Color.Black, accent, true)
        }
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)
                .background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(horizontal = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(pose.name, modifier = Modifier.weight(1f).clip(CircleShape).clickable(onClick = onPick)
                .padding(horizontal = 9.dp, vertical = 10.dp), color = Color.White, fontSize = 12.sp, maxLines = 1)
            Text(view.title, color = accent, fontSize = 12.sp,
                modifier = Modifier.clip(CircleShape).clickable {
                    onView(PoseView.entries[(view.ordinal + 1) % PoseView.entries.size])
                }.padding(9.dp))
            Icon(Icons.Rounded.Flip, contentDescription = "镜像姿势", tint = if (mirrored) accent else Color.White,
                modifier = Modifier.size(37.dp).clip(CircleShape).clickable(onClick = onFlip).padding(9.dp))
            Icon(Icons.Rounded.RestartAlt, contentDescription = "重置参考线", tint = Color.White,
                modifier = Modifier.size(37.dp).clip(CircleShape).clickable { zoom = 0.77f; pan = Offset.Zero }.padding(9.dp))
            Icon(Icons.Rounded.Close, contentDescription = "移除姿势", tint = Color.White,
                modifier = Modifier.size(37.dp).clip(CircleShape).clickable(onClick = onExit).padding(9.dp))
        }
        Text(message, fontSize = 11.sp, color = Color.White,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
                .background(Color.Black.copy(alpha = 0.54f), CircleShape).padding(horizontal = 12.dp, vertical = 6.dp))
    }
}
