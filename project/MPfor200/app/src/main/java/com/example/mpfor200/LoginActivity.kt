package com.example.mpfor200

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.database.ContentObserver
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.mpfor200.screens.auth.LoginMode
import com.example.mpfor200.screens.auth.LoginStage
import com.example.mpfor200.screens.auth.LoginReferenceLayout
import com.example.mpfor200.screens.auth.LoginPastelBackdrop
import com.example.mpfor200.screens.auth.loginDragProgress
import com.example.mpfor200.screens.auth.loginGestureMetrics
import com.example.mpfor200.screens.auth.LoginDetentGate
import com.example.mpfor200.screens.auth.LoginPreviewTickGate
import com.example.mpfor200.screens.auth.committed
import com.example.mpfor200.screens.auth.next
import com.example.mpfor200.screens.auth.previous
import com.example.mpfor200.screens.auth.resolveLoginSwipe
import com.example.mpfor200.tools.FavoriteManager
import com.example.mpfor200.tools.FollowManager
import com.example.mpfor200.tools.UserManager
import com.example.mpfor200.ui.effects.ColdAuthCelebrations
import com.example.mpfor200.ui.effects.SuccessCelebrationFact
import com.example.mpfor200.ui.effects.SuccessCelebrationKind
import com.example.mpfor200.ui.haptics.AppHaptics
import com.example.mpfor200.ui.theme.AppColor
import com.example.mpfor200.ui.theme.NegativeSpaceTheme
import com.example.mpfor200.ui.theme.Radius
import com.example.mpfor200.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.math.abs

class LoginActivity : com.example.mpfor200.ui.transition.TransitionActivity() {
    private val coldAuthSourceOwner = Any()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity must not prompt for credentials if the session already succeeded.
        if (savedInstanceState != null && UserManager.isLoggedIn) {
            finish()
            return
        }
        // Only the exact existing cold-launch caller can supply a live challenge. Never restore it.
        val coldNonce = if (savedInstanceState == null) runCatching {
            intent?.getStringExtra(ColdAuthCelebrations.EXTRA_NONCE)
        }.getOrNull() else null
        setContent {
            NegativeSpaceTheme {
                LoginContent(coldNonce, coldAuthSourceOwner) { returnedNonce ->
                    if (returnedNonce != null && returnedNonce == coldNonce) {
                        runCatching {
                            setResult(RESULT_OK, Intent().putExtra(ColdAuthCelebrations.EXTRA_NONCE, returnedNonce))
                        }
                    }
                    finish()
                }
            }
        }
    }
}

