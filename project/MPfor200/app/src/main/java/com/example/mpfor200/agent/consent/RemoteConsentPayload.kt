package com.example.mpfor200.agent.consent

import com.example.mpfor200.server.AgentEditRequest
import com.example.mpfor200.server.AiChatRequest
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Stable private copy of the exact JPEG snapshot the user approved. Not a reusable URI. */
internal class VerifiedUploadPayload internal constructor(
    bytes: ByteArray, val sha256: String, val mimeType: String
) {
    private val snapshot = bytes.clone()
    val byteCount get() = snapshot.size
    fun bytesForUpload(): ByteArray = snapshot.clone()
    override fun toString() = "VerifiedUploadPayload(bytes=$byteCount, mimeType=$mimeType)"
}

/**
 * Pure payload assembly for the three new consent-only routes. The caller must still win
 * the ticket's beginDispatch check immediately before invoking the corresponding API.
 * These builders do not authorize, invoke, retry or fall back to any network request.
 */
internal object RemoteConsentPayload {
    private const val MAX_TEXT_UTF16 = 8000
    private const val MAX_EDIT_CODE_POINTS = 1000

    fun digestBytes(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }

    /**
     * Exact UTF-8 identity, including supplementary Unicode. Java's default UTF-8 conversion
     * silently maps isolated UTF-16 surrogates to '?', so it cannot bind an approved string.
     * Invalid input returns null: the caller must block preparation/approval/dispatch rather
     * than substituting bytes or recovering an earlier digest.
     */
    fun digestText(text: String): String? {
        val encoded = try {
            Charsets.UTF_8.newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(text))
        } catch (_: CharacterCodingException) {
            return null
        }
        return digestBytes(ByteArray(encoded.remaining()).also { encoded.get(it) })
    }

    /**
     * Validate the current complete user message before deriving an approved action digest
     * or preparing any paid/image phase. UPLOAD binds the same edit instruction as EDIT,
     * but it never sends that instruction. Limits are checked before allocating UTF-8 bytes.
     */
    fun approvedTextDigest(raw: String, phase: RemoteConsentPhase): String? {
        val maxUtf16 = if (phase == RemoteConsentPhase.TEXT_ONLY) MAX_TEXT_UTF16
            else MAX_EDIT_CODE_POINTS * 2
        if (raw.length !in 1..maxUtf16 || raw.isBlank() || '\u0000' in raw) return null
        if (phase != RemoteConsentPhase.TEXT_ONLY && raw.codePointCount(0,raw.length) > MAX_EDIT_CODE_POINTS)
            return null
        return digestText(raw)
    }

    /** The current exact text must be checked even for the image-only upload phase. */
    fun matchesApprovedText(ticket: RemoteDispatchTicket, raw: String): Boolean {
        val approved = when (val action = ticket.action) {
            is RemoteConsentAction.LocalImageEdit -> {
                if (ticket.phase !in setOf(RemoteConsentPhase.UPLOAD, RemoteConsentPhase.EDIT)) return false
                action.instructionDigest
            }
            is RemoteConsentAction.ExistingRemoteEdit -> {
                if (ticket.phase != RemoteConsentPhase.EDIT) return false
                action.instructionDigest
            }
            is RemoteConsentAction.TextOnlySelected -> {
                if (ticket.phase != RemoteConsentPhase.TEXT_ONLY) return false
                action.textDigest
            }
        }
        return approvedTextDigest(raw,ticket.phase) == approved
    }

    fun upload(ticket: RemoteDispatchTicket, preparedJpeg: ByteArray, instruction: String): VerifiedUploadPayload? {
        val action = ticket.action as? RemoteConsentAction.LocalImageEdit ?: return null
        val meta = action.snapshot
        if (ticket.phase != RemoteConsentPhase.UPLOAD || ticket.remoteImage != null ||
            !ticket.scope.valid() || !meta.valid() || meta.sourceVersion != ticket.scope.sourceVersion ||
            action.engine != "jimeng" || !matchesApprovedText(ticket,instruction) ||
            preparedJpeg.size.toLong() != meta.byteCount) return null
        // Freeze before checking the digest. A subsequent change to a mutable original buffer
        // cannot change what will be uploaded. This is not a full image-decoder validation.
        val stable = preparedJpeg.clone()
        if (!jpegSignature(stable) || digestBytes(stable) != meta.sha256) return null
        return VerifiedUploadPayload(stable,meta.sha256,meta.mimeType)
    }

    fun editRequest(ticket: RemoteDispatchTicket, instruction: String): AgentEditRequest? {
        if (ticket.phase != RemoteConsentPhase.EDIT || !ticket.scope.valid()) return null
        val image = ticket.remoteImage ?: return null
        if (image.identity != ticket.scope.identity() || image.sourceVersion != ticket.scope.sourceVersion ||
            digestText(image.canonicalUrl) != image.urlDigest) return null
        val engine = when (val action = ticket.action) {
            is RemoteConsentAction.LocalImageEdit -> {
                if (image.originatingActionId != ticket.actionId || image.issuedBy != RemoteConsentPhase.UPLOAD ||
                    image.uploadedSnapshotDigest != action.snapshot.sha256) return null
                action.engine
            }
            is RemoteConsentAction.ExistingRemoteEdit -> {
                if (image !== action.proof) return null
                action.engine
            }
            is RemoteConsentAction.TextOnlySelected -> return null
        }
        if (engine != "jimeng" || !matchesApprovedText(ticket,instruction)) return null
        return AgentEditRequest(image_url=image.canonicalUrl,instruction=instruction,model="auto",engine=engine)
    }

    /** Explicitly empty every auxiliary field, not just image_url; never use ordinary history. */
    fun textRequest(ticket: RemoteDispatchTicket, message: String): AiChatRequest? {
        if (ticket.action !is RemoteConsentAction.TextOnlySelected) return null
        if (ticket.phase != RemoteConsentPhase.TEXT_ONLY || ticket.remoteImage != null || !ticket.scope.valid() ||
            !matchesApprovedText(ticket,message)) return null
        return AiChatRequest(message=message,image_url="",image_stats=null,history=emptyList(),
            context_summary="",latitude=null,longitude=null,location_name="",local_date="",
            location_attempted=false,location_error="")
    }

    /** Basic format marker only; the real snapshot preparation performs the JPEG encoding. */
    private fun jpegSignature(bytes: ByteArray): Boolean = bytes.size >= 4 &&
        (bytes[0].toInt() and 255) == 0xff && (bytes[1].toInt() and 255) == 0xd8 &&
        (bytes[bytes.size-2].toInt() and 255) == 0xff && (bytes.last().toInt() and 255) == 0xd9
}
