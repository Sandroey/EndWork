package com.example.mpfor200.tools

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.mpfor200.agent.consent.ConsentAuthEpochPublisher
import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.agent.consent.ConsentAuthInvalidationLease
import com.example.mpfor200.agent.consent.ConsentAuthSnapshot
import com.example.mpfor200.agent.consent.ConsentAuthTransitionKind
import com.example.mpfor200.agent.consent.ConsentLegacyIdentity
import com.example.mpfor200.agent.session.ProcessRestoreOnce
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.LoginRequest
import com.example.mpfor200.server.PasswordRequest
import com.example.mpfor200.server.RegisterRequest
import com.example.mpfor200.server.UserData
import kotlinx.coroutines.flow.StateFlow

/** Business result unchanged; only the optional, redacted current UI notice can escape.
 * This object is never a credential, a login capability or a persisted receipt. */
internal class AuthUiResult(val result: Result<String>,val verifiedNotice: ConsentAuthUiNotice?) {
    override fun toString() = "AuthUiResult(redacted)"
}

/** Pure optional witness for the actual already-completed login/register transition.
 * A successful legacy Result is not enough. A false publication never reads authority;
 * even the same owner/token through a different epoch or a replaced notice must fail. */
internal fun verifiedAuthUiNotice(
    published: Boolean,
    expectedEpoch: Long,
    expectedOwner: Long,
    currentSnapshot: () -> ConsentAuthSnapshot?,
    currentNotice: () -> ConsentAuthUiNotice
): ConsentAuthUiNotice? {
    if (!published || expectedEpoch <= 0L || expectedOwner <= 0L) return null
    return try {
        val notice = currentNotice()
        if (!notice.available || notice.terminal) return null
        val snapshot = currentSnapshot() ?: return null
        if (snapshot.authEpoch != expectedEpoch || snapshot.ownerId != expectedOwner ||
            currentNotice() !== notice || currentSnapshot() !== snapshot || currentNotice() !== notice) null
        else notice
    } catch (_: Exception) { null }
      catch (_: OutOfMemoryError) { null }
}

object UserManager {

    private const val PREF = "bw_user"

    init {
        // 把 token 交给网络层的拦截器：之后所有请求都会自动带 Authorization，
        // 不会再出现"某个接口漏传 token，导致 liked / followed 永远 false"。
        ApiClient.tokenProvider = { token }
    }

    var isLoggedIn by mutableStateOf(false)
        private set
    var username by mutableStateOf("")
    var bio by mutableStateOf("")
    var email by mutableStateOf("")
    var phone by mutableStateOf("")
    var location by mutableStateOf("")
    var accountId by mutableStateOf("")
    var avatarUrl by mutableStateOf("")
    var token by mutableStateOf("")
    var userId by mutableStateOf(0L)

    // Authority for the consent-only route, not for ordinary login/API behavior.
    // Keep every actual identity assignment below inside the short observation boundary.
    private val consentAuth = ConsentAuthEpochPublisher()
    private val processRestore = ProcessRestoreOnce()

    private fun actualConsentIdentity() = ConsentLegacyIdentity(userId, token, isLoggedIn)

    internal fun consentAuthSnapshot(): ConsentAuthSnapshot? =
        consentAuth.current(::actualConsentIdentity)

    internal fun consentAuthInvalidationLease(expected: ConsentAuthSnapshot): ConsentAuthInvalidationLease? =
        consentAuth.bindInvalidation(expected, ::actualConsentIdentity)

    /** UI invalidation only: no auth credentials and no legacy tuple reads. */
    internal val consentAuthNotices: StateFlow<ConsentAuthUiNotice>
        get() = consentAuth.notices

    internal fun consentAuthNoticeNow(): ConsentAuthUiNotice = consentAuth.noticeNow()

    fun init(ctx: Context) {
        // Activity navigation is not a new identity transition. Restore preferences only
        // once per process, or retain an already verified real in-process identity.
        // True auth/login/logout/profile transitions continue through the existing publisher.
        processRestore.restoreIfNeeded(
            hasVerifiedIdentity = { consentAuthNoticeNow().available && consentAuthSnapshot() != null }
        ) { restoreFromPreferences(ctx) }
    }

