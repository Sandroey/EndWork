package com.example.mpfor200.screens

import java.util.UUID

internal enum class PostEditRoute { STUDIO, EDITOR }

/** Main-thread, process-only ActivityResult correlation. Not a photo or remote authority. */
internal class PostEditRequest internal constructor(
    val route: PostEditRoute, val nonce: String, val slot: Int,
    internal val owner: Any, internal val notice: Any, internal val draft: Any
) {
    override fun toString() = "PostEditRequest(redacted)"
}

internal class PostEditResultGate {
    private var pending: PostEditRequest? = null

    fun begin(route: PostEditRoute, owner: Any, notice: Any, slot: Int, draft: Any): PostEditRequest? {
        if (slot < 0 || pending != null) return null
        return PostEditRequest(route, UUID.randomUUID().toString(), slot, owner, notice, draft)
            .also { pending = it }
    }

    fun matches(request: PostEditRequest, owner: Any, notice: Any, slot: Int, draft: Any?): Boolean =
        pending === request && request.owner === owner && request.notice === notice &&
            request.slot == slot && request.draft === draft

    /** A callback from another route or an older non-null nonce cannot consume the new request.
     * A cancellation without data can settle the sole real outstanding single-launch route. */
    fun consume(route: PostEditRoute, returnedNonce: String?, resultOk: Boolean,
                owner: Any, notice: Any, slot: Int, draft: Any?): Settlement? {
        val request = pending ?: return null
        if (request.route != route || request.owner !== owner ||
            (returnedNonce != null && returnedNonce != request.nonce)) return null
        val accepted = resultOk && returnedNonce == request.nonce &&
            matches(request, owner, notice, slot, draft)
        pending = null
        return Settlement(request, accepted)
    }

    fun cancel(request: PostEditRequest): Boolean {
        if (pending !== request) return false
        pending = null
        return true
    }

    class Settlement internal constructor(val request: PostEditRequest, val accepted: Boolean) {
        override fun toString() = "PostEditSettlement(redacted)"
    }
}
