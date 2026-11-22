package com.example.mpfor200.screens.postdetail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mpfor200.ui.glass.GlassButton
import com.example.mpfor200.ui.glass.GlassTextField
import com.example.mpfor200.ui.theme.Space

/**
 * 编辑作品：M3 modal bottom sheet + 玻璃输入框。
 *
 * 旧实现是 AlertDialog 里塞三个 OutlinedTextField，键盘一弹就把按钮顶出屏幕；
 * 换成 bottom sheet 后：内容随键盘上移（imePadding），标题/操作按钮始终可见，
 * 拖拽手柄也符合 M3 的预期手感。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostEditSheet(
    initialDescription: String,
    initialLocation: String,
    initialStyle: String,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: (description: String, location: String, style: String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var description by remember { mutableStateOf(initialDescription) }
    var location by remember { mutableStateOf(initialLocation) }
    var style by remember { mutableStateOf(initialStyle) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = Space.xl)
                .padding(bottom = Space.xxl)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Text(
                text = "编辑作品",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                text = "改动会直接同步到线上这一篇，原图与拍摄参数保持不变。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(Space.xl))

            FieldLabel("文案 / 描述")
            GlassTextField(
                value = description,
                onValueChange = { description = it },
                backdrop = null,
                placeholder = "给这张照片写一句话",
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(Space.l))

            FieldLabel("拍摄地点")
            GlassTextField(
                value = location,
                onValueChange = { location = it },
                backdrop = null,
                placeholder = "例如：青海湖",
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(Space.l))

            FieldLabel("风格")
            GlassTextField(
                value = style,
                onValueChange = { style = it },
                backdrop = null,
                placeholder = "例如：胶片 / 冷调",
                maxLines = 2,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(Space.xxl))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.m)
            ) {
                GlassButton(
                    backdrop = null,
                    text = "取消",
                    onClick = onDismiss,
                    enabled = !saving,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    backdrop = null,
                    text = if (saving) "保存中…" else "保存",
                    onClick = { onSave(description, location, style) },
                    enabled = !saving,
                    accent = true,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = Space.s)
    )
}