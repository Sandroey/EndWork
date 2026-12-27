package com.example.mpfor200.agent.consent

import java.net.URI
import java.util.Locale
import java.util.UUID

private val opaqueId = Regex("[A-Za-z0-9_-]{1,128}")
private val digest = Regex("[0-9a-f]{64}")
internal const val MAX_CONSENT_JPEG_BYTES = 8L * 1024 * 1024

/** In-memory account/page/request identity only. Neither credentials nor private text are logged. */
internal data class RemoteConsentScope(
    val ownerId: Long,
    val sessionId: String,
    val authEpoch: Long,
    val authFingerprint: String,
    val sourceVersion: String,
    val requestGeneration: Long,
    val selectedImagePresent: Boolean,
    val remoteEligible: Boolean
) {
    internal fun valid(): Boolean = ownerId > 0 && opaqueId.matches(sessionId) && authEpoch > 0 &&
        digest.matches(authFingerprint) && opaqueId.matches(sourceVersion) && requestGeneration >= 0 &&
        selectedImagePresent && remoteEligible

    internal fun identity() = RemoteConsentIdentity(ownerId,sessionId,authEpoch,authFingerprint)
    override fun toString() = "RemoteConsentScope(generation=$requestGeneration, eligible=$remoteEligible)"
}

internal data class RemoteConsentIdentity(val ownerId: Long, val sessionId: String,
    val authEpoch: Long, val authFingerprint: String) {
    override fun toString() = "RemoteConsentIdentity(redacted)"
}

/** Descriptor of the exact prepared JPEG bytes, never of a mutable content URI. */
internal data class LocalUploadSnapshot(
    val sourceVersion: String, val snapshotId: String, val sha256: String, val byteCount: Long, val mimeType: String
) {
    internal fun valid() = opaqueId.matches(sourceVersion) && opaqueId.matches(snapshotId) &&
        digest.matches(sha256) && byteCount in 1L..MAX_CONSENT_JPEG_BYTES && mimeType == "image/jpeg"
    override fun toString() = "LocalUploadSnapshot(bytes=$byteCount, mimeType=$mimeType)"
}

/**
 * Only previously accepted, current-session transport results can create a usable proof.
 * Identity (not merely equal fields) is checked against the gate's private proof registry.
 * No raw URI, credential or server reference is stored on disk by this layer.
 */
internal class TrustedRemoteImage internal constructor(
    internal val identity: RemoteConsentIdentity,
    val sourceVersion: String,
    val receiptId: String,
    val originatingActionId: String,
    val issuedBy: RemoteConsentPhase,
    internal val canonicalUrl: String,
    val urlDigest: String,
    internal val uploadedSnapshotDigest: String? = null
) {
    override fun toString() = "TrustedRemoteImage(issuedBy=$issuedBy)"
}

/** Three disjoint explicit choices; the local-image bundle authorizes upload then one edit. */
internal sealed interface RemoteConsentAction {
    data class LocalImageEdit(val snapshot: LocalUploadSnapshot,
        val instructionDigest: String, val engine: String = "jimeng") : RemoteConsentAction {
        override fun toString() = "LocalImageEdit(redacted)"
    }
    data class ExistingRemoteEdit(val proof: TrustedRemoteImage,
        val instructionDigest: String, val engine: String = "jimeng") : RemoteConsentAction {
        override fun toString() = "ExistingRemoteEdit(redacted)"
    }
    data class TextOnlySelected(val textDigest: String) : RemoteConsentAction {
        override fun toString() = "TextOnlySelected(redacted)"
    }
}

internal enum class RemoteConsentPhase { UPLOAD, EDIT, TEXT_ONLY }
internal enum class RemoteConsentState {
    IDLE, PENDING, APPROVED, CLAIMED, DISPATCH_STARTED, EDIT_READY, SETTLED_SUCCESS,
    NOT_SENT, KNOWN_FAILURE, UNKNOWN, REVOKED
}
internal enum class RemoteFailureKind { NOT_SENT, KNOWN_FAILURE, UNKNOWN }

/** mayHaveDispatched is cumulative for the entire bundle, including an accepted upload. */
internal data class RemoteConsentStatus(val state: RemoteConsentState,
    val phase: RemoteConsentPhase?, val mayHaveDispatched: Boolean)

