package com.example.mpfor200.ui.effects

import com.example.mpfor200.agent.consent.ConsentAuthUiNotice
import com.example.mpfor200.imaging.AlbumSaveProof
import com.example.mpfor200.screens.editor.EditorExportProof
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

private fun localAlbumClock(): () -> Long {
    val origin = System.nanoTime()
    return { (System.nanoTime() - origin) / 1_000_000L }
}

internal enum class LocalAlbumSaveOrigin { GALLERY_EDITOR, GALLERY_STUDIO, CAMERA_STANDARD }

/** Memory-only decoration ticket; not permission to read, write, resave or upload. */
internal class LocalAlbumSaveAttempt internal constructor(
    val origin: LocalAlbumSaveOrigin,
    val notice: ConsentAuthUiNotice,
    internal val albumTicket: SuccessCelebrationTicket,
    internal val albumSource: SuccessCelebrationSource,
    internal val exportTicket: SuccessCelebrationTicket?,
    val selectionNonce: String?
) {
    private val live = AtomicBoolean(true)
    val exportNonce: String? get() = exportTicket?.nonce
    fun isLive(): Boolean = live.get()
    internal fun revoke() { live.set(false) }
    override fun toString() = "LocalAlbumSaveAttempt(redacted)"
}

/**
 * Single real page's visual receipt. Business saves do not depend on this gate.
 * Only a fresh source challenge or a real manual camera capture can begin it.
 * No raw photo path, URI, pixels or credentials are retained. A foreign/stale
 * return cannot settle the next request, even after rapid replacement.
 */
