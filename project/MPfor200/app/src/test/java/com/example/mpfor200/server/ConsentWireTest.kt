package com.example.mpfor200.server

import com.example.mpfor200.agent.consent.RemoteConsentPayload
import com.example.mpfor200.agent.consent.VerifiedUploadPayload
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Connection
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.logging.HttpLoggingInterceptor
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.Callback
import retrofit2.Call as RetrofitCall
import retrofit2.Response as RetrofitResponse
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.CoroutineContext

/** All requests terminate in a synthetic interceptor or a fake Chain. No server/socket. */
class ConsentWireTest {
    private val base = "https://consent.invalid/base/".toHttpUrl()
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val syntheticAuthorization = "Bearer synthetic.token"
    private val testRef = "https://assets.invalid/static/uploads/" + "a".repeat(32) + ".jpg"
    private val jsonMime = "application/json".toMediaType()

    private fun syntheticResponse(request: Request, code: Int = 200,
        body: ResponseBody = "{}".toResponseBody(jsonMime)): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
            .message("synthetic").body(body).build()

    private fun fakeRetrofit(client: OkHttpClient) = Retrofit.Builder().baseUrl(base).client(client)
        .addConverterFactory(MoshiConverterFactory.create(moshi)).callbackExecutor { it.run() }.build()

    private fun jpeg(size: Int = 6): ByteArray = ByteArray(size).also {
        it[0]=0xff.toByte(); it[1]=0xd8.toByte()
        it[size-2]=0xff.toByte(); it[size-1]=0xd9.toByte()
    }

    private fun payload(bytes: ByteArray = jpeg()) =
        VerifiedUploadPayload(bytes,RemoteConsentPayload.digestBytes(bytes),"image/jpeg")

    private fun editRequest() = AgentEditRequest(testRef,"synthetic grade",engine="jimeng")

    private fun bodyBytes(body: RequestBody): ByteArray {
        val buffer = Buffer()
        body.writeTo(buffer)
        return buffer.readByteArray()
    }

    private class Capture {
        val requests = mutableListOf<Request>()
        val bodies = mutableListOf<ByteArray>()
        var dynamicAuthCalls = 0
        var logged = 0
        var offline = false
        var offlineChecks = 0
    }

    private fun wire(c: Capture, responder: (Request) -> Response): ConsentWirePort {
        val auth = AuthInterceptor {
            c.dynamicAuthCalls++
            "not-the-authorized-token"
        }
        val logger = HttpLoggingInterceptor { c.logged++ }.apply { level = HttpLoggingInterceptor.Level.BODY }
        val seed = OkHttpClient.Builder().addInterceptor { chain ->
            c.offlineChecks++
            if (c.offline) throw IOException("synthetic offline")
            chain.proceed(chain.request())
        }.addInterceptor(auth).addInterceptor(logger)
            .addNetworkInterceptor(logger)
            .addInterceptor { chain ->
                val request = chain.request()
                c.requests += request
                c.bodies += bodyBytes(requireNotNull(request.body))
                // This application terminal fake never calls proceed: no ConnectInterceptor,
                // network interceptor, DNS, socket, retry, redirect, or server will run.
                responder(request)
            }.build()
        return ConsentWire.create(seed,fakeRetrofit(seed),moshi)
    }

