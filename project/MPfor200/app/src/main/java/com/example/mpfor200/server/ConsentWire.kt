package com.example.mpfor200.server

import com.example.mpfor200.agent.consent.RemoteConsentPayload
import com.example.mpfor200.agent.consent.RemoteConsentPhase
import com.example.mpfor200.agent.consent.VerifiedUploadPayload
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.logging.HttpLoggingInterceptor
import okio.Buffer
import okio.BufferedSink
import okio.ForwardingSink
import okio.buffer
import retrofit2.Call
import retrofit2.Retrofit
import retrofit2.Callback
import retrofit2.SkipCallbackExecutor
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Tag
import java.io.Closeable
import java.io.IOException
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val CONSENT_MAX_JPEG_BYTES = 8 * 1024 * 1024
internal const val CONSENT_MAX_JSON_BYTES = 64 * 1024
internal const val CONSENT_MAX_RESPONSE_BYTES = 1024 * 1024
private const val MULTIPART_OVERHEAD_BYTES = 16 * 1024L
private val JSON_MIME = "application/json; charset=utf-8".toMediaType()
private val JPEG_MIME = "image/jpeg".toMediaType()
private val BEARER_HEADER = Regex("Bearer [A-Za-z0-9._~+/=-]{1,8192}")

internal enum class ConsentWireRoute(val relativePath: String, val maxWireBytes: Long) {
    UPLOAD("api/upload", CONSENT_MAX_JPEG_BYTES.toLong() + MULTIPART_OVERHEAD_BYTES),
    EDIT("api/ai/agent/edit", CONSENT_MAX_JSON_BYTES.toLong()),
    TEXT("api/ai/chat", CONSENT_MAX_JSON_BYTES.toLong())
}

/** Frozen, validated wire payload. Preparation is pure: no Retrofit call is created yet. */
internal sealed class ConsentPreparedBody(
    internal val route: ConsentWireRoute,
    internal val body: RequestBody,
    val wireBytes: Long
) {
    final override fun toString(): String = "ConsentPreparedBody(route=$route, bytes=$wireBytes)"

    class Upload private constructor(body: RequestBody, length: Long) :
        ConsentPreparedBody(ConsentWireRoute.UPLOAD,body,length) {
        companion object {
            fun prepare(payload: VerifiedUploadPayload): Upload? {
                if (payload.byteCount !in 1..CONSENT_MAX_JPEG_BYTES || payload.mimeType != "image/jpeg")
                    return null
                // The verified snapshot supplies a private copy. No photo URI or original filename.
                val bytes = payload.bytesForUpload()
                if (bytes.size != payload.byteCount || bytes.size < 4 ||
                    (bytes[0].toInt() and 255) != 0xff || (bytes[1].toInt() and 255) != 0xd8 ||
                    (bytes[bytes.size-2].toInt() and 255) != 0xff || (bytes.last().toInt() and 255) != 0xd9 ||
                    RemoteConsentPayload.digestBytes(bytes) != payload.sha256
                ) return null
                val part = bytes.toRequestBody(JPEG_MIME)
                val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("file","approved.jpg",part).build()
                val length = body.contentLength()
                return Upload(body,length).takeIf {
                    length - bytes.size.toLong() in 1L..MULTIPART_OVERHEAD_BYTES &&
                        length <= ConsentWireRoute.UPLOAD.maxWireBytes
                }
            }
        }
    }

    class Edit private constructor(body: RequestBody, length: Long) :
        ConsentPreparedBody(ConsentWireRoute.EDIT,body,length) {
        companion object {
            fun prepare(moshi: Moshi, request: AgentEditRequest): Edit? {
                if (request.engine != "jimeng" || request.model != "auto" || request.image_url.isBlank() ||
                    RemoteConsentPayload.digestText(request.image_url) == null ||
                    RemoteConsentPayload.approvedTextDigest(request.instruction,RemoteConsentPhase.EDIT) == null
                ) return null
                val bytes = moshi.adapter(AgentEditRequest::class.java).serializeNulls()
                    .toJson(request).toByteArray(Charsets.UTF_8)
                if (bytes.size !in 1..CONSENT_MAX_JSON_BYTES) return null
                return Edit(bytes.toRequestBody(JSON_MIME),bytes.size.toLong())
            }
        }
    }

    class Text private constructor(body: RequestBody, length: Long) :
        ConsentPreparedBody(ConsentWireRoute.TEXT,body,length) {
        companion object {
            fun prepare(moshi: Moshi, request: AiChatRequest): Text? {
                // Defense in depth: selected-image text has no image/history/location context.
                if (RemoteConsentPayload.approvedTextDigest(request.message,RemoteConsentPhase.TEXT_ONLY) == null ||
                    request.image_url.isNotEmpty() || request.image_stats != null ||
                    request.history.isNotEmpty() || request.context_summary.isNotEmpty() ||
                    request.latitude != null || request.longitude != null ||
                    request.location_name.isNotEmpty() || request.local_date.isNotEmpty() ||
                    request.location_attempted || request.location_error.isNotEmpty()) return null
                val bytes = moshi.adapter(AiChatRequest::class.java).serializeNulls()
                    .toJson(request).toByteArray(Charsets.UTF_8)
                if (bytes.size !in 1..CONSENT_MAX_JSON_BYTES) return null
                return Text(bytes.toRequestBody(JSON_MIME),bytes.size.toLong())
            }
        }
    }
}

