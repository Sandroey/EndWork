package com.example.mpfor200.imaging

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CancellationException

class LocalAlbumSaveVerificationTest {
    private val bytes = byteArrayOf(-1,-40,1,2,3,4,-1,-39)
    private val source = albumFingerprint(ByteArrayInputStream(bytes)).let {
        AlbumJpegWitness(it.hash,it.count,4032,3024)
    }
    private fun decode() = AlbumDecodedReadback(4032,3024,504,378,true)
    private fun open() = ByteArrayInputStream(bytes)
    private val validUri = "content://media/external_primary/images/media/42"

    private class FakePort : AlbumMediaPort {
        val item = AlbumMediaRow("content://media/external_primary/images/media/42","IMG_EDIT_test.jpg")
        val actions = mutableListOf<String>()
        var pending = true
        var owner = true
        var mime = true
        var name = true
        var sameRow = true
        var insertNull = false
        var insertThrows = false
        var finalCount = 1
        var deleteCount = 1
        var mutateOnFinalize = false
        var visibleBeforeDelete = false
        var outputMissing = false
        var outputFailure = false
        var outputCloseFailure = false
        var unreadable = false
        var changedPendingRead = false
        var reportedCount: Long? = null
        var stored = byteArrayOf()
        override fun insertPending(): AlbumMediaRow? {
            actions += "insert"
            if (insertThrows) throw IOException("insert")
            return if (insertNull) null else item
        }
        override fun inspect(row: AlbumMediaRow): AlbumRowProof {
            actions += "inspect"
            if (visibleBeforeDelete && actions.count { it == "inspect" } >= 2) pending = false
            return AlbumRowProof(if (sameRow) row else AlbumMediaRow(row.uri), owner,pending,mime,name,
                reportedCount ?: stored.size.toLong())
        }
        override fun openOutput(row: AlbumMediaRow): OutputStream? {
            actions += "output"
            assertSame(item,row)
            if (outputMissing) return null
            return object : ByteArrayOutputStream() {
                override fun write(b: ByteArray,off: Int,len: Int) {
                    if (outputFailure) throw IOException("write")
                    super.write(b,off,len)
                }
                override fun close() {
                    stored = toByteArray()
                    if (outputCloseFailure) throw IOException("close")
                }
            }
        }
        override fun openInput(row: AlbumMediaRow): InputStream? {
            actions += if (pending) "pending-read" else "visible-read"
            if (unreadable) return null
            val actual = if (pending && changedPendingRead) stored + 7.toByte() else stored
            return ByteArrayInputStream(actual)
        }
        override fun finalizePending(row: AlbumMediaRow): Int {
            actions += "finalize"
            assertSame(item,row)
            if (finalCount == 1) pending = false
            if (mutateOnFinalize) stored = stored.copyOf().also { if (it.isNotEmpty()) it[0] = 0 }
            return finalCount
        }
        override fun deletePending(row: AlbumMediaRow): Int {
            actions += "delete"
            assertSame(item,row)
            assertTrue(pending)
            return deleteCount
        }
    }

    @Test fun exactMediaItemsOnly() {
        for (uri in listOf(validUri,"content://media/external/images/media/1",
            "content://media/0123-4567/images/media/9223372036854775807")) assertTrue(isAlbumMediaItem(uri))
        for (uri in listOf("file:///cache/shot.jpg","content://media/external/images/media",
            "content://media/external/images/media/0","content://media/external/images/media/01",
            "content://media/external/images/media/9223372036854775808",
            "content://other/external/images/media/1","content://media/external/images/media/1?x=1",
            "content://media/external/images/media/1#x","content://media/external/images/media/%31",
            "content://media/external/video/media/1","content://media/external/images/media/1/2")) {
            assertFalse(uri,isAlbumMediaItem(uri))
        }
    }

    @Test fun strictReturnedPathOnlyFromCurrentKnownKinds() {
        val root = "/data/user/0/example/cache"
        assertEquals("$root/edit_7.jpg",exactAlbumReturnedPath("file://$root/edit_7.jpg",root,AlbumReturnedSourceKind.EDITOR))
        assertEquals("$root/edit_8.jpg",exactAlbumReturnedPath("$root/edit_8.jpg",root,AlbumReturnedSourceKind.STUDIO))
        assertEquals("$root/studio_12.jpg",exactAlbumReturnedPath("$root/studio_12.jpg",root,AlbumReturnedSourceKind.STUDIO))
        for (bad in listOf("$root/../edit_7.jpg","$root/sub/edit_7.jpg","$root/studio_1.jpg?x=1",
            "$root/edit_12345678901234567890.jpg","$root/edit_7.png","file://$root/edit_7.jpg",
            "content://media/external/images/media/7","/elsewhere/edit_8.jpg")) {
            assertNull(bad,exactAlbumReturnedPath(bad,root,AlbumReturnedSourceKind.STUDIO))
        }
        assertNull(exactAlbumReturnedPath("$root/edit_7.jpg",root,AlbumReturnedSourceKind.EDITOR))
    }

