package com.example.mpfor200

import com.example.mpfor200.ui.theme.AppColor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.glass.AmbientStyle
import com.example.mpfor200.ui.glass.DynamicAmbientBackground
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

private val LBg: Color @Composable get() = AppColor.background
private val LSurface: Color @Composable get() = AppColor.backgroundElevated
private val LBorder: Color @Composable get() = AppColor.stroke
private val LMuted: Color @Composable get() = AppColor.textMuted
private val LLight: Color @Composable get() = AppColor.textSecondary
private val LWhite: Color @Composable get() = AppColor.textPrimary
class LoginActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NegativeSpaceTheme {
                LoginContent { finish() }
            }
        }
    }
}

@Composable
private fun LoginContent(onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var isLogin by remember { mutableStateOf(true) }
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(50); loaded = true }

    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }

    val alpha by animateFloatAsState(if (loaded) 1f else 0f, tween(600, easing = EaseOutCubic))
    val y by animateFloatAsState(if (loaded) 0f else 30f, tween(600, easing = EaseOutCubic))

    Box(Modifier.fillMaxSize()) {
        DynamicAmbientBackground(
            style = AmbientStyle.AiHero,
            modifier = Modifier.fillMaxSize()
        )
        Column(
            Modifier.fillMaxSize().alpha(alpha).offset(y = y.dp).padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(120.dp))

            Box(Modifier.width(32.dp).height(1.dp).background(LWhite))
            Spacer(Modifier.height(16.dp))
            Text("N E G A T I V E   S P A C E", fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Light, fontSize = 22.sp, color = LWhite, letterSpacing = 4.sp)
            Spacer(Modifier.height(4.dp))
            Text("留 白", fontFamily = FontFamily.SansSerif,
                fontSize = 10.sp, color = LMuted, letterSpacing = 8.sp)
            Spacer(Modifier.height(50.dp))

            // Tab
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Text("登录", fontFamily = FontFamily.Serif, fontSize = 15.sp,
                    color = if (isLogin) AppColor.accent else LMuted, letterSpacing = 3.sp,
                    modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) {
                        AppHaptics.lightTap(view)
                        isLogin = true; err = ""
                    }.padding(horizontal = 20.dp, vertical = 8.dp))
                Text("注册", fontFamily = FontFamily.Serif, fontSize = 15.sp,
                    color = if (!isLogin) AppColor.accent else LMuted, letterSpacing = 3.sp,
                    modifier = Modifier.clickable(remember { MutableInteractionSource() }, null) {
                        AppHaptics.lightTap(view)
                        isLogin = false; err = ""
                    }.padding(horizontal = 20.dp, vertical = 8.dp))
            }

            Spacer(Modifier.height(30.dp))

            // 注册表单
            if (!isLogin) {
                LoginField("用户名", username, { username = it })
                Spacer(Modifier.height(16.dp))
            }

            LoginField("邮箱", email, { email = it })
            Spacer(Modifier.height(16.dp))
            LoginField("密码", password, { password = it }, isPassword = true)

            if (!isLogin) {
                Spacer(Modifier.height(16.dp))
                LoginField("手机号", phone, { phone = it })
            }

            // 错误信息
            if (err.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(err, fontFamily = FontFamily.SansSerif, fontSize = 11.sp, color = AppColor.danger)
            }

            Spacer(Modifier.height(36.dp))

            // 登录/注册按钮
            Box(
                Modifier.fillMaxWidth()
                    .background(AppColor.accent, RoundedCornerShape(4.dp))
                    .clickable(remember { MutableInteractionSource() }, null) {
                        if (isLogin) {
                            if (email.isEmpty() || password.isEmpty()) {
                                AppHaptics.error(view)
                                Toast.makeText(ctx, "请填写完整", Toast.LENGTH_SHORT).show()
                                return@clickable
                            }
                            AppHaptics.tap(view)
                            scope.launch {
                                val result = UserManager.login(ctx, email, password)
                                withContext(Dispatchers.Main) {
                                    result.onSuccess {
                                        // 登录成功后加载服务端数据
                                        launch(Dispatchers.IO) {
                                            FollowManager.load()
                                            FavoriteManager.load()
                                        }
                                        Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
                                        onFinish()
                                    }.onFailure {
                                        err = "邮箱或密码错误"
                                    }
                                }
                            }
                        } else {
                            if (username.isEmpty() || email.isEmpty() || password.isEmpty() || phone.isEmpty()) {
                                Toast.makeText(ctx, "请填写完整", Toast.LENGTH_SHORT).show()
                                return@clickable
                            }
                            scope.launch {
                                val result = UserManager.register(ctx, username, email, password, phone)
                                withContext(Dispatchers.Main) {
                                    result.onSuccess {
                                        launch(Dispatchers.IO) {
                                            FollowManager.load()
                                            FavoriteManager.load()
                                        }
                                        Toast.makeText(ctx, it, Toast.LENGTH_SHORT).show()
                                        onFinish()
                                    }.onFailure {
                                        err = "注册失败: ${it.message}"
                                    }
                                }
                            }
                        }
                    }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (isLogin) "登 录" else "注 册",
                    fontFamily = FontFamily.Serif, fontSize = 14.sp,
                    color = AppColor.accentOn, fontWeight = FontWeight.Medium, letterSpacing = 4.sp)
            }

            Spacer(Modifier.height(24.dp))
            Text("留白 · 记录每一束光", fontFamily = FontFamily.Serif,
                fontSize = 10.sp, color = LMuted.copy(0.5f), letterSpacing = 2.sp)
        }
        LoginGrain()
    }
}

@Composable
private fun LoginField(
    hint: String,
    value: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(hint, fontFamily = FontFamily.SansSerif, fontSize = 13.sp, color = LMuted) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = LSurface,
            unfocusedContainerColor = LSurface,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            cursorColor = AppColor.accent,
            focusedTextColor = LWhite,
            unfocusedTextColor = LLight
        ),
        textStyle = androidx.compose.ui.text.TextStyle(
            fontFamily = FontFamily.SansSerif, fontSize = 14.sp
        )
    )
}

@Composable
private fun LoginGrain() {
    val d = remember { List(400) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat() * 1.2f + 0.3f) } }
    Canvas(Modifier.fillMaxSize()) {
        d.forEach { (x, y, r) -> drawCircle(Color.White.copy(0.012f), r, Offset(x * size.width, y * size.height)) }
    }
}