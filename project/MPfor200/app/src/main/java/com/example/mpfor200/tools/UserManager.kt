package com.example.mpfor200.tools

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.mpfor200.server.ApiClient
import com.example.mpfor200.server.LoginRequest
import com.example.mpfor200.server.PasswordRequest
import com.example.mpfor200.server.RegisterRequest
import com.example.mpfor200.server.UserData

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

    fun init(ctx: Context) {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        token = p.getString("token", "") ?: ""
        if (token.isNotEmpty()) {
            isLoggedIn = true
            username = p.getString("username", "") ?: ""
            bio = p.getString("bio", "") ?: ""
            email = p.getString("email", "") ?: ""
            phone = p.getString("phone", "") ?: ""
            location = p.getString("location", "") ?: ""
            accountId = p.getString("account_id", "") ?: ""
            avatarUrl = p.getString("avatar_url", "") ?: ""
            userId = p.getLong("user_id", 0)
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
            val user = ApiClient.api.getProfile("Bearer $token")
            username = user.username
            bio = user.bio
            email = user.email
            phone = user.phone
            location = user.location
            accountId = user.account_id
            avatarUrl = user.avatar_url
            userId = user.id
        } catch (_: Exception) {}
    }

    suspend fun login(ctx: Context, e: String, pw: String): Result<String> {
        return try {
            val res = ApiClient.api.login(LoginRequest(e, pw))
            token = res.token
            userId = res.user.id
            username = res.user.username
            bio = res.user.bio
            email = res.user.email
            phone = res.user.phone
            location = res.user.location
            accountId = res.user.account_id
            avatarUrl = res.user.avatar_url
            isLoggedIn = true
            saveLocal(ctx)
            Result.success("登录成功")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun register(ctx: Context, u: String, e: String, pw: String, ph: String): Result<String> {
        return try {
            val res = ApiClient.api.register(RegisterRequest(u, e, pw, ph))
            token = res.token
            userId = res.user.id
            username = res.user.username
            bio = res.user.bio
            email = res.user.email
            phone = res.user.phone
            location = res.user.location
            accountId = res.user.account_id
            avatarUrl = res.user.avatar_url
            isLoggedIn = true
            saveLocal(ctx)
            Result.success("注册成功")
        } catch (e: Exception) {
            Result.failure(e)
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
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
        isLoggedIn = false
        token = ""
        username = ""
        bio = ""
        email = ""
        phone = ""
        location = ""
        accountId = ""
        avatarUrl = ""
        userId = 0
    }
}