@Composable
private fun LoginContent(
    coldNonce: String?,
    coldAuthSourceOwner: Any,
    onFinish: (String?) -> Unit
) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val density = LocalDensity.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var reduceMotion by remember { mutableStateOf(!ValueAnimator.areAnimatorsEnabled()) }
    var foregroundMotion by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner, ctx) {
        val lifecycleObserver = LifecycleEventObserver { _, _ ->
            foregroundMotion = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            reduceMotion = !ValueAnimator.areAnimatorsEnabled()
        }
        val animationObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                reduceMotion = !ValueAnimator.areAnimatorsEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        val registered = runCatching {
            ctx.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, animationObserver
            )
        }.isSuccess
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            if (registered) runCatching { ctx.contentResolver.unregisterContentObserver(animationObserver) }
        }
    }
    val detentGate = remember { LoginDetentGate() }
    val previewTickGate = remember { LoginPreviewTickGate() }

    // Only the non-sensitive step and form mode survive process recreation.
    var savedStage by rememberSaveable { mutableStateOf(LoginStage.Welcome) }
    val stage = savedStage.committed()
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
    var dragStartProgress by remember { mutableFloatStateOf(0f) }
    var previewArmed by remember { mutableStateOf(false) }
    var previewPulseTarget by remember { mutableFloatStateOf(1f) }
    var previewPulseJob by remember { mutableStateOf<Job?>(null) }

    fun stopPreviewPulse() {
        previewPulseJob?.cancel()
        previewPulseJob = null
        previewPulseTarget = 1f
    }
    fun cancelPreview() {
        stopPreviewPulse()
        previewTickGate.stop()
        previewArmed = false
        dragging = false
        gestureStage = null
        dragDelta = 0f
    }
    LaunchedEffect(stage, foregroundMotion, reduceMotion) {
        if (stage != LoginStage.Choice || !foregroundMotion || reduceMotion) cancelPreview()
    }

    fun hapticsEnabled(): Boolean = view.isHapticFeedbackEnabled && runCatching {
        Settings.System.getInt(ctx.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) != 0
    }.getOrDefault(false)

    fun navigate(target: LoginStage, formMode: LoginMode = LoginMode.Login, feedback: Boolean = true) {
        val committedTarget = target.committed()
        if (submitting || committedTarget == stage) return
        stopPreviewPulse()
        previewArmed = false
        if (committedTarget == LoginStage.Form) {
            if (stage != LoginStage.Choice) return
            formReturnStage = stage
            mode = formMode
            error = ""
        } else {
            focusManager.clearFocus()
            passwordVisible = false
        }
        savedStage = committedTarget
        if (feedback && detentGate.discreteDetent(hapticsEnabled(), SystemClock.elapsedRealtime()))
            AppHaptics.detent(view)
    }

    /** Accessible click on the existing handle: preview briefly, never commit a third page. */
    fun previewFromHandle() {
        if (stage != LoginStage.Choice || submitting || dragging || reduceMotion || !foregroundMotion) return
        stopPreviewPulse()
        previewArmed = true
        previewPulseTarget = 1.82f
        if (detentGate.discreteDetent(hapticsEnabled(), SystemClock.elapsedRealtime())) AppHaptics.detent(view)
        previewPulseJob = scope.launch {
            delay(320)
            previewPulseTarget = 1f
        }
    }

    fun exitAsGuest() {
        if (submitting) return
        focusManager.clearFocus()
        onFinish(null)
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
        val coldKind = if (isLogin) SuccessCelebrationKind.LOGIN else SuccessCelebrationKind.REGISTRATION
        val celebrationSource = coldNonce?.let { nonce ->
            runCatching {
                val notice = UserManager.consentAuthNoticeNow()
                if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                    !UserManager.isLoggedIn && !notice.available && !notice.terminal &&
                    UserManager.consentAuthNoticeNow() === notice) {
                    ColdAuthCelebrations.returns.attachSource(nonce, coldAuthSourceOwner, coldKind, notice)
                } else null
            }.getOrNull()
        }
        scope.launch {
            try {
                // Only the real challenged submission needs the optional verified notice.
                // Other callers keep precisely their old Result-returning auth path.
                val observed = if (celebrationSource == null) null else if (isLogin) {
                    UserManager.loginForUi(ctx, submittedEmail, submittedPassword)
                } else {
                    UserManager.registerForUi(ctx, submittedUsername, submittedEmail, submittedPassword, submittedPhone)
                }
                val result = if (observed != null) observed.result else if (isLogin) {
                    UserManager.login(ctx, submittedEmail, submittedPassword)
                } else {
                    UserManager.register(ctx, submittedUsername, submittedEmail, submittedPassword, submittedPhone)
                }
                // UserManager returns Result; a disposed screen must not show stale success UI.
                currentCoroutineContext().ensureActive()
                result.onSuccess { message ->
                    val returnedNonce = if (celebrationSource != null && coldNonce != null) runCatching {
                        val verified = observed?.verifiedNotice
                        val foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        if (verified != null && foreground && UserManager.isLoggedIn &&
                            verified.available && !verified.terminal &&
                            UserManager.consentAuthNoticeNow() === verified &&
                            UserManager.consentAuthSnapshot() != null &&
                            UserManager.consentAuthNoticeNow() === verified) {
                            val fact = if (isLogin) SuccessCelebrationFact.AUTH_LOGIN_VERIFIED
                                else SuccessCelebrationFact.AUTH_REGISTRATION_VERIFIED
                            coldNonce.takeIf { ColdAuthCelebrations.returns.publishVerified(
                                celebrationSource, coldAuthSourceOwner, fact, verified, foreground
                            ) }
                        } else null
                    }.getOrNull() else null
                    launch(Dispatchers.IO) {
                        FollowManager.load()
                        FavoriteManager.load()
                    }
                    if (hapticsEnabled()) AppHaptics.confirm(view)
                    Toast.makeText(ctx, message, Toast.LENGTH_SHORT).show()
                    onFinish(returnedNonce)
                }.onFailure {
                    if (celebrationSource != null) runCatching {
                        val notice = UserManager.consentAuthNoticeNow()
                        val foreground = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        if (foreground && !UserManager.isLoggedIn && !notice.available && !notice.terminal &&
                            UserManager.consentAuthNoticeNow() === notice) {
                            ColdAuthCelebrations.returns.releaseFailedAuthSource(
                                celebrationSource, coldAuthSourceOwner, notice, foreground, actualLoggedIn = false
                            )
                        }
                    }
                    error = if (isLogin) "登录失败，请检查邮箱、密码或网络后重试。"
                    else "注册失败，请检查填写信息或网络后重试。"
                    if (hapticsEnabled()) AppHaptics.error(view)
                }
            } finally {
                // No receipt on cancellation, superseded identity or unverifiable completion.
                // A real failed guest retry has already released its old exact source handle.
                if (celebrationSource != null) runCatching {
                    ColdAuthCelebrations.returns.releaseFailedSource(celebrationSource, coldAuthSourceOwner)
                }
                submitting = false
            }
        }
    }

    // Android consumes Back for IME first. Then return through the same stages as touch.
    BackHandler(enabled = stage != LoginStage.Welcome || submitting) {
        if (!submitting) {
            if (stage == LoginStage.Choice && previewArmed) cancelPreview()
            else navigate(if (stage == LoginStage.Form) formReturnStage.committed() else stage.previous())
        }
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
            val gestureMetrics = loginGestureMetrics(stage, dragDelta, availableHeight.value, compact)
            val travel = gestureMetrics.travelDp * density.density
            val flingVelocity = 650f * density.density
            fun destination(origin: LoginStage, delta: Float, velocity: Float): LoginStage {
                val metrics = loginGestureMetrics(origin, delta, availableHeight.value, compact)
                return resolveLoginSwipe(origin, delta, velocity, metrics.thresholdDp * density.density,
                    metrics.flingDistanceDp * density.density, flingVelocity)
            }
            fun gestureDetent(origin: LoginStage, target: LoginStage) {
                if (target != origin && !detentGate.attemptedGestureDetent &&
                    detentGate.gestureDetent(true, hapticsEnabled(), SystemClock.elapsedRealtime())
                ) AppHaptics.detent(view)
            }

            val targetProgress = when {
                dragging && !reduceMotion && foregroundMotion ->
                    loginDragProgress(stage, dragDelta, travel, dragStartProgress)
                stage == LoginStage.Choice && !reduceMotion && foregroundMotion -> previewPulseTarget
                else -> stage.ordinal.toFloat()
            }
            val stageProgress by animateFloatAsState(
                targetValue = targetProgress,
                animationSpec = if (dragging || reduceMotion || !foregroundMotion) snap()
                else spring(dampingRatio = 0.90f, stiffness = 400f),
                label = "welcome sheet"
            )
            val sheetMoving = dragging || (!reduceMotion && abs(stageProgress - stage.ordinal) > 0.025f)
            val previewSettled = stageProgress <= 1.005f
            LaunchedEffect(stage, previewSettled, dragging, previewPulseTarget) {
                if (stage != LoginStage.Choice || (previewSettled && !dragging && previewPulseTarget <= 1f))
                    previewArmed = false
            }

            if (stage != LoginStage.Form) {
                val heroGesture = Modifier.pointerInput(stage, submitting, availableHeight, compact, density.density, foregroundMotion, reduceMotion) {
                    if (submitting || !foregroundMotion) return@pointerInput
                    val tracker = VelocityTracker()
                    var firstSample = true
                    var ownsGesture = false
                    fun clearDrag() {
                        if (!ownsGesture) return
                        ownsGesture = false
                        previewTickGate.stop()
                        dragging = false
                        gestureStage = null
                        dragDelta = 0f
                    }
                    try {
                        detectVerticalDragGestures(
                            onDragStart = {
                                if (!dragging) {
                                    ownsGesture = true
                                    dragging = true
                                    gestureStage = stage
                                    dragStartProgress = stageProgress
                                    stopPreviewPulse()
                                    dragDelta = 0f
                                    previewTickGate.begin()
                                    firstSample = true
                                    tracker.resetTracking()
                                    detentGate.beginGesture()
                                }
                            },
                            onVerticalDrag = { change, amount ->
                                if (ownsGesture && dragging && gestureStage == stage) {
                                    if (firstSample) {
                                        tracker.addPosition(change.previousUptimeMillis, Offset.Zero)
                                        firstSample = false
                                    }
                                    change.consume()
                                    dragDelta += amount
                                    // Accumulated signed movement stays stable even when the sheet/handle moves.
                                    tracker.addPosition(change.uptimeMillis, Offset(0f, dragDelta))
                                    gestureStage?.let { origin ->
                                        if (origin == LoginStage.Choice && dragDelta < 0f) {
                                            if (!reduceMotion) previewArmed = true
                                            val actualPreviewTravel = loginGestureMetrics(origin, dragDelta,
                                                availableHeight.value, compact).travelDp
                                            val visibleTravel = (-dragDelta / density.density).coerceIn(0f, actualPreviewTravel)
                                            if (amount < 0f && !reduceMotion && foregroundMotion &&
                                                previewTickGate.move(visibleTravel, SystemClock.elapsedRealtime(), ::hapticsEnabled)
                                            ) AppHaptics.microTick(view, intensity = 0.25f, minIntervalMs = 55)
                                        } else gestureDetent(origin, destination(origin, dragDelta, 0f))
                                    }
                                }
                            },
                            onDragCancel = { clearDrag() },
                            onDragEnd = {
                                val origin = gestureStage
                                val delta = dragDelta
                                val velocity = runCatching { tracker.calculateVelocity().y }.getOrDefault(0f)
                                if (ownsGesture && origin != null && origin == stage && !submitting) {
                                    val target = destination(origin, delta, velocity)
                                    gestureDetent(origin, target)
                                    // Commit the target before ending drag, avoiding an intermediate old-anchor frame.
                                    navigate(target, feedback = false)
                                }
                                clearDrag()
                            }
                        )
                    } finally {
                        clearDrag()
                    }
                }
                LoginReferenceLayout(
                    stage = stage,
                    progress = stageProgress,
                    dragging = sheetMoving,
                    temporaryPreview = previewArmed,
                    reducedMotion = reduceMotion,
                    foregroundMotion = foregroundMotion,
                    compact = compact,
                    heroGesture = heroGesture,
                    onNext = { if (stage == LoginStage.Choice) previewFromHandle() else navigate(stage.next()) },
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
