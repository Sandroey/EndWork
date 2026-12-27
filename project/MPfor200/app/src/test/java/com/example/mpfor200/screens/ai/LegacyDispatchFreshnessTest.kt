package com.example.mpfor200.screens.ai

import com.example.mpfor200.screens.localtask.LocalTaskSendRoute
import com.example.mpfor200.screens.localtask.LocalTaskWorkspaceState
import org.junit.Assert.*
import org.junit.Test

class LegacyDispatchFreshnessTest {
    private val legacy = LocalTaskWorkspaceState.Legacy
    private val text = "synthetic request"
    private val noImage = LegacyDispatchSnapshot(AiMode.Chat,5,null,"","")
    private val image = LegacyDispatchSnapshot(AiMode.Task,7,"content://synthetic/image/1","","")
    private fun decision(request: LegacyDispatchRequest, current: LegacyDispatchSnapshot = request.snapshot,
        workspace: LocalTaskWorkspaceState = legacy, authoritative: LocalTaskWorkspaceState = legacy,
        idle: Boolean = true) = decideLegacyDispatch(request,current,workspace,authoritative,idle)

    @Test fun unchangedAuthoritativeLegacyPreservesFrozenRouteAndText() {
        val chat=LegacyDispatchRequest(noImage,LocalTaskSendRoute.Legacy(chat=true),text)
        val task=LegacyDispatchRequest(image,LocalTaskSendRoute.Legacy(chat=false),text)
        val preset=LegacyDispatchRequest(noImage,LocalTaskSendRoute.LegacyPreset(CapturePreset.Night),"夜景")
        var reached=0
        listOf(chat,task,preset).forEach { request ->
            if (decision(request)==LegacyDispatchDecision.DISPATCH) reached++
        }
        assertEquals(3,reached)
        assertEquals(text,chat.text)
        assertEquals(LocalTaskSendRoute.LegacyPreset(CapturePreset.Night),preset.route)
    }

    @Test fun activeOrUnreadableAuthoritativePointerBlocksOldWorkspaceEvenIfSnapshotIsUnchanged() {
        val request=LegacyDispatchRequest(image,LocalTaskSendRoute.Legacy(chat=false),text)
        listOf(
            LocalTaskWorkspaceState.Local(taskId="task_synthetic",usable=true),
            LocalTaskWorkspaceState.Local(usable=true),
            LocalTaskWorkspaceState.Local(usable=false,message="synthetic failure"),
            LocalTaskWorkspaceState.Loading
        ).forEach { state ->
            assertEquals(LegacyDispatchDecision.REFRESH_LOCAL,decision(request,authoritative=state))
            assertEquals(LegacyDispatchDecision.REFRESH_LOCAL,decision(request,current=image.copy(generation=8),authoritative=state))
        }
    }

    @Test fun alreadyChangedWorkspacePreventsRemoteDispatchOrOverwritingItsNewState() {
        val request=LegacyDispatchRequest(noImage,LocalTaskSendRoute.Legacy(chat=true),text)
        listOf(LocalTaskWorkspaceState.Local(usable=false),LocalTaskWorkspaceState.Local(usable=true),
            LocalTaskWorkspaceState.Loading).forEach { state ->
            assertEquals(LegacyDispatchDecision.STALE,decision(request,workspace=state))
            assertEquals(LegacyDispatchDecision.STALE,decision(request,workspace=state,authoritative=LocalTaskWorkspaceState.Local()))
        }
    }

    @Test fun synchronousModeGenerationSourceAndBusyChangesExpireTheFrozenRequest() {
        val request=LegacyDispatchRequest(image,LocalTaskSendRoute.Legacy(chat=false),text)
        listOf(image.copy(mode=AiMode.Chat),image.copy(generation=8),
            image.copy(pickedUri="content://synthetic/image/2"),image.copy(currentUrl="synthetic_result"),
            image.copy(uploadedUrl="synthetic_uploaded")).forEach { changed ->
            assertEquals(LegacyDispatchDecision.STALE,decision(request,current=changed))
        }
        assertEquals(LegacyDispatchDecision.STALE,decision(request,idle=false))
    }

    @Test fun legacyPresetCannotUseASelectedOrPreviouslyUploadedImage() {
        listOf(image,image.copy(pickedUri=null,currentUrl="synthetic_result"),
            image.copy(pickedUri=null,uploadedUrl="synthetic_uploaded")).forEach { selected ->
            val request=LegacyDispatchRequest(selected,LocalTaskSendRoute.LegacyPreset(CapturePreset.Night),text)
            assertEquals(LegacyDispatchDecision.STALE,decision(request))
        }
    }

    @Test fun localRoutesCannotBecomeLegacyPendingRequestsAndDescriptionsAreRedacted() {
        listOf(LocalTaskSendRoute.Clarify("synthetic private"),LocalTaskSendRoute.NotReady).forEach { route ->
            try {
                LegacyDispatchRequest(noImage,route,text)
                fail("local route must not create a legacy pending request")
            } catch (_: IllegalArgumentException) {}
        }
        val request=LegacyDispatchRequest(image,LocalTaskSendRoute.Legacy(chat=false),text)
        assertFalse(request.toString().contains(text))
        assertFalse(request.snapshot.toString().contains("content://"))
    }
}
