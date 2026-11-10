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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.tools.UserManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class UserInfoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { UserInfoContent(onBack = { finish() }) }
    }
}

@Composable
private fun UserInfoContent(onBack: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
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
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
    ) {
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
                        tint = Color.White,
                        modifier = Modifier
                            .size(24.dp)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onBack() }
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = "个人资料",
                        color = Color.White,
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
                                    listOf(Color(0xFFB9D3E5), Color(0xFF40556E), Color(0xFF1A2838))
                                )
                            )
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = UserManager.username.ifEmpty { "未登录" },
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = UserManager.accountId.ifEmpty { "—" },
                        color = Color.White.copy(alpha = 0.5f),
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

                // 退出登录按钮
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0xFF2A1515))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { showLogoutDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Logout,
                            contentDescription = null,
                            tint = Color(0xFFFF6B6B),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "退出登录",
                            color = Color(0xFFFF6B6B),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        // 编辑弹窗
        if (editingField.isNotEmpty()) {
            AlertDialog(
                onDismissRequest = { editingField = "" },
                containerColor = Color(0xFF1A1A1A),
                title = {
                    Text(
                        text = "编辑${fieldLabel(editingField)}",
                        color = Color.White,
                        fontSize = 17.sp
                    )
                },
                text = {
                    OutlinedTextField(
                        value = editValue,
                        onValueChange = { editValue = it },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF00D2FC),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                            cursorColor = Color(0xFF00D2FC)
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
                    }) { Text("保存", color = Color(0xFF00D2FC)) }
                },
                dismissButton = {
                    TextButton(onClick = { editingField = "" }) { Text("取消", color = Color.White.copy(alpha = 0.6f)) }
                }
            )
        }

        // 退出确认弹窗
        if (showLogoutDialog) {
            AlertDialog(
                onDismissRequest = { showLogoutDialog = false },
                containerColor = Color(0xFF1A1A1A),
                title = { Text("退出登录", color = Color.White, fontSize = 17.sp) },
                text = { Text("确定要退出当前账号吗？", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp) },
                confirmButton = {
                    TextButton(onClick = {
                        UserManager.logout(ctx)
                        showLogoutDialog = false
                        onBack()
                    }) { Text("退出", color = Color(0xFFFF6B6B)) }
                },
                dismissButton = {
                    TextButton(onClick = { showLogoutDialog = false }) { Text("取消", color = Color.White.copy(alpha = 0.6f)) }
                }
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
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.07f))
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
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 11.sp,
                    letterSpacing = 1.sp
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = value,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 15.sp
                )
            }
            Icon(
                imageVector = Icons.Default.Edit,
                contentDescription = "编辑",
                tint = Color.White.copy(alpha = 0.35f),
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