/**
 * Ephemeral tag bound to exactly one prepared call and an explicit captured authority header.
 * The live check is supplied by the consent orchestrator and must recheck the actual gate,
 * current authoritative auth/session and page; it never reads a dynamic token fallback.
 */
internal class ConsentWireAttempt(
    internal val prepared: ConsentPreparedBody,
    private val authorization: String,
    private val stillCurrent: () -> Boolean
) {
    private val entered = AtomicBoolean(false)
    private val networkEntered = AtomicBoolean(false)
    private val wrapped = AtomicReference<RequestBody?>(null)

    val route: ConsentWireRoute get() = prepared.route

    internal fun header(): String = authorization

    internal fun active(): Boolean = try {
        stillCurrent()
    } catch (_: Exception) {
        // Interceptors must fail closed with IOException, not unchecked provider errors.
        // Coroutine cancellation is propagated by the waiting transport call itself.
        false
    }

    internal fun matchesHeader(request: Request): Boolean =
        BEARER_HEADER.matches(authorization) &&
            request.headers("Authorization") == listOf(authorization) && request.header("Cookie") == null

    /** Once per application invocation, even if a caller accidentally queues the same tag twice. */
    internal fun wrapApplicationBody(original: RequestBody): RequestBody? {
        if (original !== prepared.body || !active() || !entered.compareAndSet(false,true)) return null
        val body = ConsentOneShotBody(original,prepared.wireBytes,::active)
        return if (wrapped.compareAndSet(null,body)) body else null
    }

    /** A second actual HTTP exchange on the same ticket must fail before its headers/body. */
    internal fun claimNetwork(body: RequestBody): Boolean =
        wrapped.get() === body && active() && networkEntered.compareAndSet(false,true)

    override fun toString() = "ConsentWireAttempt(route=$route)"
}

/** 4.12 retryOnConnectionFailure=false alone does not rule out all HTTP follow-up responses. */
internal class ConsentOneShotBody(
    private val delegate: RequestBody,
    private val expectedBytes: Long,
    private val stillCurrent: () -> Boolean
) : RequestBody() {
    private val wrote = AtomicBoolean(false)
    override fun contentType() = delegate.contentType()
    override fun contentLength() = expectedBytes
    override fun isOneShot() = true
    override fun isDuplex() = false

    override fun writeTo(sink: BufferedSink) {
        if (!wrote.compareAndSet(false,true) || expectedBytes <= 0 ||
            delegate.contentLength() != expectedBytes || !active())
            throw IOException("Consent body unavailable")
        // Bound actual writes, not just the declared content length. A short body, partial
        // failure, excessive write or revoked scope is never permission to replay.
        var written = 0L
        val bounded = object : ForwardingSink(sink) {
            override fun write(source: Buffer, byteCount: Long) {
                if (byteCount < 0 || byteCount > expectedBytes - written || !active())
                    throw IOException("Consent body unavailable")
                super.write(source,byteCount)
                written += byteCount
            }
            override fun flush() {
                if (!active()) throw IOException("Consent body unavailable")
                super.flush()
            }
            override fun close() { throw IOException("Unexpected consent body close") }
        }.buffer()
        delegate.writeTo(bounded)
        bounded.emit()
        if (written != expectedBytes) throw IOException("Consent body unavailable")
    }

    private fun active(): Boolean = try { stillCurrent() } catch (_: Exception) { false }

    override fun toString() = "ConsentOneShotBody(redacted)"
}