internal class PendingRemoteConsent internal constructor(
    val scope: RemoteConsentScope, val action: RemoteConsentAction, val actionId: String
) {
    override fun toString() = "PendingRemoteConsent(redacted)"
}
internal class RemoteConsentGrant internal constructor(internal val pending: PendingRemoteConsent) {
    val actionId get() = pending.actionId
    override fun toString() = "RemoteConsentGrant(redacted)"
}
internal class RemoteDispatchTicket internal constructor(
    internal val grant: RemoteConsentGrant, val phase: RemoteConsentPhase, val remoteImage: TrustedRemoteImage?
) {
    val action get() = grant.pending.action
    val scope get() = grant.pending.scope
    val actionId get() = grant.actionId
    override fun toString() = "RemoteDispatchTicket(phase=$phase)"
}

internal sealed interface RemoteConsentSettlement {
    /** Same original bundle, not a newly approved edit or a request to auto-retry. */
    data class EditReady(val proof: TrustedRemoteImage) : RemoteConsentSettlement
    data class ImageSucceeded(val proof: TrustedRemoteImage) : RemoteConsentSettlement
    data object TextSucceeded : RemoteConsentSettlement
    data class Terminal(val status: RemoteConsentStatus) : RemoteConsentSettlement
    data object Ignored : RemoteConsentSettlement
}

/**
 * Accept only the configured app backend/public origins and the backend's canonical primary
 * image path. URL strings alone are never proof: this is used only on a matching transport
 * response. Relative references resolve against the approved backend origin.
 */
internal class RemoteImageUrlPolicy(backendOrigin: String, additionalOrigins: Set<String> = emptySet()) {
    private val primary = requireNotNull(configuredOrigin(backendOrigin))
    private val origins = setOf(primary) + additionalOrigins.map { requireNotNull(configuredOrigin(it)) }
    private val mainImagePath = Regex("/static/uploads/[0-9a-f]{32}\\.jpg")

    fun canonicalizeResponseUrl(raw: String): String? {
        if (raw.length !in 1..1024 || raw.any { it.isWhitespace() || it.isISOControl() || it == '\\' })
            return null
        val parsed = try { URI(raw) } catch (_: Exception) { return null }
        val path = parsed.rawPath ?: return null
        if (!mainImagePath.matches(path) || parsed.rawUserInfo != null || parsed.rawQuery != null ||
            parsed.rawFragment != null) return null
        val origin = if (parsed.isAbsolute) originOf(parsed) ?: return null else {
            if (parsed.rawAuthority != null || raw != path) return null
            primary
        }
        if (origin !in origins) return null
        return origin + path
    }

    private fun configuredOrigin(value: String): String? {
        val u = try { URI(value) } catch (_: Exception) { return null }
        if (u.rawPath !in listOf("", "/", null) || u.rawQuery != null || u.rawFragment != null)
            return null
        return originOf(u)
    }

    private fun originOf(u: URI): String? {
        val scheme = u.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme !in setOf("http","https") || u.rawUserInfo != null || u.host == null ||
            u.port < -1 || u.port > 65535 || u.port == 0) return null
        val host = u.host.lowercase(Locale.ROOT)
        val authority = if (':' in host && !host.startsWith("[")) "[$host]" else host
        val standard = (scheme == "http" && u.port == 80) || (scheme == "https" && u.port == 443)
        return "$scheme://$authority" + if (u.port == -1 || standard) "" else ":${u.port}"
    }
}

/**
 * A page-scoped, one-shot consent state machine. It performs no network calls and has no
 * Android or persistent session dependencies. The caller is trusted UI/transport code:
 * approve is a user click, beginDispatch is the last check just before invoking an API,
 * settlement consumes only the matching ticket's actual response.
 */
internal class RemoteImageConsentGate(private val urlPolicy: RemoteImageUrlPolicy) {
    private val lock = Any()
    private var identity: RemoteConsentIdentity? = null
    // Keep only the current accepted image reference for this in-memory source version.
    private var trustedImage: TrustedRemoteImage? = null
    private var active: Active? = null
    private class Active(val pending: PendingRemoteConsent, var phase: RemoteConsentPhase) {
        var state = RemoteConsentState.PENDING
        var grant: RemoteConsentGrant? = null
        var ticket: RemoteDispatchTicket? = null
        var uploaded: TrustedRemoteImage? = null
        var mayHaveDispatched = false
    }