    @Test
    fun restrictedClonePreservesOriginalClientAndDisablesFallbacks() {
        val dynamic = AuthInterceptor { "synthetic" }
        val log = HttpLoggingInterceptor().apply { level=HttpLoggingInterceptor.Level.BODY }
        val marker = Interceptor { chain -> chain.proceed(chain.request()) }
        val seed = OkHttpClient.Builder().connectTimeout(15,TimeUnit.SECONDS)
            .readTimeout(600,TimeUnit.SECONDS).writeTimeout(120,TimeUnit.SECONDS)
            .addInterceptor(marker).addInterceptor(dynamic).addInterceptor(log)
            .addNetworkInterceptor(log).build()
        val scoped = RouteScopedConsentClient.build(seed,base)
        assertTrue(seed.retryOnConnectionFailure)
        assertTrue(seed.followRedirects)
        assertTrue(seed.interceptors.contains(dynamic))
        assertTrue(seed.interceptors.contains(log))
        assertTrue(seed.networkInterceptors.contains(log))
        assertFalse(scoped.retryOnConnectionFailure)
        assertFalse(scoped.followRedirects)
        assertFalse(scoped.followSslRedirects)
        assertSame(Authenticator.NONE,scoped.authenticator)
        assertSame(Authenticator.NONE,scoped.proxyAuthenticator)
        assertSame(CookieJar.NO_COOKIES,scoped.cookieJar)
        assertEquals(seed.connectTimeoutMillis,scoped.connectTimeoutMillis)
        assertEquals(seed.readTimeoutMillis,scoped.readTimeoutMillis)
        assertEquals(seed.writeTimeoutMillis,scoped.writeTimeoutMillis)
        assertSame(seed.hostnameVerifier,scoped.hostnameVerifier)
        assertSame(seed.sslSocketFactory,scoped.sslSocketFactory)
        assertTrue(scoped.interceptors.contains(marker))
        assertTrue(scoped.interceptors.first() is ConsentApplicationGuard)
        assertTrue(scoped.networkInterceptors.last() is ConsentNetworkGuard)
        assertFalse(scoped.interceptors.any { it is AuthInterceptor || it is HttpLoggingInterceptor })
        assertFalse(scoped.networkInterceptors.any { it is AuthInterceptor || it is HttpLoggingInterceptor })
    }

    @Test
    fun realRetrofitConstructsOnlyThreeFixedPostsWithSingleExplicitAuthorization() = runBlocking {
        val c=Capture()
        val wire=wire(c) { request ->
            val body=when(request.url.encodedPath) {
                "/base/api/upload" -> """{"url":"$testRef","width":2,"height":3,"size_bytes":6}"""
                "/base/api/ai/agent/edit" -> """{"output_url":"$testRef","action":"grade","process_id":2,"width":2,"height":3}"""
                "/base/api/ai/chat" -> """{"reply":"synthetic reply"}"""
                else -> error("unexpected route")
            }
            syntheticResponse(request,body=body.toResponseBody(jsonMime))
        }
        val upload=requireNotNull(wire.prepareUpload(payload()))
        val edit=requireNotNull(wire.prepareEdit(editRequest()))
        val text=requireNotNull(wire.prepareText(AiChatRequest("synthetic text")))
        assertTrue(wire.upload(upload,ConsentWireAttempt(upload,syntheticAuthorization){true}) is ConsentWireReply.Http<*>)
        assertTrue(wire.edit(edit,ConsentWireAttempt(edit,syntheticAuthorization){true}) is ConsentWireReply.Http<*>)
        assertTrue(wire.text(text,ConsentWireAttempt(text,syntheticAuthorization){true}) is ConsentWireReply.Http<*>)
        assertEquals(listOf("/base/api/upload","/base/api/ai/agent/edit","/base/api/ai/chat"),
            c.requests.map { it.url.encodedPath })
        assertTrue(c.requests.all { it.method=="POST" && it.url.host=="consent.invalid" &&
            it.headers("Authorization")==listOf(syntheticAuthorization) && it.body?.isOneShot()==true })
        val multipart=c.bodies[0]
        assertTrue(multipart.toString(Charsets.ISO_8859_1).contains("name=\"file\"; filename=\"approved.jpg\""))
        assertTrue(multipart.toString(Charsets.ISO_8859_1).contains("Content-Type: image/jpeg"))
        assertTrue(multipart.toString(Charsets.ISO_8859_1).contains(jpeg().toString(Charsets.ISO_8859_1)))
        assertEquals(upload.wireBytes,multipart.size.toLong())
        val editJson=c.bodies[1].toString(Charsets.UTF_8)
        assertTrue(editJson.contains("\"image_url\":\"$testRef\""))
        assertTrue(editJson.contains("\"engine\":\"jimeng\""))
        val textJson=c.bodies[2].toString(Charsets.UTF_8)
        for (expected in listOf(
            "\"message\":\"synthetic text\"", "\"image_url\":\"\"", "\"image_stats\":null",
            "\"history\":[]","\"context_summary\":\"\"","\"latitude\":null","\"longitude\":null",
            "\"location_name\":\"\"","\"local_date\":\"\"","\"location_attempted\":false","\"location_error\":\"\""
        )) assertTrue(textJson.contains(expected))
        assertEquals(edit.wireBytes,c.bodies[1].size.toLong())
        assertEquals(text.wireBytes,c.bodies[2].size.toLong())
        assertEquals(0,c.dynamicAuthCalls)
        assertEquals(0,c.logged)
        assertEquals(3,c.offlineChecks)
    }