/** Checks the configured origin AND the exact three allowed request URLs. */
private fun validatedAttempt(base: HttpUrl, request: Request): ConsentWireAttempt {
    val attempt = request.tag(ConsentWireAttempt::class.java)
        ?: throw IOException("Consent scope unavailable")
    val expected = base.resolve(attempt.route.relativePath)
    if (expected == null || request.url != expected || request.method != "POST" ||
        !attempt.matchesHeader(request) || !attempt.active())
        throw IOException("Consent scope unavailable")
    val body = request.body ?: throw IOException("Consent body unavailable")
    val length = body.contentLength()
    if (length != attempt.prepared.wireBytes || length !in 1L..attempt.route.maxWireBytes || body.isDuplex())
        throw IOException("Consent body unavailable")
    return attempt
}

/** Must precede legacy interceptors. The network guard is separate, not simulated by this layer. */
internal class ConsentApplicationGuard(private val base: HttpUrl) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val attempt = validatedAttempt(base,request)
        val body = attempt.wrapApplicationBody(requireNotNull(request.body))
            ?: throw IOException("Consent scope unavailable")
        val guarded = request.newBuilder().method("POST",body).build()
        // Recheck directly before entering the rest of the application chain.
        if (!attempt.active()) throw IOException("Consent scope unavailable")
        val response = chain.proceed(guarded)
        // The application chain observes decoded response data; Retrofit has not parsed
        // the success body or buffered an errorBody yet. Bound both known and unknown lengths.
        val responseBody = response.body ?: return response
        try {
            if (responseBody.contentLength() > CONSENT_MAX_RESPONSE_BYTES.toLong() ||
                responseBody.source().request(CONSENT_MAX_RESPONSE_BYTES.toLong() + 1L)
            ) throw IOException("Consent response exceeds limit")
            return response
        } catch (cancel: CancellationException) {
            responseBody.close()
            throw cancel
        } catch (_: Exception) {
            responseBody.close()
            throw IOException("Consent response unavailable")
        }
    }
}

internal class ConsentNetworkGuard(private val base: HttpUrl) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val attempt = validatedAttempt(base,request)
        val body = request.body ?: throw IOException("Consent body unavailable")
        if (!body.isOneShot() || !attempt.claimNetwork(body))
            throw IOException("Consent scope unavailable")
        // This check is before a single HTTP exchange, not before every socket event
        // (connection establishment may already have happened).
        if (!attempt.active()) throw IOException("Consent scope unavailable")
        return chain.proceed(request)
    }
}

/** Build only a restricted clone. Existing shared/streaming clients are never mutated. */
internal object RouteScopedConsentClient {
    fun build(shared: OkHttpClient, base: HttpUrl): OkHttpClient = shared.newBuilder().apply {
        interceptors().removeAll { it is AuthInterceptor || it is HttpLoggingInterceptor }
        networkInterceptors().removeAll { it is AuthInterceptor || it is HttpLoggingInterceptor }
        retryOnConnectionFailure(false)
        followRedirects(false)
        followSslRedirects(false)
        authenticator(Authenticator.NONE)
        proxyAuthenticator(Authenticator.NONE)
        cookieJar(CookieJar.NO_COOKIES)
        cache(null)
        interceptors().add(0,ConsentApplicationGuard(base))
        // Preserve the existing configured origin, TLS/trust/host validation and offline
        // interceptor. Insert immediately before the single network exchange.
        networkInterceptors().add(ConsentNetworkGuard(base))
    }.build()
}

internal sealed interface ConsentWireReply<out T> {
    class Http<T>(val status: Int, val body: T?) : ConsentWireReply<T> {
        override fun toString() = "ConsentWireReply.Http(status=$status)"
    }
    data object Failed : ConsentWireReply<Nothing>
}