    fun status(): RemoteConsentStatus = synchronized(lock) { statusLocked() }

    /** Create a new pending action, not permission to send anything. */
    fun propose(scope: RemoteConsentScope, action: RemoteConsentAction): PendingRemoteConsent? = synchronized(lock) {
        synchronizeScope(scope)
        if (!scope.valid() || !validAction(scope,action) || active?.state?.terminal() == false)
            return@synchronized null
        if (action is RemoteConsentAction.LocalImageEdit) trustedImage = null
        PendingRemoteConsent(scope,action,newId("consent")).also {
            active = Active(it,when (action) {
                is RemoteConsentAction.LocalImageEdit -> RemoteConsentPhase.UPLOAD
                is RemoteConsentAction.ExistingRemoteEdit -> RemoteConsentPhase.EDIT
                is RemoteConsentAction.TextOnlySelected -> RemoteConsentPhase.TEXT_ONLY
            })
        }
    }

    /** Only an explicit trusted UI confirmation may call this for its exact pending object. */
    fun approve(pending: PendingRemoteConsent, scope: RemoteConsentScope,
        action: RemoteConsentAction): RemoteConsentGrant? = synchronized(lock) {
        val a = active ?: return@synchronized null
        if (a.pending !== pending || !matches(a,scope,action) || a.state != RemoteConsentState.PENDING)
            return@synchronized null
        RemoteConsentGrant(pending).also {
            a.grant = it
            a.state = RemoteConsentState.APPROVED
        }
    }

    /** One claim per permitted phase. Edit in a local bundle requires its accepted upload proof. */
    fun claim(grant: RemoteConsentGrant, phase: RemoteConsentPhase, scope: RemoteConsentScope,
        action: RemoteConsentAction): RemoteDispatchTicket? = synchronized(lock) {
        val a = active ?: return@synchronized null
        if (a.grant !== grant || !matches(a,scope,action) ||
            a.state !in setOf(RemoteConsentState.APPROVED,RemoteConsentState.EDIT_READY) || a.phase != phase)
            return@synchronized null
        val image = if (phase == RemoteConsentPhase.EDIT) editProof(a,scope) ?: return@synchronized null else null
        RemoteDispatchTicket(grant,phase,image).also {
            a.ticket = it
            a.state = RemoteConsentState.CLAIMED
        }
    }

    /** One invocation boundary per claim; after this, never assert that nothing was sent. */
    fun beginDispatch(ticket: RemoteDispatchTicket, scope: RemoteConsentScope,
        action: RemoteConsentAction): Boolean = synchronized(lock) {
        val a = active ?: return@synchronized false
        if (a.ticket !== ticket || !matches(a,scope,action) || a.state != RemoteConsentState.CLAIMED ||
            (ticket.phase == RemoteConsentPhase.EDIT && editProof(a,scope) !== ticket.remoteImage))
            return@synchronized false
        a.state = RemoteConsentState.DISPATCH_STARTED
        a.mayHaveDispatched = true
        true
    }

    /**
     * Non-consuming check for an already started dispatch, immediately before subsequent
     * transport/body-write boundaries. A different ticket must never revoke a newer grant.
     * Callers supply freshly observed scope/action, not the values captured at approval.
     * This cannot retract bytes already sent and must not be used to authorize a replay.
     */
    fun canContinueDispatch(ticket: RemoteDispatchTicket, scope: RemoteConsentScope,
        action: RemoteConsentAction): Boolean = synchronized(lock) {
        val a = active ?: return@synchronized false
        if (a.ticket !== ticket || a.phase != ticket.phase || a.state != RemoteConsentState.DISPATCH_STARTED ||
            !matches(a,scope,action)) return@synchronized false
        ticket.phase != RemoteConsentPhase.EDIT || editProof(a,scope) === ticket.remoteImage
    }