internal class LocalAlbumSaveCelebrationGate(
    private val exportReturns: EditorSuccessCelebrationRegistry = EditorSuccessCelebrations.returns,
    private val clockMs: () -> Long = localAlbumClock()
) {
    private val owner = Any()
    private val sourceOwner = Any()
    private val album = SuccessCelebrationBoundary(clockMs)
    private val lock = Any()
    private class Pending(val attempt: LocalAlbumSaveAttempt) {
        var returnedExport: EditorExportProof? = null
        var readyAt: Long? = null
        var returnAccepted = false
    }
    private var pending: Pending? = null

    private fun cancelLocked() {
        val p = pending ?: return
        pending = null
        p.attempt.revoke()
        p.attempt.exportTicket?.let { exportReturns.cancel(it,owner) }
        album.cancel(p.attempt.albumTicket,owner)
    }

    private fun beginLocked(origin: LocalAlbumSaveOrigin, notice: ConsentAuthUiNotice?,
                            currentSurface: Boolean, foreground: Boolean,
                            mounted: Boolean): LocalAlbumSaveAttempt? {
        cancelLocked()
        if (!currentSurface || !foreground || !mounted || notice == null || notice.terminal)
            return null
        val ticket = album.prepare(owner,notice,setOf(SuccessCelebrationKind.ALBUM_SAVE))
            ?: return null
        val source = album.attachSource(ticket.nonce,sourceOwner,SuccessCelebrationKind.ALBUM_SAVE,notice)
        if (source == null) { album.cancel(ticket,owner); return null }
        val selectionNonce = if (origin == LocalAlbumSaveOrigin.CAMERA_STANDARD) null
            else UUID.randomUUID().toString()
        val exportTicket = selectionNonce?.let { exportReturns.prepare(owner,notice,it) }
        if (selectionNonce != null && exportTicket == null) {
            album.cancel(ticket,owner)
            return null
        }
        return LocalAlbumSaveAttempt(origin,notice,ticket,source,exportTicket,selectionNonce)
            .also { pending = Pending(it) }
    }

    fun beginCamera(notice: ConsentAuthUiNotice?,currentSurface: Boolean,
                    foreground: Boolean,mounted: Boolean): LocalAlbumSaveAttempt? = synchronized(lock) {
        beginLocked(LocalAlbumSaveOrigin.CAMERA_STANDARD,notice,currentSurface,foreground,mounted)
    }

    fun beginGallery(origin: LocalAlbumSaveOrigin,notice: ConsentAuthUiNotice?,currentSurface: Boolean,
                     foreground: Boolean,mounted: Boolean): LocalAlbumSaveAttempt? = synchronized(lock) {
        if (origin == LocalAlbumSaveOrigin.CAMERA_STANDARD) return@synchronized null
        beginLocked(origin,notice,currentSurface,foreground,mounted)
    }

    /**
     * A real result callback can arrive before Activity ON_RESUME. The exact
     * verified export challenge is admitted now; no pulse is possible until the
     * separately verified album write and actual foreground mount.
     */
    fun acceptGalleryReturn(origin: LocalAlbumSaveOrigin,returnedSelectionNonce: String?,
                            returnedExportNonce: String?,resultOk: Boolean,returnedUri: String?,
                            notice: ConsentAuthUiNotice?,currentSurface: Boolean): LocalAlbumSaveAttempt? =
        synchronized(lock) {
            val p = pending ?: return@synchronized null
            val a = p.attempt
            val ticket = a.exportTicket ?: return@synchronized null
            if (a.origin != origin || a.selectionNonce != returnedSelectionNonce ||
                p.returnAccepted || !a.isLive()) return@synchronized null
            if (!currentSurface || notice !== a.notice || !resultOk) {
                cancelLocked(); return@synchronized null
            }
            val export = exportReturns.acceptReturned(ticket,owner,a.notice,returnedSelectionNonce,
                returnedExportNonce,resultOk,true,returnedUri)
            exportReturns.cancel(ticket,owner)
            if (export == null) { cancelLocked(); return@synchronized null }
            p.returnAccepted = true
            p.returnedExport = export
            a
        }

    /** Mark only the actual exact owned-row byte readback, never a URI, toast or refresh. */
    fun recordVerified(attempt: LocalAlbumSaveAttempt,proof: AlbumSaveProof?,
                       notice: ConsentAuthUiNotice?,currentSurface: Boolean): Boolean = synchronized(lock) {
        val p = pending ?: return@synchronized false
        if (p.attempt !== attempt || !attempt.isLive() || p.readyAt != null) return@synchronized false
        if (!currentSurface || notice !== attempt.notice || proof == null ||
            !proof.source.valid() || !proof.mediaUriDigest.matches(Regex("[0-9a-f]{64}"))) {
            cancelLocked(); return@synchronized false
        }
        val expected = p.returnedExport
        if (attempt.origin != LocalAlbumSaveOrigin.CAMERA_STANDARD &&
            (!p.returnAccepted || expected == null || expected.sha256 != proof.source.sha256 ||
                expected.byteCount != proof.source.byteCount || expected.width != proof.source.width ||
                expected.height != proof.source.height)) {
            cancelLocked(); return@synchronized false
        }
        val now = runCatching(clockMs).getOrNull()
        if (now == null || now < 0L) { cancelLocked(); return@synchronized false }
        p.returnedExport = null
        p.readyAt = now
        true
    }

    fun claimMounted(attempt: LocalAlbumSaveAttempt,notice: ConsentAuthUiNotice?,
                     currentSurface: Boolean,foreground: Boolean,mounted: Boolean): SuccessCelebrationPulse? =
        synchronized(lock) {
            val p = pending ?: return@synchronized null
            if (p.attempt !== attempt || !attempt.isLive()) return@synchronized null
            if (!currentSurface || notice !== attempt.notice) { cancelLocked(); return@synchronized null }
            val readyAt = p.readyAt ?: return@synchronized null
            val now = runCatching(clockMs).getOrNull()
            if (now == null || now < readyAt || now - readyAt > 10_000L) {
                cancelLocked(); return@synchronized null
            }
            if (!foreground || !mounted) return@synchronized null
            val pulse = if (album.publishVerified(attempt.albumSource,sourceOwner,
                    SuccessCelebrationFact.ALBUM_OUTPUT_READBACK,attempt.notice,true))
                album.claimMounted(attempt.albumTicket,owner,notice,true,true)
                else null
            cancelLocked()
            pulse
        }

    /** Ordinary backgrounding revokes started/completed saves. Only an exact
     * Gallery source launch awaiting its child result may survive its expected pause. */
    fun onPause() = synchronized(lock) {
        val p = pending ?: return@synchronized
        if (p.attempt.origin == LocalAlbumSaveOrigin.CAMERA_STANDARD || p.returnAccepted)
            cancelLocked()
    }

    fun retainCurrent(notice: ConsentAuthUiNotice?,currentSurface: Boolean) = synchronized(lock) {
        val p = pending ?: return@synchronized
        if (!currentSurface || notice !== p.attempt.notice) cancelLocked()
    }

    fun cancel(attempt: LocalAlbumSaveAttempt?) = synchronized(lock) {
        if (attempt != null && pending?.attempt === attempt) cancelLocked()
    }

    fun clear() = synchronized(lock) { cancelLocked() }
}
