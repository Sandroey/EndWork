package com.example.mpfor200.agent.consent

import com.example.mpfor200.server.AgentEditResponse
import com.example.mpfor200.server.AiChatResponse
import com.example.mpfor200.server.CONSENT_MAX_JPEG_BYTES
import com.example.mpfor200.server.ConsentPreparedBody
import com.example.mpfor200.server.ConsentWireAttempt
import com.example.mpfor200.server.ConsentWirePort
import com.example.mpfor200.server.ConsentWireReply
import com.example.mpfor200.server.ConsentWireRoute
import com.example.mpfor200.server.UploadResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import java.util.WeakHashMap

/**
 * Testable contract for the future authoritative auth publisher. No UI may mint a real
 * authentication epoch or supply a raw token. That publisher/factory is NOT wired here.
 * A future production provider must return the same immutable object for the current
 * auth event and replace/clear it on every real identity transition, including re-login.
 */
internal class ConsentAuthSnapshot private constructor(
    val ownerId: Long,
    val authEpoch: Long,
    val fingerprint: String,
    private val token: String
) {
    internal fun explicitHeader(): String? =
        if (RemoteConsentPayload.digestText(token) == fingerprint) "Bearer $token" else null

    override fun toString() = "ConsentAuthSnapshot(redacted)"

    companion object {
        private val tokenFormat = Regex("[A-Za-z0-9._~+/=-]{1,8192}")

        /** Authority-only in a future package; this release uses it with synthetic test tokens. */
        fun fromAuthority(ownerId: Long, epoch: Long, token: String): ConsentAuthSnapshot? {
            if (ownerId <= 0 || epoch <= 0 || !tokenFormat.matches(token)) return null
            val fingerprint = RemoteConsentPayload.digestText(token) ?: return null
            return ConsentAuthSnapshot(ownerId,epoch,fingerprint,token)
        }
    }
}

internal fun interface ConsentAuthProvider {
    fun current(): ConsentAuthSnapshot?
}

/** Page-side state deliberately has NO owner, epoch, fingerprint or token fields. */
internal data class ConsentPageSnapshot(
    val sessionId: String,
    val sourceVersion: String,
    val requestGeneration: Long,
    val actionId: String,
    val selectedImagePresent: Boolean,
    val remoteEligible: Boolean,
    val currentTextDigest: String?
) {
    override fun toString() = "ConsentPageSnapshot(redacted)"
}

internal fun interface ConsentPageProvider {
    /** A thread-safe immutable current reference, replaced/cleared on real page invalidation. */
    fun current(): ConsentPageSnapshot?
}

internal enum class ConsentStopReason {
    INVALID_PAYLOAD, OFFLINE, SERVER_REJECTED, UNCERTAIN_RESPONSE, CALL_FAILED, CANCELLED
}

internal class ConsentEditPresentation(
    val reply: String, val action: String, val provider: String, val model: String,
    val durationMs: Int, val retried: Boolean, val processId: Int, val width: Int, val height: Int
) {
    override fun toString() = "ConsentEditPresentation(redacted)"
}

/** Only accepted proof or plain reply escapes; no raw error/auxiliary tools/image URL. */
internal sealed interface ConsentTransportResult {
    class Uploaded(val proof: TrustedRemoteImage) : ConsentTransportResult {
        override fun toString() = "ConsentTransportResult.Uploaded"
    }
    class Edited(val proof: TrustedRemoteImage, val presentation: ConsentEditPresentation) : ConsentTransportResult {
        override fun toString() = "ConsentTransportResult.Edited"
    }
    class Text(val reply: String, val requiresSeparateToolApproval: Boolean) : ConsentTransportResult {
        override fun toString() = "ConsentTransportResult.Text"
    }
    data class Ended(val status: RemoteConsentStatus, val reason: ConsentStopReason,
        val httpStatus: Int? = null) : ConsentTransportResult
    data object Ignored : ConsentTransportResult
}

