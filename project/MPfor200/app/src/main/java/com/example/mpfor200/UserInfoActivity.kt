package com.example.mpfor200

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.glass.LiquidButtonVariant
import com.example.mpfor200.ui.glass.LiquidGlassButton
import com.example.mpfor200.ui.glass.LiquidSlideConfirmDialog
import com.example.mpfor200.ui.haptics.AppHaptics
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class UserInfoActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NegativeSpaceTheme { UserInfoContent(onBack = { finish() }) }
        }
    }
}

@Composable
private fun UserInfoContent(onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val scope = rememberCoroutineScope()
    var loaded by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var editingField by remember { mutableStateOf("") }
    var editValue by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        delay(150)
        loaded = true
    }

    Box(
        modifier = Modifier.fillMaxSize()
    ) {
        DynamicAmbientBackground(
            style = AmbientStyle.Page,
            modifier = Modifier.fillMaxSize()
        )
        AnimatedVisibility(visible = loaded, enter = fadeIn(), exit = fadeOut()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .statusBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 40.dp)
            ) {
                // 顶部栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowBack,
                        contentDescription = "返回",
                        tint = AppColor.textPrimary,
                        modifier = Modifier
                            .size(24.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                AppHaptics.lightTap(view)
                                onBack()
                            }
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = "个人资料",
                        color = AppColor.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 2.sp
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // 头像 + 用户名
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(100.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    listOf(AppColor.accentSoft, AppColor.accent, AppColor.textPrimary)
                                )
                            )
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = UserManager.username.ifEmpty { "未登录" },
                        color = AppColor.textPrimary,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = UserManager.accountId.ifEmpty { "—" },
                        color = AppColor.textMuted,
                        fontSize = 13.sp,
                        letterSpacing = 1.sp
                    )
                }

                Spacer(modifier = Modifier.height(36.dp))

                // 信息字段
                InfoCard("用户名", UserManager.username) {
                    editingField = "username"; editValue = UserManager.username
                }
                InfoCard("简介", UserManager.bio.ifEmpty { "这个人很懒，什么都没写" }) {
                    editingField = "bio"; editValue = UserManager.bio
                }
                InfoCard("所在地", UserManager.location.ifEmpty { "未设置" }) {
                    editingField = "location"; editValue = UserManager.location
                }
                InfoCard("邮箱", UserManager.email.ifEmpty { "未设置" }) {
                    editingField = "email"; editValue = UserManager.email
                }
                InfoCard("手机号", UserManager.phone.ifEmpty { "未设置" }) {
                    editingField = "phone"; editValue = UserManager.phone
                }

                Spacer(modifier = Modifier.height(40.dp))

                // 退出登录按钮（液态玻璃危险按钮）
                LiquidGlassButton(
                    text = "退出登录",
                    variant = LiquidButtonVariant.Danger,
                    leadingIcon = Icons.AutoMirrored.Rounded.Logout,
                    onClick = { showLogoutDialog = true },
                    height = 50.dp,
                    fontSize = 15.5.sp,
                    cornerRadius = 18.dp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 编辑弹窗
        if (editingField.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { editingField = "" },
                containerColor = AppColor.backgroundElevated,
                title = {
                    Text(
                        text = "编辑${fieldLabel(editingField)}",
                        color = AppColor.textPrimary,
                        fontSize = 17.sp
                    )
                },
                text = {
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = AppColor.textPrimary,
                            unfocusedTextColor = AppColor.textPrimary,
                            focusedBorderColor = AppColor.accent,
                            unfocusedBorderColor = AppColor.strokeStrong,
                            cursorColor = AppColor.accent
                        ),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = editingField != "bio"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch {
                            when (editingField) {
                                "username" -> UserManager.saveProfile(ctx, editValue, UserManager.bio, UserManager.location, UserManager.email, UserManager.phone)
                                "bio" -> UserManager.saveProfile(ctx, UserManager.username, editValue, UserManager.location, UserManager.email, UserManager.phone)
                                "location" -> UserManager.saveProfile(ctx, UserManager.username, UserManager.bio, editValue, UserManager.email, UserManager.phone)
                                "email" -> UserManager.saveProfile(ctx, UserManager.username, UserManager.bio, UserManager.location, editValue, UserManager.phone)
                                "phone" -> UserManager.saveProfile(ctx, UserManager.username, UserManager.bio, UserManager.location, UserManager.email, editValue)
                            }
                            editingField = ""
                        }
                    }) { Text("保存", color = AppColor.accent) }
                },
                dismissButton = {
                    TextButton(onClick = { editingField = "" }) { Text("取消", color = AppColor.textSecondary) }
                }
            )
        }

        // 退出确认弹窗（液态玻璃滑动验证）
        if (showLogoutDialog) {
            LiquidSlideConfirmDialog(
                title = "退出登录",
                message = "确定要退出当前账号吗？退出后将清除本机登录态。",
                slideLabel = "滑动退出登录",
                icon = Icons.AutoMirrored.Rounded.Logout,
                onConfirm = {
                    UserManager.logout(ctx)
                    showLogoutDialog = false
                    onBack()
                },
                onDismiss = { showLogoutDialog = false }
            )
        }
    }
}

private fun fieldLabel(field: String): String = when (field) {
    "username" -> "用户名"
    "bio" -> "简介"
    "location" -> "所在地"
    "email" -> "邮箱"
    "phone" -> "手机号"
    else -> ""
}

@Composable
private fun InfoCard(label: String, value: String, onEdit: () -> Unit) {
    val view = androidx.compose.ui.platform.LocalView.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AppColor.surfaceRaised)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                AppHaptics.lightTap(view)
                onEdit()
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = label,
                    color = AppColor.textMuted,
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = value,
                    color = AppColor.textPrimary,
                    fontSize = 15.sp
                )
            }
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "编辑",
                tint = AppColor.textDisabled,
                modifier = Modifier
                    .size(18.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { onEdit() }
            )
        }
    }
}
