package com.example.mpfor200.agent.task

import java.io.ByteArrayInputStream
import org.junit.Assert.*
import org.junit.Test

class LocalGalleryTargetTest {
    private val artifact = TaskImageArtifact("version_a",3,"01".repeat(32),2,2,"image/png")
    private val binding = SaveBinding("owner_a",TaskRef("task_a",1),"version_a","action_a","approval_a")
    private val uri = "content://media/external_primary/images/media/123"
    private val key = LocalGalleryTarget.of(binding,artifact)
    private val own = "com.example.synthetic"
    private fun row() = LocalGalleryRow(123,own,key.displayName,key.relativePath,key.mimeType,1)

    @Test fun onlyCanonicalPrimaryImageRowUriAccepted() {
        assertEquals(123L,LocalGalleryTarget.rowId(uri))
        listOf("content://media/external/images/media/123","content://media/external_primary/video/media/123",
            "content://documents/external_primary/images/media/123","file:///storage/Pictures/123.jpg",
            "$uri?includePending=1","$uri#fragment","$uri/child","content://media/external_primary/images/media/0",
            "content://media/external_primary/images/media/0123","content://media/external_primary/images/media/999999999999999999999")
            .forEach { assertNull(it,LocalGalleryTarget.rowId(it)) }
    }
    @Test fun labelBindsEntireApprovalAndArtifactWithoutRawIds() {
        assertEquals(key,LocalGalleryTarget.of(binding,artifact))
        assertTrue(key.displayName.matches(Regex("ns-local-[0-9a-f]{64}\\.png")))
        assertFalse(key.displayName.contains(binding.ownerId))
        assertFalse(key.displayName.contains(binding.ref.taskId))
        assertNotEquals(key,LocalGalleryTarget.of(binding.copy(actionId="action_b"),artifact))
        assertNotEquals(key,LocalGalleryTarget.of(binding.copy(approvalId="approval_b"),artifact))
        assertNotEquals(key,LocalGalleryTarget.of(binding.copy(ref=binding.ref.copy(revision=2)),artifact))
        assertNotEquals(key,LocalGalleryTarget.of(binding.copy(ownerId="owner_b"),artifact))
        assertNotEquals(key,LocalGalleryTarget.of(binding,artifact.copy(sha256="02".repeat(32))))
    }
    @Test fun rowOwnershipNamePathMimeIdAndPendingMustAllMatch() {
        val r=row()
        assertTrue(key.matches(r,own,uri))
        assertTrue(key.matches(r.copy(pending=0),own,uri))
        listOf(r.copy(id=124),r.copy(ownerPackage=null),r.copy(ownerPackage="other.app"),r.copy(displayName="user_photo.png"),
            r.copy(relativePath="Pictures/Other/"),r.copy(mimeType="image/jpeg"),r.copy(pending=2))
            .forEach { assertFalse(key.matches(it,own,uri)) }
        assertFalse(key.matches(r,own,"content://other/images/123"))
    }
    @Test fun durableClaimAndExactPendingUriAreIndependentAdapterBoundary() {
        val task = PhotoTask("task_a",1,"general_photo",listOf("preserve_colors"),emptyList(),TaskPolicy.local(),listOf("save_gallery"))
        val d=PhotoTaskRecord(binding.ownerId,task)
        val ready=d.confirm(d.scope)
        val shot=ready.startShot(ready.scope,"shot_a","run_a")
        val preview=shot.acceptVersion(shot.scope,binding.versionId,artifact)
        val approved=preview.approveSave(preview.scope,binding.actionId,binding.approvalId)
        assertFalse(LocalGalleryClaimGuard.allows(approved,binding,artifact))
        val claimed=approved.claimSave(approved.scope,binding)
        assertTrue(LocalGalleryClaimGuard.allows(claimed,binding,artifact))
        assertFalse(LocalGalleryClaimGuard.allows(claimed,binding,artifact,uri))
        assertFalse(LocalGalleryClaimGuard.allows(claimed,binding.copy(approvalId="other_approval"),artifact))
        val pending=claimed.attachPendingGallery(claimed.scope,binding,uri)
        assertTrue(LocalGalleryClaimGuard.allows(pending,binding,artifact,uri))
        assertFalse(LocalGalleryClaimGuard.allows(pending,binding,artifact))
        assertFalse(LocalGalleryClaimGuard.allows(pending,binding,artifact,uri.replace("123","124")))
        assertFalse(LocalGalleryClaimGuard.allows(pending,binding,artifact.copy(byteCount=4),uri))
        val saved=pending.finishSave(pending.scope,binding,LocalSaveReceipt(binding,"receipt_a",true,uri))
        assertFalse(LocalGalleryClaimGuard.allows(saved,binding,artifact,uri))
    }
    @Test fun writeBytesMustMatchArtifactDigestNotJustLength() {
        val abc="abc".toByteArray(Charsets.UTF_8)
        val ref=artifact.copy(sha256="ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        assertTrue(LocalGalleryClaimGuard.matchesArtifactBytes(ref,abc))
        assertFalse(LocalGalleryClaimGuard.matchesArtifactBytes(ref,"abd".toByteArray(Charsets.UTF_8)))
        assertFalse(LocalGalleryClaimGuard.matchesArtifactBytes(ref,"ab".toByteArray(Charsets.UTF_8)))
    }
    @Test fun boundedExactReadRejectsShortExtraOrOversizedStream() {
        val bytes=byteArrayOf(1,2,3)
        assertArrayEquals(bytes,readExactGalleryBytes(ByteArrayInputStream(bytes),3))
        assertNull(readExactGalleryBytes(ByteArrayInputStream(bytes),2))
        assertNull(readExactGalleryBytes(ByteArrayInputStream(bytes),4))
        assertNull(readExactGalleryBytes(ByteArrayInputStream(bytes),3,maxBytes=2))
        assertNull(readExactGalleryBytes(ByteArrayInputStream(bytes),0))
    }
}