/**
 * The gate is revoked synchronously by the controller. Retrofit's standard awaitResponse
 * cancellation handler invokes Call.cancel() inline: a TLS/socket close can block the UI.
 * Dispatch cancellation independently of the cancelled page/job. At most one cancel is
 * scheduled per exact call; limited concurrency is process-wide, not a per-page queue.
 * Response disposal has its own IO lane and is not held hostage by a blocked cancellation.
 */
@OptIn(ExperimentalCoroutinesApi::class)
private object ConsentWireIo {
    private val cancellation = Dispatchers.IO.limitedParallelism(3)

    fun cancel(call: Call<*>) {
        cancellation.dispatch(EmptyCoroutineContext, Runnable {
            // Best effort physical interruption, not proof that anything was unsent.
            try { call.cancel() } catch (_: Exception) { /* Never retry or log wire data. */ }
        })
    }

    fun dispose(block: () -> Unit) = Dispatchers.IO.dispatch(EmptyCoroutineContext,Runnable(block))
}

/** The continuation owns only a DTO/status, never a ResponseBody or other live resource. */
internal suspend fun <T> awaitConsentWireReply(call: Call<T>,
    mayEnqueue: () -> Boolean = { true }): ConsentWireReply<T> = suspendCancellableCoroutine { continuation ->
    val cancelScheduled = AtomicBoolean(false)
    val callbackLock = Any()
    var terminal = false
    // Retrofit delivers one terminal callback; also defend against a repeated or late callback.
    // Identity protects a repeated Response/body from a double close. These refs are per-call.
    val claimedResources = IdentityHashMap<Closeable,Unit>()
    fun claimTerminal(): Boolean = synchronized(callbackLock) {
        if (terminal) false else { terminal = true; true }
    }

    continuation.invokeOnCancellation {
        if (cancelScheduled.compareAndSet(false,true)) ConsentWireIo.cancel(call)
    }
    if (!continuation.isActive) return@suspendCancellableCoroutine

    val callback = object : Callback<T> {
        override fun onResponse(receivedCall: Call<T>, response: retrofit2.Response<T>) {
            val body = response.body()
            val closeableBody = body as? Closeable
            val claim = synchronized(callbackLock) {
                // A foreign callback can dispose its resources but must not settle this call.
                val publish = receivedCall === call && !terminal
                if (publish) terminal = true
                val resources = listOfNotNull(response.errorBody(),closeableBody)
                    .filter { claimedResources.put(it,Unit) == null }
                publish to resources
            }
            // Even a callback delivered on Main returns without socket/body disposal.
            ConsentWireIo.dispose {
                var cleanupFailed = false
                var cancelled: CancellationException? = null
                for (resource in claim.second) {
                    try { resource.close() }
                    catch (cancel: CancellationException) { cancelled = cancel; cleanupFailed = true }
                    catch (_: Exception) { cleanupFailed = true }
                }
                if (claim.first) {
                    val cancellationFailure = cancelled
                    if (cancellationFailure != null) continuation.resumeWithException(cancellationFailure)
                    else {
                        // Current three endpoints have non-streaming DTOs only. Do not ever
                        // hand a future unexpected live body to a cancellable continuation.
                        val reply = if (cleanupFailed || closeableBody != null) ConsentWireReply.Failed
                            else ConsentWireReply.Http(response.code(),body)
                        continuation.resume(reply)
                    }
                }
            }
        }

        override fun onFailure(receivedCall: Call<T>, failure: Throwable) {
            if (receivedCall !== call || !claimTerminal()) return
            if (failure is CancellationException || failure !is Exception)
                continuation.resumeWithException(failure)
            else continuation.resume(ConsentWireReply.Failed)
        }
    }

    try {
        // Cancel-before-enqueue where observed. A concurrent revoke after this check is
        // still fenced by the existing attempt/application/network/body guards.
        if (!continuation.isActive) return@suspendCancellableCoroutine
        if (!mayEnqueue()) {
            if (claimTerminal()) continuation.resume(ConsentWireReply.Failed)
            return@suspendCancellableCoroutine
        }
        call.enqueue(callback)
    } catch (cancel: CancellationException) {
        if (claimTerminal()) continuation.resumeWithException(cancel)
    } catch (_: Exception) {
        if (claimTerminal()) continuation.resume(ConsentWireReply.Failed)
    }
}

