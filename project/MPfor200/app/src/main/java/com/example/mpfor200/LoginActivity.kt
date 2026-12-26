package com.example.mpfor200

import android.animation.ValueAnimator
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mpfor200.screens.auth.LoginMode
import com.example.mpfor200.screens.auth.LoginStage
import com.example.mpfor200.screens.auth.LoginReferenceLayout
import com.example.mpfor200.screens.auth.LoginPastelBackdrop
import com.example.mpfor200.screens.auth.loginDragProgress
import com.example.mpfor200.screens.auth.next
import com.example.mpfor200.screens.auth.previous
import com.example.mpfor200.screens.auth.resolveLoginSwipe
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

class LoginActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity must not prompt for credentials if the session already succeeded.
        if (savedInstanceState != null && UserManager.isLoggedIn) {
            finish()
            return
        }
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
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val reduceMotion = !ValueAnimator.areAnimatorsEnabled()

    // Only the non-sensitive step and form mode survive process recreation.
    var stage by rememberSaveable { mutableStateOf(LoginStage.Welcome) }
    var mode by rememberSaveable { mutableStateOf(LoginMode.Login) }
    var formReturnStage by rememberSaveable { mutableStateOf(LoginStage.Choice) }
    var username by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }

    var dragging by remember { mutableStateOf(false) }
    var gestureStage by remember { mutableStateOf<LoginStage?>(null) }
    var dragDelta by remember { mutableFloatStateOf(0f) }

    fun hapticsEnabled(): Boolean = view.isHapticFeedbackEnabled && runCatching {
        Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    }.getOrDefault(false)

    fun navigate(target: LoginStage, formMode: LoginMode = LoginMode.Login) {
        if (submitting || target == stage) return
        if (target == LoginStage.Form) {
            if (stage != LoginStage.Choice && stage != LoginStage.Expanded) return
            formReturnStage = stage
            mode = formMode
            error = ""
        } else {
            focusManager.clearFocus()
            passwordVisible = false
        }
        stage = target
        if (hapticsEnabled()) AppHaptics.detent(view)
    }

    fun exitAsGuest() {
        if (submitting) return
        focusManager.clearFocus()
        onFinish()
    }

    fun switchMode(next: LoginMode) {
        if (submitting || mode == next) return
        mode = next
        error = ""
        passwordVisible = false
        focusManager.clearFocus()
        if (hapticsEnabled()) AppHaptics.detent(view)
    }

    fun submit() {
        if (submitting || stage != LoginStage.Form) return
        val isLogin = mode == LoginMode.Login
        // Keep the existing backend request and required fields; no SMS/OAuth provider is invented.
        if (email.isEmpty() || password.isEmpty() ||
            (!isLogin && (username.isEmpty() || phone.isEmpty()))
        ) {
            error = "请填写全部必填信息。"
            if (hapticsEnabled()) AppHaptics.error(view)
            return
        }

        error = ""
        submitting = true
        passwordVisible = false
        focusManager.clearFocus()
        if (hapticsEnabled()) AppHaptics.tap(view)
        val submittedEmail = email
        val submittedPassword = password
        val submittedUsername = username
        val submittedPhone = phone
        scope.launch {
            try {
                val result = if (isLogin) {
                    UserManager.login(ctx, submittedEmail, submittedPassword)
                } else {
                    UserManager.register(ctx, submittedUsername, submittedEmail, submittedPassword, submittedPhone)
                }
                // UserManager returns Result; a disposed screen must not show stale success UI.
                currentCoroutineContext().ensureActive()
                result.onSuccess { message ->
                    launch(Dispatchers.IO) {
                        FollowManager.load()
                        FavoriteManager.load()
                    }
                    if (hapticsEnabled()) AppHaptics.confirm(view)
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                    onFinish()
                }.onFailure {
                    error = if (isLogin) "登录失败，请检查邮箱、密码或网络后重试。"
                    else "注册失败，请检查填写信息或网络后重试。"
                    if (hapticsEnabled()) AppHaptics.error(view)
                }
            } finally {
                submitting = false
            }
        }
    }

    // Android consumes Back for IME first. Then return through the same stages as touch.
    BackHandler(enabled = stage != LoginStage.Welcome || submitting) {
        if (!submitting) navigate(if (stage == LoginStage.Form) formReturnStage else stage.previous())
    }

    Box(Modifier.fillMaxSize().background(AppColor.background)) {
        LoginPastelBackdrop(Modifier.fillMaxSize())
        BoxWithConstraints(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding()
        ) {
            val availableHeight = maxHeight
            val compact = availableHeight < 520.dp || density.fontScale > 1.25f
            val threshold = with(density) { (availableHeight * 0.10f).coerceIn(64.dp, 96.dp).toPx() }
            val travelFraction = when (stage) {
                LoginStage.Welcome -> 0.35f
                LoginStage.Choice -> if (dragDelta < 0f) 0.20f else 0.35f
                LoginStage.Expanded -> 0.20f
                LoginStage.Form -> 0.20f
            }
            val travel = with(density) { (availableHeight * travelFraction).coerceAtLeast(80.dp).toPx() }
            val flingDistance = with(density) { 24.dp.toPx() }
            val flingVelocity = with(density) { 650.dp.toPx() }
            val targetProgress = if (dragging && !reduceMotion) loginDragProgress(stage, dragDelta, travel)
                else stage.ordinal.toFloat()
            val stageProgress by animateFloatAsState(
                targetValue = targetProgress,
                animationSpec = if (dragging || reduceMotion) snap()
                else spring(dampingRatio = 0.81f, stiffness = Spring.StiffnessMediumLow),
                label = "welcome sheet"
            )

            if (stage != LoginStage.Form) {
                val heroGesture = Modifier.pointerInput(stage, submitting, threshold, flingDistance, flingVelocity) {
                    if (submitting) return@pointerInput
                    val tracker = VelocityTracker()
                    fun clearDrag() {
                        dragging = false
                        gestureStage = null
                        dragDelta = 0f
                    }
                    try {
                        detectVerticalDragGestures(
                            onDragStart = {
                                dragging = true
                                gestureStage = stage
                                dragDelta = 0f
                                tracker.resetTracking()
                            },
                            onVerticalDrag = { change, amount ->
                                tracker.addPosition(change.uptimeMillis, change.position)
                                change.consume()
                                dragDelta += amount
                            },
                            onDragCancel = { clearDrag() },
                            onDragEnd = {
                                val origin = gestureStage
                                val delta = dragDelta
                                val velocity = tracker.calculateVelocity().y
                                clearDrag()
                                if (origin != null && origin == stage && !submitting) {
                                    navigate(resolveLoginSwipe(origin, delta, velocity, threshold, flingDistance, flingVelocity))
                                }
                            }
                        )
                    } finally {
                        clearDrag()
                    }
                }
                LoginReferenceLayout(
                    stage = stage,
                    progress = stageProgress,
                    dragging = dragging,
                    reducedMotion = reduceMotion,
                    compact = compact,
                    heroGesture = heroGesture,
                    onNext = { navigate(stage.next()) },
                    onPrevious = { navigate(stage.previous()) },
                    onEmail = { navigate(LoginStage.Form, LoginMode.Login) },
                    onRegister = { navigate(LoginStage.Form, LoginMode.Register) },
                    onGuest = ::exitAsGuest
                )
            } else {
                // A form is entered only by a clear login/register choice. No reveal gesture submits.
                Column(
                    Modifier.fillMaxSize().background(AppColor.backgroundElevated)
                        .verticalScroll(rememberScrollState()).padding(horizontal = Space.xxl),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = !submitting, onClick = { navigate(formReturnStage) }) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回登录选项", tint = AppColor.textPrimary)
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(if (compact) Space.m else Space.xxl))
                    Text("留白", color = AppColor.textPrimary, fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp)
                    Text("NEGATIVE SPACE", color = AppColor.textSecondary, fontSize = 11.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(Space.xxl))
                    AuthForm(
                        mode = mode,
                        username = username,
                        onUsername = { username = it },
                        email = email,
                        onEmail = { email = it },
                        password = password,
                        onPassword = { password = it },
                        phone = phone,
                        onPhone = { phone = it },
                        passwordVisible = passwordVisible,
                        onTogglePassword = { passwordVisible = !passwordVisible },
                        error = error,
                        submitting = submitting,
                        onSubmit = ::submit,
                        onModeChange = ::switchMode
                    )
                    TextButton(
                        enabled = !submitting, onClick = ::exitAsGuest,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("继续游客体验", color = if (submitting) AppColor.textDisabled else AppColor.textSecondary)
                    }
                    Spacer(Modifier.height(Space.xxl))
                }
            }
        }
    }
}