    fun settleUpload(ticket: RemoteDispatchTicket, scope: RemoteConsentScope, action: RemoteConsentAction,
        responseUrl: String): RemoteConsentSettlement = synchronized(lock) {
        val a = acceptedDispatch(ticket,scope,action,RemoteConsentPhase.UPLOAD)
            ?: return@synchronized RemoteConsentSettlement.Ignored
        val bundle = a.pending.action as? RemoteConsentAction.LocalImageEdit
            ?: return@synchronized terminal(a,RemoteConsentState.UNKNOWN)
        val url = urlPolicy.canonicalizeResponseUrl(responseUrl)
            ?: return@synchronized terminal(a,RemoteConsentState.UNKNOWN)
        val proof = makeProof(a,scope.identity(),scope.sourceVersion,RemoteConsentPhase.UPLOAD,url,bundle.snapshot.sha256)
            ?: return@synchronized terminal(a,RemoteConsentState.UNKNOWN)
        trustedImage = proof
        a.uploaded = proof
        a.ticket = null
        a.phase = RemoteConsentPhase.EDIT
        a.state = RemoteConsentState.EDIT_READY
        RemoteConsentSettlement.EditReady(proof)
    }

    fun settleEdit(ticket: RemoteDispatchTicket, scope: RemoteConsentScope, action: RemoteConsentAction,
        responseUrl: String): RemoteConsentSettlement = synchronized(lock) {
        val a = acceptedDispatch(ticket,scope,action,RemoteConsentPhase.EDIT)
            ?: return@synchronized RemoteConsentSettlement.Ignored
        val url = urlPolicy.canonicalizeResponseUrl(responseUrl)
            ?: return@synchronized terminal(a,RemoteConsentState.UNKNOWN)
        val proof = makeProof(a,scope.identity(),newId("source"),RemoteConsentPhase.EDIT,url)
            ?: return@synchronized terminal(a,RemoteConsentState.UNKNOWN)
        trustedImage = proof
        terminal(a,RemoteConsentState.SETTLED_SUCCESS)
        RemoteConsentSettlement.ImageSucceeded(proof)
    }

    fun settleText(ticket: RemoteDispatchTicket, scope: RemoteConsentScope,
        action: RemoteConsentAction): RemoteConsentSettlement = synchronized(lock) {
        val a = acceptedDispatch(ticket,scope,action,RemoteConsentPhase.TEXT_ONLY)
            ?: return@synchronized RemoteConsentSettlement.Ignored
        terminal(a,RemoteConsentState.SETTLED_SUCCESS)
        RemoteConsentSettlement.TextSucceeded
    }

    /** Failed/unknown results terminate this grant; no automatic upload or edit replay. */
    fun settleFailure(ticket: RemoteDispatchTicket, scope: RemoteConsentScope, action: RemoteConsentAction,
        failure: RemoteFailureKind): RemoteConsentSettlement = synchronized(lock) {
        val a = active ?: return@synchronized RemoteConsentSettlement.Ignored
        if (a.ticket !== ticket || !matches(a,scope,action) ||
            a.state !in setOf(RemoteConsentState.CLAIMED,RemoteConsentState.DISPATCH_STARTED))
            return@synchronized RemoteConsentSettlement.Ignored
        val state = if (a.state == RemoteConsentState.CLAIMED) RemoteConsentState.NOT_SENT else when (failure) {
            RemoteFailureKind.KNOWN_FAILURE -> RemoteConsentState.KNOWN_FAILURE
            // Once dispatch began, even a claimed "not sent" outcome does not prove absence.
            RemoteFailureKind.NOT_SENT, RemoteFailureKind.UNKNOWN -> RemoteConsentState.UNKNOWN
        }
        terminal(a,state)
    }

    /**
     * Revoke the pending/active grant. With no current context (cancel, exit, local mode,
     * account reset), drop all image proofs. A prompt-only change may pass the exact current
     * valid context to retain an already trusted photo reference, never its old edit approval.
     */
    fun invalidate(current: RemoteConsentScope? = null): RemoteConsentStatus = synchronized(lock) {
        active?.let(::revoke)
        if (current == null) {
            trustedImage = null
            identity = null
        } else synchronizeScope(current)
        statusLocked()
    }

    /** Only an image already accepted by this gate for this current scope may be reused. */
    fun trustedImageFor(scope: RemoteConsentScope): TrustedRemoteImage? = synchronized(lock) {
        synchronizeScope(scope)
        trustedImage?.takeIf { trustedFor(scope,it) }
    }

