package com.example.mpfor200.agent.task

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AndroidLocalTaskStoreProviderTest {
    @get:Rule val folder = TemporaryFolder()
    private fun found(access: LocalTaskStoreAccess) = access as LocalTaskStoreAccess.Found

    @Test fun stableOwnerAcrossProviderOpensAndRecordRestore() {
        val root = folder.newFolder()
        val first = found(AndroidLocalTaskStoreProvider.open(root))
        val t = PhotoTask("task_1",1,"general_photo",listOf("preserve_colors"),emptyList(),TaskPolicy.local(),listOf("save_gallery"))
        assertTrue(first.store.createDraft(t,"synthetic marker") is TaskStoreResult.Found)
        val reopened = found(AndroidLocalTaskStoreProvider.open(root))
        assertEquals(first.ownerId,reopened.ownerId)
        assertEquals(first.artifactRoot,reopened.artifactRoot)
        assertTrue(reopened.store.resolve(t.taskId) is TaskStoreResult.Found)
        assertFalse(reopened.ownerId.contains("synthetic"))
    }
    @Test fun ownerMissingWithExistingDataFailsClosed() {
        val root = folder.newFolder()
        val first = found(AndroidLocalTaskStoreProvider.open(root))
        val t = PhotoTask("task_1",1,"general_photo",listOf("preserve_colors"),emptyList(),TaskPolicy.local(),emptyList())
        assertTrue(first.store.createDraft(t,"synthetic marker") is TaskStoreResult.Found)
        assertTrue(File(root,"owner.id").delete())
        assertTrue(AndroidLocalTaskStoreProvider.open(root) is LocalTaskStoreAccess.Rejected)
        assertFalse(File(root,"owner.id").exists())
    }
    @Test fun corruptOwnerIsNeverReplaced() {
        val root = folder.newFolder()
        found(AndroidLocalTaskStoreProvider.open(root))
        val owner = File(root,"owner.id")
        owner.writeText("not-an-owner")
        assertTrue(AndroidLocalTaskStoreProvider.open(root) is LocalTaskStoreAccess.Rejected)
        assertEquals("not-an-owner",owner.readText())
    }
}