/** Narrow only: three typed prepared bodies and an exact one-attempt tag. */
internal interface ConsentWirePort {
    fun prepareUpload(payload: VerifiedUploadPayload): ConsentPreparedBody.Upload?
    fun prepareEdit(request: AgentEditRequest): ConsentPreparedBody.Edit?
    fun prepareText(request: AiChatRequest): ConsentPreparedBody.Text?
    suspend fun upload(prepared: ConsentPreparedBody.Upload, attempt: ConsentWireAttempt): ConsentWireReply<UploadResult>
    suspend fun edit(prepared: ConsentPreparedBody.Edit, attempt: ConsentWireAttempt): ConsentWireReply<AgentEditResponse>
    suspend fun text(prepared: ConsentPreparedBody.Text, attempt: ConsentWireAttempt): ConsentWireReply<AiChatResponse>
}

/** Only these three existing endpoints. No wide ApiService, arbitrary URL or stream fallback. */
private interface ConsentWireApi {
    @SkipCallbackExecutor
    @POST("api/upload")
    fun upload(@Header("Authorization") authorization: String, @Tag attempt: ConsentWireAttempt,
        @Body body: RequestBody): Call<UploadResult>

    @SkipCallbackExecutor
    @POST("api/ai/agent/edit")
    fun edit(@Header("Authorization") authorization: String, @Tag attempt: ConsentWireAttempt,
        @Body body: RequestBody): Call<AgentEditResponse>

    @SkipCallbackExecutor
    @POST("api/ai/chat")
    fun text(@Header("Authorization") authorization: String, @Tag attempt: ConsentWireAttempt,
        @Body body: RequestBody): Call<AiChatResponse>
}

internal class ConsentWire private constructor(
    private val api: ConsentWireApi,
    private val moshi: Moshi
) : ConsentWirePort {
    override fun prepareUpload(payload: VerifiedUploadPayload): ConsentPreparedBody.Upload? =
        safelyPrepare { ConsentPreparedBody.Upload.prepare(payload) }

    override fun prepareEdit(request: AgentEditRequest): ConsentPreparedBody.Edit? =
        safelyPrepare { ConsentPreparedBody.Edit.prepare(moshi,request) }

    override fun prepareText(request: AiChatRequest): ConsentPreparedBody.Text? =
        safelyPrepare { ConsentPreparedBody.Text.prepare(moshi,request) }

    private fun <T> safelyPrepare(block: () -> T?): T? = try {
        block()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Exception) {
        null
    }

    override suspend fun upload(prepared: ConsentPreparedBody.Upload, attempt: ConsentWireAttempt) =
        execute(prepared,attempt) { api.upload(attempt.header(),attempt,prepared.body) }

    override suspend fun edit(prepared: ConsentPreparedBody.Edit, attempt: ConsentWireAttempt) =
        execute(prepared,attempt) { api.edit(attempt.header(),attempt,prepared.body) }

    override suspend fun text(prepared: ConsentPreparedBody.Text, attempt: ConsentWireAttempt) =
        execute(prepared,attempt) { api.text(attempt.header(),attempt,prepared.body) }

    private suspend fun <T> execute(prepared: ConsentPreparedBody, attempt: ConsentWireAttempt,
        makeCall: () -> Call<T>): ConsentWireReply<T> {
        if (attempt.prepared !== prepared || !attempt.active()) return ConsentWireReply.Failed
        return try {
            // The bounded adapter returns only a sanitized status/DTO, with disposal on IO.
            awaitConsentWireReply(makeCall(),attempt::active)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ConsentWireReply.Failed
        }
    }

    companion object {
        fun create(shared: OkHttpClient, retrofit: Retrofit, moshi: Moshi): ConsentWirePort {
            val restricted = RouteScopedConsentClient.build(shared,retrofit.baseUrl())
            val api = retrofit.newBuilder().client(restricted).build()
                .create(ConsentWireApi::class.java)
            return ConsentWire(api,moshi)
        }
    }
}