    private fun synchronizeScope(scope: RemoteConsentScope) {
        val newIdentity = scope.identity().takeIf { scope.valid() }
        if (newIdentity == null || newIdentity != identity) {
            active?.let(::revoke)
            trustedImage = null
            identity = newIdentity
        }
        if (trustedImage?.sourceVersion != scope.sourceVersion) trustedImage = null
        active?.takeIf { it.pending.scope != scope }?.let(::revoke)
    }

    private fun matches(a: Active, scope: RemoteConsentScope, action: RemoteConsentAction): Boolean {
        synchronizeScope(scope)
        if (a.state.terminal()) return false
        if (!scope.valid() || a.pending.scope != scope || a.pending.action != action || !validAction(scope,action)) {
            revoke(a)
            return false
        }
        return true
    }

    private fun validAction(scope: RemoteConsentScope, action: RemoteConsentAction): Boolean = when (action) {
        is RemoteConsentAction.LocalImageEdit -> action.snapshot.valid() && action.snapshot.sourceVersion == scope.sourceVersion &&
            digest.matches(action.instructionDigest) && action.engine == "jimeng"
        is RemoteConsentAction.ExistingRemoteEdit -> trustedFor(scope,action.proof) &&
            digest.matches(action.instructionDigest) && action.engine == "jimeng"
        is RemoteConsentAction.TextOnlySelected -> digest.matches(action.textDigest)
    }

    private fun trustedFor(scope: RemoteConsentScope, image: TrustedRemoteImage): Boolean =
        scope.valid() && trustedImage === image && image.identity == scope.identity() &&
            image.sourceVersion == scope.sourceVersion

    private fun editProof(a: Active, scope: RemoteConsentScope): TrustedRemoteImage? = when (val action = a.pending.action) {
        is RemoteConsentAction.LocalImageEdit -> a.uploaded?.takeIf { proof ->
            trustedFor(scope,proof) && proof.issuedBy == RemoteConsentPhase.UPLOAD &&
                proof.originatingActionId == a.pending.actionId && proof.uploadedSnapshotDigest == action.snapshot.sha256
        }
        is RemoteConsentAction.ExistingRemoteEdit -> action.proof.takeIf { trustedFor(scope,it) }
        is RemoteConsentAction.TextOnlySelected -> null
    }

    private fun acceptedDispatch(ticket: RemoteDispatchTicket, scope: RemoteConsentScope, action: RemoteConsentAction,
        phase: RemoteConsentPhase): Active? {
        val a = active ?: return null
        // Ignore an old/duplicate ticket without revoking a newer grant or registering a response.
        if (a.ticket !== ticket || !matches(a,scope,action) ||
            a.state != RemoteConsentState.DISPATCH_STARTED || ticket.phase != phase) return null
        return a
    }

    private fun makeProof(a: Active, identity: RemoteConsentIdentity, source: String, phase: RemoteConsentPhase,
        url: String, snapshotDigest: String? = null): TrustedRemoteImage? {
        val urlDigest = RemoteConsentPayload.digestText(url) ?: return null
        return TrustedRemoteImage(identity,source,newId("receipt"),a.pending.actionId,phase,url,
            urlDigest,snapshotDigest)
    }

    private fun revoke(a: Active) {
        if (!a.state.terminal()) {
            a.state = RemoteConsentState.REVOKED
            a.ticket = null
            a.uploaded = null
        }
    }

    private fun terminal(a: Active, state: RemoteConsentState): RemoteConsentSettlement.Terminal {
        a.state = state
        a.ticket = null
        a.uploaded = null
        return RemoteConsentSettlement.Terminal(statusLocked())
    }

    private fun statusLocked(): RemoteConsentStatus = active?.let {
        RemoteConsentStatus(it.state,it.phase.takeUnless { _ -> it.state.terminal() },it.mayHaveDispatched)
    } ?: RemoteConsentStatus(RemoteConsentState.IDLE,null,false)

    private fun RemoteConsentState.terminal() = this in setOf(RemoteConsentState.SETTLED_SUCCESS,
        RemoteConsentState.NOT_SENT,RemoteConsentState.KNOWN_FAILURE,RemoteConsentState.UNKNOWN,RemoteConsentState.REVOKED)

    private fun newId(prefix: String) = "${prefix}_${UUID.randomUUID()}"
}