    private fun restoreFromPreferences(ctx: Context) {
        val transition = consentAuth.begin(ConsentAuthTransitionKind.INIT, ::actualConsentIdentity)
        try {
            val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val restoredToken = p.getString("token", "") ?: ""
            consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) { token = restoredToken }
            if (token.isNotEmpty()) {
                consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) { isLoggedIn = true }
                username = p.getString("username", "") ?: ""
                bio = p.getString("bio", "") ?: ""
                email = p.getString("email", "") ?: ""
                phone = p.getString("phone", "") ?: ""
                location = p.getString("location", "") ?: ""
                accountId = p.getString("account_id", "") ?: ""
                avatarUrl = p.getString("avatar_url", "") ?: ""
                val restoredOwner = p.getLong("user_id", 0)
                val receipt = consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) {
                    userId = restoredOwner
                }
                // Extra consistency read only for the sidecar. Never treat prefs alone
                // as server proof, nor change the ordinary restore on failure.
                val consistent = runCatching {
                    val stored = p.all
                    stored["token"] == restoredToken && stored["user_id"] == restoredOwner &&
                        stored["logged_in"] == true
                }.getOrDefault(false)
                consentAuth.finishInit(transition,receipt,
                    ConsentLegacyIdentity(restoredOwner,restoredToken,true),consistent,::actualConsentIdentity)
            } else {
                consentAuth.abandon(transition)
            }
        } catch (failure: Throwable) {
            consentAuth.abandon(transition)
            throw failure
        }
    }

    private fun saveLocal(ctx: Context) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("logged_in", true)
            .putString("token", token)
            .putString("username", username)
            .putString("bio", bio)
            .putString("email", email)
            .putString("phone", phone)
            .putString("location", location)
            .putString("account_id", accountId)
            .putString("avatar_url", avatarUrl)
            .putLong("user_id", userId)
            .apply()
    }

    suspend fun fetchProfile() {
        if (token.isEmpty()) return
        try {
            val requestToken = token
            val restoreAnchor = consentAuth.captureRestoreProfile(requestToken, ::actualConsentIdentity)
            val user = ApiClient.api.getProfile("Bearer $requestToken")
            username = user.username
            bio = user.bio
            email = user.email
            phone = user.phone
            location = user.location
            accountId = user.account_id
            avatarUrl = user.avatar_url
            consentAuth.observeLegacyMutation(null, ::actualConsentIdentity) { userId = user.id }
            consentAuth.finishRestoreProfile(restoreAnchor,requestToken,user.id,::actualConsentIdentity)
        } catch (_: Exception) {}
    }

    suspend fun login(ctx: Context, e: String, pw: String): Result<String> =
        loginInternal(ctx,e,pw,observeUi = false).result

    internal suspend fun loginForUi(ctx: Context,e: String,pw: String): AuthUiResult =
        loginInternal(ctx,e,pw,observeUi = true)

    private suspend fun loginInternal(ctx: Context,e: String,pw: String,observeUi: Boolean): AuthUiResult {
        val transition = consentAuth.begin(ConsentAuthTransitionKind.LOGIN, ::actualConsentIdentity)
        return try {
            val res = ApiClient.api.login(LoginRequest(e, pw))
            consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) {
                token = res.token
                userId = res.user.id
            }
            username = res.user.username
            bio = res.user.bio
            email = res.user.email
            phone = res.user.phone
            location = res.user.location
            accountId = res.user.account_id
            avatarUrl = res.user.avatar_url
            val receipt = consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) {
                isLoggedIn = true
            }
            saveLocal(ctx)
            val published = consentAuth.finishServer(transition,receipt,
                ConsentLegacyIdentity(res.user.id,res.token,true),::actualConsentIdentity)
            // An optional display witness never changes the existing business result.
            val notice = if (observeUi) verifiedAuthUiNotice(published,transition.epoch,res.user.id,
                ::consentAuthSnapshot,::consentAuthNoticeNow) else null
            AuthUiResult(Result.success("登录成功"),notice)
        } catch (e: Exception) {
            AuthUiResult(Result.failure(e),null)
        } finally {
            consentAuth.abandon(transition)
        }
    }

    suspend fun register(ctx: Context, u: String, e: String, pw: String, ph: String): Result<String> =
        registerInternal(ctx,u,e,pw,ph,observeUi = false).result

    internal suspend fun registerForUi(ctx: Context,u: String,e: String,pw: String,ph: String): AuthUiResult =
        registerInternal(ctx,u,e,pw,ph,observeUi = true)

    private suspend fun registerInternal(ctx: Context,u: String,e: String,pw: String,ph: String,
                                        observeUi: Boolean): AuthUiResult {
        val transition = consentAuth.begin(ConsentAuthTransitionKind.REGISTER, ::actualConsentIdentity)
        return try {
            val res = ApiClient.api.register(RegisterRequest(u, e, pw, ph))
            consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) {
                token = res.token
                userId = res.user.id
            }
            username = res.user.username
            bio = res.user.bio
            email = res.user.email
            phone = res.user.phone
            location = res.user.location
            accountId = res.user.account_id
            avatarUrl = res.user.avatar_url
            val receipt = consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) {
                isLoggedIn = true
            }
            saveLocal(ctx)
            val published = consentAuth.finishServer(transition,receipt,
                ConsentLegacyIdentity(res.user.id,res.token,true),::actualConsentIdentity)
            val notice = if (observeUi) verifiedAuthUiNotice(published,transition.epoch,res.user.id,
                ::consentAuthSnapshot,::consentAuthNoticeNow) else null
            AuthUiResult(Result.success("注册成功"),notice)
        } catch (e: Exception) {
            AuthUiResult(Result.failure(e),null)
        } finally {
            consentAuth.abandon(transition)
        }
    }

    suspend fun saveProfile(ctx: Context, u: String, b: String, l: String, e: String, ph: String): Result<String> {
        return try {
            val user = ApiClient.api.updateProfile(
                "Bearer $token",
                UserData(username = u, bio = b, location = l, email = e, phone = ph)
            )
            username = user.username
            bio = user.bio
            email = user.email
            phone = user.phone
            location = user.location
            saveLocal(ctx)
            Result.success("保存成功")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun changePw(old: String, new: String): Result<String> {
        return try {
            ApiClient.api.changePassword("Bearer $token", PasswordRequest(old, new))
            Result.success("密码已修改")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun logout(ctx: Context) {
        val transition = consentAuth.begin(ConsentAuthTransitionKind.LOGOUT, ::actualConsentIdentity)
        try {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
            consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) {
                isLoggedIn = false
                token = ""
            }
            username = ""
            bio = ""
            email = ""
            phone = ""
            location = ""
            accountId = ""
            avatarUrl = ""
            consentAuth.observeLegacyMutation(transition, ::actualConsentIdentity) { userId = 0 }
        } finally {
            consentAuth.abandon(transition)
        }
    }
}