@Composable
private fun PrimaryAuthButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
        shape = RoundedCornerShape(Radius.pill),
        colors = ButtonDefaults.buttonColors(containerColor = AppColor.accent, contentColor = AppColor.accentOn)
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AuthForm(
    mode: LoginMode,
    username: String,
    onUsername: (String) -> Unit,
    email: String,
    onEmail: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    phone: String,
    onPhone: (String) -> Unit,
    passwordVisible: Boolean,
    onTogglePassword: () -> Unit,
    error: String,
    submitting: Boolean,
    onSubmit: () -> Unit,
    onModeChange: (LoginMode) -> Unit
) {
    val isLogin = mode == LoginMode.Login
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Text(
            if (isLogin) "欢迎回来" else "创建留白账户",
            color = AppColor.textPrimary,
            fontSize = 25.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
        Text(
            if (isLogin) "使用既有邮箱和密码登录。" else "填写账户信息，开启你的摄影旅程。",
            color = AppColor.textSecondary,
            fontSize = 14.sp
        )
        if (!isLogin) {
            AuthField("用户名（必填）", username, onUsername, enabled = !submitting, imeAction = ImeAction.Next)
        }
        AuthField("邮箱（必填）", email, onEmail, enabled = !submitting, keyboardType = KeyboardType.Email, imeAction = ImeAction.Next)
        OutlinedTextField(
            value = password,
            onValueChange = onPassword,
            modifier = Modifier.fillMaxWidth(),
            enabled = !submitting,
            label = { Text("密码（必填）") },
            singleLine = true,
            shape = RoundedCornerShape(Radius.l),
            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = onTogglePassword, enabled = !submitting) {
                    Icon(
                        if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (passwordVisible) "隐藏密码" else "显示密码"
                    )
                }
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password,
                imeAction = if (isLogin) ImeAction.Done else ImeAction.Next
            ),
            keyboardActions = KeyboardActions(onDone = { if (isLogin) onSubmit() })
        )
        if (!isLogin) {
            AuthField(
                "手机号（必填）", phone, onPhone, enabled = !submitting,
                keyboardType = KeyboardType.Phone, imeAction = ImeAction.Done, onDone = onSubmit
            )
        }
        if (error.isNotBlank()) {
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                fontSize = 14.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
        }
        if (submitting) {
            Row(
                Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = AppColor.accent)
                Text("正在连接，请稍候…", fontSize = 13.sp, color = AppColor.textSecondary)
            }
        }
        PrimaryAuthButton(
            if (isLogin) "登录" else "注册",
            enabled = !submitting,
            onClick = onSubmit
        )
        TextButton(
            modifier = Modifier.align(Alignment.CenterHorizontally).heightIn(min = 48.dp),
            enabled = !submitting,
            onClick = { onModeChange(if (isLogin) LoginMode.Register else LoginMode.Login) }
        ) {
            Text(if (isLogin) "还没有账户？创建账户" else "已有账户？登录", color = AppColor.textPrimary, fontSize = 14.sp)
        }
    }
}

@Composable
private fun AuthField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction,
    onDone: () -> Unit = {}
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        shape = RoundedCornerShape(Radius.l),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { onDone() })
    )
}