/**
 * Internal injected transport only: no UserManager or UI wiring here. Production binding
 * must later inject the approved real immutable auth publisher from outside UI, never
 * reconstruct from login prefs or a mutable tokenProvider. No real API calls in the tests.
 *
 * Existing gate owns scope/approval/receipts, this layer owns the one invocation boundary.
 */
internal class RemoteConsentTransport(
    private val gate: RemoteImageConsentGate,
    private val authority: ConsentAuthProvider,
    private val page: ConsentPageProvider,
    private val wire: ConsentWirePort,
    private val offline: () -> Boolean
) {
    private class Bound(
        val auth: ConsentAuthSnapshot,
        val page: ConsentPageSnapshot,
        val scope: RemoteConsentScope,
        val header: String
    ) {
        override fun toString() = "RemoteConsentBound(redacted)"
    }

    suspend fun upload(ticket: RemoteDispatchTicket, preparedJpeg: ByteArray,
        instruction: String): ConsentTransportResult = perform(
        ticket, instruction, RemoteConsentPhase.UPLOAD, ConsentWireRoute.UPLOAD,
        prepare = {
            // Enforce cap before the payload helper makes its private copy. Instruction is
            // revalidated for the same local bundle, but is not part of the upload body.
            if (preparedJpeg.size !in 1..CONSENT_MAX_JPEG_BYTES) null
            else RemoteConsentPayload.upload(ticket,preparedJpeg,instruction)?.let(wire::prepareUpload)
        },
        invoke = wire::upload,
        accept = { value: UploadResult, bound ->
            if (value.url.isBlank() || value.width <= 0 || value.height <= 0 || value.size_bytes <= 0)
                failure(ticket,bound,RemoteFailureKind.UNKNOWN,ConsentStopReason.UNCERTAIN_RESPONSE)
            else when (val result = gate.settleUpload(ticket,bound.scope,ticket.action,value.url)) {
                is RemoteConsentSettlement.EditReady -> ConsentTransportResult.Uploaded(result.proof)
                else -> fromSettlement(result,ConsentStopReason.UNCERTAIN_RESPONSE)
            }
        }
    )

    suspend fun edit(ticket: RemoteDispatchTicket, instruction: String): ConsentTransportResult = perform(
        ticket, instruction, RemoteConsentPhase.EDIT, ConsentWireRoute.EDIT,
        prepare = { RemoteConsentPayload.editRequest(ticket,instruction)?.let(wire::prepareEdit) },
        invoke = wire::edit,
        accept = { value: AgentEditResponse, bound ->
            if (value.output_url.isBlank() || value.width <= 0 || value.height <= 0 ||
                value.process_id <= 0 || value.action !in setOf("grade","enhance","erase","add","recolor")) {
                failure(ticket,bound,RemoteFailureKind.UNKNOWN,ConsentStopReason.UNCERTAIN_RESPONSE)
            } else when (val result = gate.settleEdit(ticket,bound.scope,ticket.action,value.output_url)) {
                is RemoteConsentSettlement.ImageSucceeded -> ConsentTransportResult.Edited(
                    result.proof,ConsentEditPresentation(value.reply,value.action,value.provider,value.model,
                        value.duration_ms,value.retried,value.process_id,value.width,value.height)
                )
                else -> fromSettlement(result,ConsentStopReason.UNCERTAIN_RESPONSE)
            }
        }
    )

    suspend fun textOnly(ticket: RemoteDispatchTicket, message: String): ConsentTransportResult = perform(
        ticket, message, RemoteConsentPhase.TEXT_ONLY, ConsentWireRoute.TEXT,
        prepare = { RemoteConsentPayload.textRequest(ticket,message)?.let(wire::prepareText) },
        invoke = wire::text,
        accept = { value: AiChatResponse, bound ->
            val requiresTool = value.need_client_tool.isNotBlank()
            if (value.reply.isBlank() && !requiresTool)
                failure(ticket,bound,RemoteFailureKind.UNKNOWN,ConsentStopReason.UNCERTAIN_RESPONSE)
            else when (val result = gate.settleText(ticket,bound.scope,ticket.action)) {
                RemoteConsentSettlement.TextSucceeded -> ConsentTransportResult.Text(value.reply,requiresTool)
                else -> fromSettlement(result,ConsentStopReason.UNCERTAIN_RESPONSE)
            }
        }
    )

    /** A captured current ref is valid only while BOTH independent publishers still match. */
    private fun boundTo(ticket: RemoteDispatchTicket): Bound? {
        val auth = authority.current() ?: return null
        val p = page.current() ?: return null
        val scope = RemoteConsentScope(auth.ownerId,p.sessionId,auth.authEpoch,auth.fingerprint,
            p.sourceVersion,p.requestGeneration,p.selectedImagePresent,p.remoteEligible)
        val approvedText = when (val action = ticket.action) {
            is RemoteConsentAction.LocalImageEdit -> action.instructionDigest
            is RemoteConsentAction.ExistingRemoteEdit -> action.instructionDigest
            is RemoteConsentAction.TextOnlySelected -> action.textDigest
        }
        if (scope != ticket.scope || !scope.valid() || p.actionId != ticket.actionId ||
            p.currentTextDigest != approvedText) return null
        val explicit = auth.explicitHeader() ?: return null
        // Immutable reference equality avoids an ABA from a replaced snapshot with equal fields.
        if (authority.current() !== auth || page.current() !== p) return null
        return Bound(auth,p,scope,explicit)
    }

    private fun currentFor(ticket: RemoteDispatchTicket, expected: Bound): Bound? =
        boundTo(ticket)?.takeIf { it.auth === expected.auth && it.page === expected.page }

    private fun canDispatch(ticket: RemoteDispatchTicket, raw: String, expected: Bound): Boolean {
        val now = currentFor(ticket,expected) ?: return false
        if (offline() || !RemoteConsentPayload.matchesApprovedText(ticket,raw)) return false
        return gate.canContinueDispatch(ticket,now.scope,ticket.action)
    }

    // Weak keys, reference identity of RemoteDispatchTicket, process-local only. This stops
    // duplicate preparations (including a second transport instance) from settling the
    // first in-flight phase as a false pre-send failure or invoking it again.
    private companion object {
        val preparations = WeakHashMap<RemoteDispatchTicket,Unit>()
        fun claimPreparation(ticket: RemoteDispatchTicket): Boolean = synchronized(preparations) {
            if (preparations.containsKey(ticket)) false
            else { preparations[ticket] = Unit; true }
        }
        val knownFailureStatus = setOf(400,401,403,404,405,409,413,415,422)
    }

    private suspend fun <P : ConsentPreparedBody,T> perform(
        ticket: RemoteDispatchTicket,
        raw: String,
        phase: RemoteConsentPhase,
        route: ConsentWireRoute,
        prepare: () -> P?,
        invoke: suspend (P, ConsentWireAttempt) -> ConsentWireReply<T>,
        accept: (T, Bound) -> ConsentTransportResult
    ): ConsentTransportResult {
        if (ticket.phase != phase || !claimPreparation(ticket)) return ConsentTransportResult.Ignored
        var started = false
        var expected: Bound? = null
        try {
            val context = currentCoroutineContext()
            val bound = boundTo(ticket) ?: return ConsentTransportResult.Ignored
            expected = bound
            context.ensureActive()
            if (!RemoteConsentPayload.matchesApprovedText(ticket,raw))
                return currentFailure(ticket,bound,RemoteFailureKind.NOT_SENT,ConsentStopReason.INVALID_PAYLOAD)
            val body = prepare()
            if (body == null || body.route != route)
                return currentFailure(ticket,bound,RemoteFailureKind.NOT_SENT,ConsentStopReason.INVALID_PAYLOAD)
            if (offline())
                return currentFailure(ticket,bound,RemoteFailureKind.NOT_SENT,ConsentStopReason.OFFLINE)
            context.ensureActive()
            val now = currentFor(ticket,bound) ?: return ConsentTransportResult.Ignored
            if (!RemoteConsentPayload.matchesApprovedText(ticket,raw))
                return failure(ticket,now,RemoteFailureKind.NOT_SENT,ConsentStopReason.INVALID_PAYLOAD)
            val attempt = ConsentWireAttempt(body,now.header) {
                context.isActive && canDispatch(ticket,raw,bound)
            }
            // Last non-network gate transition. There is no coroutine suspension between
            // winning it and invoking the one prepared wire route. The actual OkHttp
            // application/network/body guards recheck the same ticket and live authority.
            if (!gate.beginDispatch(ticket,now.scope,ticket.action))
                return ConsentTransportResult.Ignored
            started = true
            val reply = invoke(body,attempt)
            context.ensureActive()
            val latest = currentFor(ticket,bound) ?: return ConsentTransportResult.Ignored
            if (!gate.canContinueDispatch(ticket,latest.scope,ticket.action))
                return ConsentTransportResult.Ignored
            return when (reply) {
                ConsentWireReply.Failed ->
                    failure(ticket,latest,RemoteFailureKind.UNKNOWN,ConsentStopReason.CALL_FAILED)
                is ConsentWireReply.Http -> {
                    val value = reply.body
                    if (reply.status in 200..299 && value != null) accept(value,latest)
                    else if (reply.status in knownFailureStatus)
                        failure(ticket,latest,RemoteFailureKind.KNOWN_FAILURE,
                            ConsentStopReason.SERVER_REJECTED,reply.status)
                    else failure(ticket,latest,RemoteFailureKind.UNKNOWN,
                        ConsentStopReason.UNCERTAIN_RESPONSE,reply.status)
                }
            }
        } catch (cancel: CancellationException) {
            // Do not replace coroutine cancellation with a successful/failed UI result.
            expected?.let { try {
                currentFailure(ticket,it,
                    if (started) RemoteFailureKind.UNKNOWN else RemoteFailureKind.NOT_SENT,
                    ConsentStopReason.CANCELLED)
            } catch (_: Exception) { /* Cancellation must still escape. */ } }
            throw cancel
        } catch (_: Exception) {
            val bound = expected ?: return ConsentTransportResult.Ignored
            return try {
                currentFailure(ticket,bound,
                    if (started) RemoteFailureKind.UNKNOWN else RemoteFailureKind.NOT_SENT,
                    if (started) ConsentStopReason.CALL_FAILED else ConsentStopReason.INVALID_PAYLOAD)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                ConsentTransportResult.Ignored
            }
        }
    }

    private fun currentFailure(ticket: RemoteDispatchTicket, expected: Bound,
        kind: RemoteFailureKind, reason: ConsentStopReason): ConsentTransportResult {
        val now = currentFor(ticket,expected) ?: return ConsentTransportResult.Ignored
        return failure(ticket,now,kind,reason)
    }

    private fun failure(ticket: RemoteDispatchTicket, bound: Bound, kind: RemoteFailureKind,
        reason: ConsentStopReason, httpStatus: Int? = null): ConsentTransportResult =
        fromSettlement(gate.settleFailure(ticket,bound.scope,ticket.action,kind),reason,httpStatus)

    private fun fromSettlement(settlement: RemoteConsentSettlement, reason: ConsentStopReason,
        httpStatus: Int? = null): ConsentTransportResult =
        when (settlement) {
            is RemoteConsentSettlement.Terminal -> ConsentTransportResult.Ended(settlement.status,reason,httpStatus)
            else -> ConsentTransportResult.Ignored
        }
}