    @Test fun exactByteCapAndCopyNoExtraBytes() {
        val copy = ByteArrayOutputStream()
        val fingerprint = albumFingerprint(open(),bytes.size.toLong(),copy = copy)
        assertEquals(source.sha256,fingerprint.hash)
        assertEquals(bytes.size.toLong(),fingerprint.count)
        assertArrayEquals(bytes,copy.toByteArray())
        val overflow = ByteArrayOutputStream()
        try {
            albumFingerprint(ByteArrayInputStream(bytes + 9.toByte()),bytes.size.toLong(),copy = overflow)
            fail("overflow accepted")
        } catch (_: IOException) { assertTrue(overflow.size() <= bytes.size) }
    }

    @Test fun zeroProgressAndRevocationAbortRead() {
        val zero = object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray,off: Int,len: Int) = 0
        }
        try { albumFingerprint(zero); fail("zero accepted") } catch (_: IOException) {}
        val output = ByteArrayOutputStream()
        var checks = 0
        try { albumFingerprint(open(),current = { ++checks == 1 },copy = output); fail("stale") }
        catch (_: IOException) { assertEquals(0,output.size()) }
    }

    @Test fun witnessRequiresStableBytesRealSampleAndMatchingDimensions() {
        assertEquals(source,verifiedAlbumWitness(::open,::decode,4032,3024))
        assertNull(verifiedAlbumWitness(::open,::decode,4032,3023))
        assertNull(verifiedAlbumWitness(::open,::decode,4032,null))
        var opens = 0
        assertNull(verifiedAlbumWitness({ if (++opens == 1) open() else ByteArrayInputStream(bytes + 8.toByte()) },::decode))
        assertEquals(2,opens)
        assertNull(verifiedAlbumWitness(::open,{ null }))
        assertNull(verifiedAlbumWitness(::open,{ decode().copy(sampleWidth = 513) }))
        assertNull(verifiedAlbumWitness(::open,{ decode().copy(jpeg = false) }))
        assertNull(verifiedAlbumWitness(::open,{ decode().copy(width = 16384,height = 16384) }))
        assertTrue(albumDimensions(8000,8000))
        assertFalse(albumDimensions(8000,8001))
    }

    @Test fun refusedWitnessDoesNotOpenOrDecode() {
        var ports = 0
        assertNull(verifiedAlbumWitness({ ports++; open() },{ ports++; decode() },current = { false }))
        assertEquals(0,ports)
    }

    @Test fun saveExactlyOneNewRowWithPendingAndVisibleByteProof() {
        val port = FakePort()
        val outcome = AlbumSaveTransaction(port).write(source,::open){true} as AlbumSaveOutcome.Verified
        assertEquals(source,outcome.proof.source)
        assertEquals(64,outcome.proof.mediaUriDigest.length)
        assertFalse(outcome.proof.toString().contains(validUri))
        assertArrayEquals(bytes,port.stored)
        assertEquals(listOf("insert","inspect","output","inspect","pending-read","finalize",
            "inspect","visible-read","inspect"),port.actions)
    }

    @Test fun unsupportedCurrentAndInvalidWitnessMakeNoProviderCalls() {
        for (witness in listOf(source.copy(width = 0),source.copy(sha256 = "bad"),source.copy(byteCount = 0))) {
            val port = FakePort()
            assertSame(AlbumSaveOutcome.NotSaved,AlbumSaveTransaction(port).write(witness,::open){true})
            assertTrue(port.actions.isEmpty())
        }
        val port = FakePort()
        assertSame(AlbumSaveOutcome.NotSaved,AlbumSaveTransaction(port).write(source,::open){false})
        assertTrue(port.actions.isEmpty())
    }

    @Test fun insertUnknownNeverRetryOrGuessDelete() {
        for (port in listOf(FakePort().apply { insertNull = true },FakePort().apply { insertThrows = true })) {
            assertSame(AlbumSaveOutcome.Unknown,AlbumSaveTransaction(port).write(source,::open){true})
            assertEquals(listOf("insert"),port.actions)
        }
    }

    @Test fun ownerMimeNameAndRowIdentityMustBeProvenBeforeWrite() {
        for (port in listOf(FakePort().apply { owner = false },FakePort().apply { mime = false },
            FakePort().apply { name = false },FakePort().apply { sameRow = false },
            FakePort().apply { pending = false })) {
            assertSame(AlbumSaveOutcome.Unknown,AlbumSaveTransaction(port).write(source,::open){true})
            assertEquals(listOf("insert","inspect"),port.actions)
        }
    }

    @Test fun writeFailureOrStaleBytesRollbackOnlyExactPending() {
        for (port in listOf(FakePort().apply { outputMissing = true },FakePort().apply { outputFailure = true },
            FakePort().apply { outputCloseFailure = true },FakePort().apply { changedPendingRead = true },
            FakePort().apply { unreadable = true },FakePort().apply { reportedCount = 1L })) {
            assertSame(AlbumSaveOutcome.NotSaved,AlbumSaveTransaction(port).write(source,::open){true})
            assertEquals(1,port.actions.count { it == "delete" })
            assertFalse(port.actions.contains("finalize"))
        }
        val changed = FakePort()
        assertSame(AlbumSaveOutcome.NotSaved,AlbumSaveTransaction(changed).write(source,
            { ByteArrayInputStream(bytes.copyOf().also { it[2] = 99 }) }){true})
        assertEquals(1,changed.actions.count { it == "delete" })
        assertFalse(changed.actions.contains("finalize"))
    }

    @Test fun failedRollbackNeverClaimsNotSavedAndNeverDeletesVisibleRow() {
        val failed = FakePort().apply { outputMissing = true; deleteCount = 0 }
        assertSame(AlbumSaveOutcome.Unknown,AlbumSaveTransaction(failed).write(source,::open){true})
        assertEquals(1,failed.actions.count { it == "delete" })
        val visible = FakePort().apply { outputMissing = true; visibleBeforeDelete = true }
        assertSame(AlbumSaveOutcome.Unknown,AlbumSaveTransaction(visible).write(source,::open){true})
        assertFalse(visible.actions.contains("delete"))
    }

    @Test fun ambiguousFinalizeAndChangedVisibleBytesDoNotDeleteOrRepeat() {
        for (port in listOf(FakePort().apply { finalCount = 0 },FakePort().apply { finalCount = 2 },
            FakePort().apply { mutateOnFinalize = true })) {
            assertSame(AlbumSaveOutcome.Unknown,AlbumSaveTransaction(port).write(source,::open){true})
            assertEquals(1,port.actions.count { it == "finalize" })
            assertEquals(1,port.actions.count { it == "insert" })
            assertFalse(port.actions.contains("delete"))
        }
    }

    @Test fun revocationImmediatelyAfterFinalizeIsUnknownNoVisibleRetry() {
        val port = FakePort()
        assertSame(AlbumSaveOutcome.Unknown,AlbumSaveTransaction(port).write(source,::open){
            !port.actions.contains("finalize")
        })
        assertEquals(1,port.actions.count { it == "finalize" })
        assertFalse(port.actions.contains("visible-read"))
        assertFalse(port.actions.contains("delete"))
    }

    @Test fun visibleCameraProofIsReadOnlyAndNeverBorrowsAnotherRow() {
        val port = FakePort().apply { pending = false; stored = bytes }
        val proof = verifyVisibleAlbum(port,port.item,source){true}
        assertNotNull(proof)
        assertEquals(source,proof!!.source)
        assertEquals(listOf("inspect","visible-read","inspect"),port.actions)
        for (bad in listOf(FakePort().apply { stored = bytes },FakePort().apply {
            pending = false; stored = bytes; owner = false },FakePort().apply {
            pending = false; stored = bytes; sameRow = false },FakePort().apply {
            pending = false; stored = bytes; reportedCount = null; unreadable = true },FakePort().apply {
            pending = false; stored = bytes.copyOf().also { it[2] = 5 } })) {
            assertNull(verifyVisibleAlbum(bad,bad.item,source){true})
            assertTrue(bad.actions.none { it in listOf("insert","output","finalize","delete") })
        }
    }

    @Test fun cameraProofRejectedBeforeProviderWhenStaleOrInvalidUri() {
        val port = FakePort()
        assertNull(verifyVisibleAlbum(port,port.item,source){false})
        assertNull(verifyVisibleAlbum(port,AlbumMediaRow("content://media/external/images/media"),source){true})
        assertTrue(port.actions.isEmpty())
    }

    @Test fun cameraScopeRevokedDuringReadCannotCompleteReceipt() {
        val port = FakePort().apply { pending = false; stored = bytes }
        assertNull(verifyVisibleAlbum(port,port.item,source){ !port.actions.contains("visible-read") })
        assertTrue(port.actions.contains("visible-read"))
        assertFalse(port.actions.contains("delete"))
    }

    @Test fun cancellationRethrownAndOnlyExactPendingCleanupAttempted() {
        val port = FakePort()
        try {
            AlbumSaveTransaction(port).write(source,{throw CancellationException("synthetic")}){true}
            fail("cancel swallowed")
        } catch (_: CancellationException) {
            assertEquals(1,port.actions.count { it == "delete" })
            assertFalse(port.actions.contains("finalize"))
        }
    }
}