    @Test
    fun offlineAndRevokedAndReplayDoNotCallTerminalFakeAgain() = runBlocking {
        val c=Capture()
        val wire=wire(c) { request -> syntheticResponse(request,body="""{"reply":"ok"}""".toResponseBody(jsonMime)) }
        val text=requireNotNull(wire.prepareText(AiChatRequest("abc")))
        c.offline=true
        assertSame(ConsentWireReply.Failed,wire.text(text,ConsentWireAttempt(text,syntheticAuthorization){true}))
        c.offline=false
        assertSame(ConsentWireReply.Failed,wire.text(text,ConsentWireAttempt(text,syntheticAuthorization){false}))
        assertTrue(c.requests.isEmpty())
        val one=ConsentWireAttempt(text,syntheticAuthorization){true}
        assertTrue(wire.text(text,one) is ConsentWireReply.Http<*>)
        assertSame(ConsentWireReply.Failed,wire.text(text,one))
        assertEquals(1,c.requests.size)
        assertEquals(0,c.dynamicAuthCalls)
    }

    @Test
    fun wirePreparerRejectsPayloadLimitsAndDoesNotMislimitMultipartOverhead() {
        val exact=jpeg(CONSENT_MAX_JPEG_BYTES)
        val prepared=requireNotNull(ConsentPreparedBody.Upload.prepare(payload(exact)))
        assertTrue(prepared.wireBytes > exact.size)
        assertTrue(prepared.wireBytes <= CONSENT_MAX_JPEG_BYTES+16L*1024)
        assertNull(ConsentPreparedBody.Upload.prepare(payload(jpeg(CONSENT_MAX_JPEG_BYTES+1))))
        assertNull(ConsentPreparedBody.Upload.prepare(VerifiedUploadPayload(jpeg(),"wrong","image/jpeg")))
        assertNull(ConsentPreparedBody.Edit.prepare(moshi,AgentEditRequest(testRef,"a".repeat(1001),engine="jimeng")))
        assertNull(ConsentPreparedBody.Edit.prepare(moshi,AgentEditRequest("x".repeat(CONSENT_MAX_JSON_BYTES),"ok",engine="jimeng")))
        assertNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("a".repeat(8001))))
        assertNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("valid",image_url=testRef)))
        assertNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("valid",latitude=1.0)))
        assertNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("valid",context_summary="private")))
        assertNotNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("a".repeat(8000))))
    }

    @Test
    fun successfulAndErrorResponseAreBoundedBeforeRetrofitParsing() = runBlocking {
        val c=Capture()
        val tooLarge=TrackingBody(CONSENT_MAX_RESPONSE_BYTES.toLong()+1,0)
        val wire=wire(c) { request -> syntheticResponse(request,200,tooLarge) }
        val text=requireNotNull(wire.prepareText(AiChatRequest("abc")))
        assertSame(ConsentWireReply.Failed,wire.text(text,ConsentWireAttempt(text,syntheticAuthorization){true}))
        assertTrue(tooLarge.closed)

        val unknownLength=TrackingBody(-1,CONSENT_MAX_RESPONSE_BYTES+1)
        val wire2=wire(c) { request -> syntheticResponse(request,413,unknownLength) }
        val text2=requireNotNull(wire2.prepareText(AiChatRequest("abc")))
        assertSame(ConsentWireReply.Failed,wire2.text(text2,ConsentWireAttempt(text2,syntheticAuthorization){true}))
        assertTrue(unknownLength.closed)
        assertEquals(2,c.requests.size)
        assertEquals(0,c.logged)
    }

    @Test
    fun terminalFake503YieldsOneWireReplyNoApplicationReplay() = runBlocking {
        val c=Capture()
        val wire=wire(c) { request -> syntheticResponse(request,503).newBuilder().header("Retry-After","0").build() }
        val text=requireNotNull(wire.prepareText(AiChatRequest("abc")))
        val reply=wire.text(text,ConsentWireAttempt(text,syntheticAuthorization){true})
        assertTrue(reply is ConsentWireReply.Http<*>)
        assertEquals(503,(reply as ConsentWireReply.Http<*>).status)
        // Terminal interceptor is a fake BEFORE RetryAndFollowUpInterceptor. It is not
        // a real-socket verification of OkHttp 503 follow-up or server billing behavior.
        assertEquals(1,c.requests.size)
    }

    @Test
    fun applicationGuardRejectsUnapprovedOriginRouteTagAndHeaderBeforeProceed() {
        val prepared=requireNotNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("abc")))
        fun attempt()=ConsentWireAttempt(prepared,syntheticAuthorization){true}
        val correct=base.resolve("api/ai/chat")!!
        val invalid=listOf(
            Request.Builder().url("https://foreign.invalid/base/api/ai/chat").post(prepared.body)
                .header("Authorization",syntheticAuthorization).tag(ConsentWireAttempt::class.java,attempt()).build(),
            Request.Builder().url(base.resolve("api/ai/chat/stream")!!).post(prepared.body)
                .header("Authorization",syntheticAuthorization).tag(ConsentWireAttempt::class.java,attempt()).build(),
            Request.Builder().url(correct).post(prepared.body).header("Authorization",syntheticAuthorization).build(),
            Request.Builder().url(correct).post(prepared.body).header("Authorization","Bearer other")
                .tag(ConsentWireAttempt::class.java,attempt()).build(),
            Request.Builder().url(correct).post(prepared.body).addHeader("Authorization",syntheticAuthorization)
                .addHeader("Authorization",syntheticAuthorization)
                .tag(ConsentWireAttempt::class.java,attempt()).build()
        )
        for (request in invalid) {
            val chain=FakeChain(request) { syntheticResponse(it) }
            expectIo { ConsentApplicationGuard(base).intercept(chain) }
            assertEquals(0,chain.proceeded)
        }
    }

    @Test
    fun independentNetworkGuardAndOneShotBodyDenyDuplicateExchangeAndWrite() {
        val prepared=requireNotNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("abc")))
        val attempt=ConsentWireAttempt(prepared,syntheticAuthorization){true}
        val request=Request.Builder().url(base.resolve("api/ai/chat")!!).post(prepared.body)
            .header("Authorization",syntheticAuthorization).tag(ConsentWireAttempt::class.java,attempt).build()
        val app=FakeChain(request){syntheticResponse(it)}
        ConsentApplicationGuard(base).intercept(app).close()
        val wrapped=requireNotNull(app.last)
        val network=FakeChain(wrapped){syntheticResponse(it)}
        ConsentNetworkGuard(base).intercept(network).close()
        expectIo { ConsentNetworkGuard(base).intercept(network) }
        assertEquals(1,network.proceeded)
        val body=requireNotNull(wrapped.body)
        assertTrue(body.isOneShot())
        assertTrue(bodyBytes(body).isNotEmpty())
        expectIo { bodyBytes(body) }
    }

    @Test
    fun finalRevocationBlocksNetworkGuardAndBodyEvenAfterApplicationAdmission() {
        val prepared=requireNotNull(ConsentPreparedBody.Text.prepare(moshi,AiChatRequest("abc")))
        var current=true
        val attempt=ConsentWireAttempt(prepared,syntheticAuthorization){current}
        val request=Request.Builder().url(base.resolve("api/ai/chat")!!).post(prepared.body)
            .header("Authorization",syntheticAuthorization).tag(ConsentWireAttempt::class.java,attempt).build()
        val app=FakeChain(request){syntheticResponse(it)}
        ConsentApplicationGuard(base).intercept(app).close()
        val wrapped=requireNotNull(app.last)
        current=false
        val network=FakeChain(wrapped){syntheticResponse(it)}
        expectIo { ConsentNetworkGuard(base).intercept(network) }
        assertEquals(0,network.proceeded)
        val sink=Buffer()
        expectIo { requireNotNull(wrapped.body).writeTo(sink) }
        assertEquals(0L,sink.size)
    }

    @Test
    fun failedPartialBodyIsStillConsumedAndNeverRewritten() {
        var writes=0
        val delegate=object : RequestBody() {
            override fun contentType(): MediaType?=null
            override fun contentLength()=2L
            override fun writeTo(sink: BufferedSink) {
                writes++
                sink.writeUtf8("a").emit()
                throw IOException("synthetic partial write")
            }
        }
        val wrapped=ConsentOneShotBody(delegate,2){true}
        val sink=Buffer()
        expectIo { wrapped.writeTo(sink) }
        expectIo { wrapped.writeTo(sink) }
        assertEquals(1,writes)
        assertEquals("a",sink.readUtf8())
    }

    @Test
    fun boundedOneShotRejectsTooLongShortAndUnknownBodies() {
        fun delegate(declared:Long, emitted:String)=object:RequestBody() {
            override fun contentType():MediaType?=null
            override fun contentLength()=declared
            override fun writeTo(sink:BufferedSink){ sink.writeUtf8(emitted) }
        }
        val overflowing=ConsentOneShotBody(delegate(2,"abc"),2){true}
        val overflowSink=Buffer()
        expectIo{overflowing.writeTo(overflowSink)}
        assertEquals(0L,overflowSink.size)
        expectIo{overflowing.writeTo(overflowSink)}
        val short=ConsentOneShotBody(delegate(2,"a"),2){true}
        val shortSink=Buffer()
        expectIo{short.writeTo(shortSink)}
        assertEquals("a",shortSink.readUtf8())
        expectIo{short.writeTo(shortSink)}
        val unknown=ConsentOneShotBody(delegate(-1,"a"),2){true}
        val unknownSink=Buffer()
        expectIo{unknown.writeTo(unknownSink)}
        assertEquals(0L,unknownSink.size)
    }

    @Test
    fun scopeRevokedMidBodyStopsSubsequentWritesAndCannotReplay() {
        var active=true
        val delegate=object:RequestBody() {
            override fun contentType():MediaType?=null
            override fun contentLength()=2L
            override fun writeTo(sink:BufferedSink){
                sink.writeUtf8("a").emit()
                active=false
                sink.writeUtf8("b").emit()
            }
        }
        val wrapped=ConsentOneShotBody(delegate,2){active}
        val sink=Buffer()
        expectIo{wrapped.writeTo(sink)}
        assertEquals("a",sink.readUtf8())
        expectIo{wrapped.writeTo(sink)}
    }

    /** Fake Retrofit boundary; no socket, DNS, TLS, service/account, or real cancellation IO. */
    private class AwaitCall<T>(private val holdCancel: Boolean = false,
        private val throwOnEnqueue: Boolean = false) : RetrofitCall<T> {
        val enqueues = AtomicInteger()
        val cancels = AtomicInteger()
        val cancelThread = AtomicReference<Thread>()
        val cancelEntered = CountDownLatch(1)
        val cancelRelease = CountDownLatch(if (holdCancel) 1 else 0)
        val cancelFinished = CountDownLatch(1)
        private val callback = AtomicReference<Callback<T>>()
        override fun enqueue(next: Callback<T>) {
            check(enqueues.incrementAndGet() == 1)
            check(callback.compareAndSet(null,next))
            if (throwOnEnqueue) throw IOException("synthetic enqueue failure")
        }
        fun respond(response: RetrofitResponse<T>, actual: RetrofitCall<T> = this) =
            requireNotNull(callback.get()).onResponse(actual,response)
        fun fail(failure: Throwable, actual: RetrofitCall<T> = this) =
            requireNotNull(callback.get()).onFailure(actual,failure)
        override fun cancel() {
            cancels.incrementAndGet()
            cancelThread.set(Thread.currentThread())
            cancelEntered.countDown()
            try { check(cancelRelease.await(5,TimeUnit.SECONDS)) }
            finally { cancelFinished.countDown() }
        }
        override fun isExecuted() = enqueues.get() != 0
        override fun isCanceled() = cancels.get() != 0
        override fun execute(): RetrofitResponse<T> = error("No execute or socket")
        override fun clone(): RetrofitCall<T> = error("No retry/clone")
        override fun request(): Request = Request.Builder().url("https://consent.invalid/").build()
        override fun timeout(): okio.Timeout = okio.Timeout.NONE
    }

    private class AwaitBody(holdClose: Boolean = false) : ResponseBody() {
        val closes = AtomicInteger()
        val closeThread = AtomicReference<Thread>()
        val closeEntered = CountDownLatch(1)
        val closeRelease = CountDownLatch(if (holdClose) 1 else 0)
        val closeFinished = CountDownLatch(1)
        private val buffer = Buffer().writeUtf8("synthetic error")
        override fun contentType(): MediaType?=null
        override fun contentLength()=buffer.size
        override fun source(): BufferedSource=buffer
        override fun close() {
            closes.incrementAndGet()
            closeThread.set(Thread.currentThread())
            closeEntered.countDown()
            try { check(closeRelease.await(5,TimeUnit.SECONDS)); super.close() }
            finally { closeFinished.countDown() }
        }
    }

    private fun CountDownLatch.requireReached() = assertTrue(await(5,TimeUnit.SECONDS))

    @Test
    fun awaitReplyReturnsOnlyFirstExactDtoAndStatusWithoutReenqueue() = runBlocking {
        val call=AwaitCall<String>()
        val result=async(start=CoroutineStart.UNDISPATCHED) { awaitConsentWireReply(call) }
        assertEquals(1,call.enqueues.get())
        call.respond(RetrofitResponse.success(201,"first"))
        call.respond(RetrofitResponse.success(202,"duplicate"))
        call.fail(IOException("late"))
        val reply=withTimeout(5000){result.await()} as ConsentWireReply.Http
        assertEquals(201,reply.status)
        assertEquals("first",reply.body)
        assertEquals(1,call.enqueues.get())
        assertEquals(0,call.cancels.get())
    }

    @Test
    fun physicalCancelDoesNotBlockCallerAndNeverCancelsAnotherCall() = runBlocking {
        val old=AwaitCall<String>(holdCancel=true)
        val next=AwaitCall<String>()
        val pending=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(old)}
        val successor=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(next)}
        val returned=CountDownLatch(1)
        val caller=Thread { try { pending.cancel(); pending.cancel() } finally { returned.countDown() } }
        caller.start()
        try {
            old.cancelEntered.requireReached()
            // Physical cancellation deliberately blocks until the test releases it.
            returned.requireReached()
            assertEquals(1L,old.cancelFinished.count)
            assertNotSame(caller,old.cancelThread.get())
            assertEquals(1,old.cancels.get())
            assertEquals(0,next.cancels.get())
            old.respond(RetrofitResponse.success("late old"))
            next.respond(RetrofitResponse.success("new"))
            val reply=withTimeout(5000){successor.await()} as ConsentWireReply.Http
            assertEquals("new",reply.body)
            assertTrue(pending.isCancelled)
        } finally { old.cancelRelease.countDown(); caller.join(5000); pending.cancelAndJoin(); successor.cancelAndJoin() }
        old.cancelFinished.requireReached()
        assertEquals(1,old.enqueues.get())
        assertEquals(1,next.enqueues.get())
    }

    @Test
    fun errorBodyClosesOffCallbackBeforeStatusCanBePublished() = runBlocking {
        val call=AwaitCall<String>()
        val task=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(call)}
        val error=AwaitBody(holdClose=true)
        val response=RetrofitResponse.error<String>(422,error)
        val returned=CountDownLatch(1)
        val caller=Thread { try { call.respond(response); call.respond(response) } finally { returned.countDown() } }
        caller.start()
        try {
            error.closeEntered.requireReached()
            returned.requireReached()
            assertNotSame(caller,error.closeThread.get())
            assertFalse(task.isCompleted)
            assertEquals(1L,error.closeFinished.count)
        } finally { error.closeRelease.countDown(); caller.join(5000) }
        val reply=withTimeout(5000){task.await()} as ConsentWireReply.Http
        assertEquals(422,reply.status)
        assertNull(reply.body)
        assertEquals(1,error.closes.get())
    }

    @Test
    fun delayedPhysicalCancelDoesNotPreventLateAndDuplicateErrorDisposal() = runBlocking {
        val call=AwaitCall<String>(holdCancel=true)
        val task=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(call)}
        val first=AwaitBody()
        val duplicate=AwaitBody()
        val sameResponse=RetrofitResponse.error<String>(503,first)
        task.cancel()
        try {
            call.cancelEntered.requireReached()
            call.respond(sameResponse)
            call.respond(sameResponse)
            call.respond(RetrofitResponse.error(500,duplicate))
            call.fail(IOException("late cancellation"))
            first.closeFinished.requireReached()
            duplicate.closeFinished.requireReached()
            assertEquals(1L,call.cancelFinished.count)
            assertNotSame(Thread.currentThread(),first.closeThread.get())
            assertNotSame(Thread.currentThread(),duplicate.closeThread.get())
            assertTrue(task.isCancelled)
            assertEquals(1,first.closes.get())
            assertEquals(1,duplicate.closes.get())
            assertEquals(1,call.enqueues.get())
        } finally { call.cancelRelease.countDown(); task.cancelAndJoin() }
        call.cancelFinished.requireReached()
        assertEquals(1,call.cancels.get())
    }

    @Test
    fun unexpectedStreamingSuccessIsDisposedAndNeverPublished() = runBlocking {
        val call=AwaitCall<ResponseBody>()
        val task=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(call)}
        val body=AwaitBody()
        call.respond(RetrofitResponse.success(body))
        assertEquals(ConsentWireReply.Failed,withTimeout(5000){task.await()})
        body.closeFinished.requireReached()
        assertEquals(1,body.closes.get())
        assertNotSame(Thread.currentThread(),body.closeThread.get())
    }

    @Test
    fun foreignResponseCannotSettleCurrentCallButItsErrorIsDisposed() = runBlocking {
        val call=AwaitCall<String>()
        val foreign=AwaitCall<String>()
        val task=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(call)}
        val body=AwaitBody()
        call.respond(RetrofitResponse.error(409,body),foreign)
        call.fail(IOException("wrong callback"),foreign)
        body.closeFinished.requireReached()
        assertFalse(task.isCompleted)
        call.respond(RetrofitResponse.success("actual"))
        val reply=withTimeout(5000){task.await()} as ConsentWireReply.Http
        assertEquals("actual",reply.body)
        assertEquals(0,foreign.cancels.get())
        assertEquals(1,body.closes.get())
    }

    private class PausedDispatcher : CoroutineDispatcher() {
        val queue=LinkedBlockingQueue<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.add(block) }
    }

    @Test
    fun cancellationAfterCallbackBeforeDeliveryKeepsDisposedErrorAndNoResult() = runBlocking {
        val dispatch=PausedDispatcher()
        val parent=Job()
        val call=AwaitCall<String>()
        val task=CoroutineScope(parent+dispatch).async(start=CoroutineStart.UNDISPATCHED){ awaitConsentWireReply(call) }
        val body=AwaitBody()
        try {
            call.respond(RetrofitResponse.error(401,body))
            body.closeFinished.requireReached()
            val resumed=dispatch.queue.poll(5,TimeUnit.SECONDS)
            assertNotNull(resumed)
            // Worker has released the ResponseBody and queued the pure DTO/status resume.
            // Cancellation wins before the caller dispatcher delivers the success value.
            task.cancel()
            requireNotNull(resumed).run()
            assertTrue(task.isCancelled)
            assertTrue(task.isCompleted)
            call.cancelFinished.requireReached()
            assertEquals(1,body.closes.get())
            assertEquals(1,call.cancels.get())
            assertEquals(1,call.enqueues.get())
        } finally { parent.cancel(); while(true) { (dispatch.queue.poll() ?: break).run() } }
    }

    @Test
    fun staleBeforeEnqueueAndEnqueueFailureDoNotRetryOrReturnSuccess() = runBlocking {
        val stale=AwaitCall<String>()
        assertEquals(ConsentWireReply.Failed,awaitConsentWireReply(stale){false})
        assertEquals(0,stale.enqueues.get())
        val failed=AwaitCall<String>(throwOnEnqueue=true)
        assertEquals(ConsentWireReply.Failed,awaitConsentWireReply(failed))
        failed.respond(RetrofitResponse.success("late after synchronous error"))
        assertEquals(1,failed.enqueues.get())
        assertEquals(0,failed.cancels.get())
    }

    @Test
    fun alreadyCancelledCoroutineDoesNotEnqueueAndCancellationExceptionPropagates() = runBlocking {
        val stopped=Job().also{it.cancel()}
        val before=AwaitCall<String>()
        val task=CoroutineScope(stopped).async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(before)}
        task.join()
        assertTrue(task.isCancelled)
        assertEquals(0,before.enqueues.get())
        before.cancelFinished.requireReached()
        assertEquals(1,before.cancels.get())
        val actual=AwaitCall<String>()
        val pending=async(start=CoroutineStart.UNDISPATCHED){awaitConsentWireReply(actual)}
        actual.fail(CancellationException("synthetic cancellation"))
        try { pending.await(); fail("Cancellation must not become a result") }
        catch (_:CancellationException) { /* expected */ }
        assertEquals(1,actual.enqueues.get())
    }

    private class TrackingBody(private val declared:Long, bytes:Int) : ResponseBody() {
        var closed=false
        private val buffer=Buffer().write(ByteArray(bytes))
        override fun contentType(): MediaType?="application/json".toMediaType()
        override fun contentLength()=declared
        override fun source(): BufferedSource=buffer
        override fun close(){closed=true;super.close()}
    }

    private class FakeChain(private val incoming: Request,
        private val terminal:(Request)->Response) : Interceptor.Chain {
        var proceeded=0
        var last:Request?=null
        override fun request()=incoming
        override fun proceed(request:Request):Response { proceeded++;last=request;return terminal(request) }
        override fun connection(): Connection?=null
        override fun call(): Call=error("No real call")
        override fun connectTimeoutMillis()=0
        override fun readTimeoutMillis()=0
        override fun writeTimeoutMillis()=0
        override fun withConnectTimeout(timeout:Int,unit:TimeUnit):Interceptor.Chain=this
        override fun withReadTimeout(timeout:Int,unit:TimeUnit):Interceptor.Chain=this
        override fun withWriteTimeout(timeout:Int,unit:TimeUnit):Interceptor.Chain=this
    }

    private fun expectIo(block:()->Unit) {
        try { block();fail("Expected restricted transport refusal") } catch (_:IOException) {}
    }
}
