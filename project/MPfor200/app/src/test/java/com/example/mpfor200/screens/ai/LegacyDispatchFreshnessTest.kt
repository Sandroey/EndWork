package com.example.mpfor200.screens.ai

import com.example.mpfor200.agent.consent.*
import org.junit.Assert.*
import org.junit.Test

class LegacyDispatchFreshnessTest {
    private val text = "synthetic request"
    private val noImage = LegacyDispatchSnapshot(AiMode.Chat,5,null,"","")
    private val selected = LegacyDispatchSnapshot(AiMode.Task,7,"content://synthetic/image/1","","")
    private fun decision(request: LegacyDispatchRequest,current: LegacyDispatchSnapshot = request.snapshot,
        admission: Boolean = true,idle: Boolean = true) = decideLegacyDispatch(request,current,admission,idle)

    @Test fun unchangedOrdinaryAndExactPresetKeepFrozenTextAndRoute() {
        val chat=LegacyDispatchRequest(noImage,AgentRequestRoute.Legacy(true),text)
        val preset=LegacyDispatchRequest(noImage,AgentRequestRoute.LegacyPreset(CapturePreset.Night),"夜景")
        assertEquals(LegacyDispatchDecision.DISPATCH,decision(chat))
        assertEquals(LegacyDispatchDecision.DISPATCH,decision(preset))
        assertEquals(text,chat.text)
        assertEquals(AgentRequestRoute.LegacyPreset(CapturePreset.Night),preset.route)
    }
    @Test fun selectedOrEditRouteCannotReachOrdinaryEvenWithSameSnapshot() {
        for (image in listOf(selected, noImage.copy(pickedUri="content://synthetic/1"),
            noImage.copy(currentUrl="synthetic"),noImage.copy(uploadedUrl="synthetic"))) {
            assertEquals(LegacyDispatchDecision.STALE,decision(LegacyDispatchRequest(image,AgentRequestRoute.Legacy(true),text)))
            assertEquals(LegacyDispatchDecision.STALE,decision(LegacyDispatchRequest(image,AgentRequestRoute.LegacyPreset(CapturePreset.Night),text)))
        }
        assertEquals(LegacyDispatchDecision.STALE,decision(LegacyDispatchRequest(noImage,AgentRequestRoute.Legacy(false),text)))
    }
    @Test fun changedModeGenerationOrSourceAndUnknownReadinessRejectFrozenAction() {
        val request=LegacyDispatchRequest(noImage,AgentRequestRoute.Legacy(true),text)
        listOf(noImage.copy(mode=AiMode.Task),noImage.copy(generation=6),
            noImage.copy(currentUrl="synthetic"),noImage.copy(uploadedUrl="synthetic"),selected).forEach {
            assertEquals(LegacyDispatchDecision.STALE,decision(request,it))
        }
        assertEquals(LegacyDispatchDecision.STALE,decision(request,idle=false))
        assertEquals(LegacyDispatchDecision.STALE,decision(request,admission=false))
    }
    @Test fun currentU0LeaseCannotBeRevivedByPauseResumeEvenSameNotice() {
        val owner=Any(); val actual=AgentPageNotice(Any(),1)
        val publisher=AgentPageAdmission(owner)
        assertTrue(publisher.resume(owner,actual))
        val lease=requireNotNull(publisher.acquire(owner,actual))
        val request=LegacyDispatchRequest(noImage,AgentRequestRoute.Legacy(true),text)
        assertEquals(LegacyDispatchDecision.DISPATCH,decision(request,admission=publisher.verify(lease,owner,actual)))
        assertTrue(publisher.pause(owner));assertTrue(publisher.resume(owner,actual))
        assertFalse(publisher.verify(lease,owner,actual))
        assertEquals(LegacyDispatchDecision.STALE,decision(request,admission=publisher.verify(lease,owner,actual)))
        val fresh=requireNotNull(publisher.acquire(owner,actual))
        assertNotSame(lease,fresh)
        assertTrue(publisher.verify(fresh,owner,actual))
    }
    @Test fun actualNoticeReplacementAndPickerDisableOrdinaryLeaseWithoutFallback() {
        val owner=Any();val actual=AgentPageNotice(Any(),1)
        val admission=AgentPageAdmission(owner)
        assertTrue(admission.resume(owner,actual))
        val lease=requireNotNull(admission.acquire(owner,actual))
        val request=LegacyDispatchRequest(noImage,AgentRequestRoute.LegacyPreset(CapturePreset.Night),"夜景")
        val pending=requireNotNull(admission.beginPicker(owner,actual,lease,AgentPagePickerRoute.PICKER))
        assertNull(admission.acquire(owner,actual))
        assertEquals(LegacyDispatchDecision.STALE,decision(request,admission=admission.verify(lease,owner,actual)))
        val next=AgentPageNotice(Any(),2)
        assertTrue(admission.observeNotice(owner,next))
        assertFalse(admission.verifyPicker(pending,owner,next))
        assertFalse(admission.verify(lease,owner,next))
    }
    @Test fun disposedOrForeignAdmissionRejectsEvenExactLegacySnapshot() {
        val owner=Any();val notice=AgentPageNotice(Any(),1)
        val admission=AgentPageAdmission(owner)
        assertTrue(admission.resume(owner,notice))
        val lease=requireNotNull(admission.acquire(owner,notice))
        val request=LegacyDispatchRequest(noImage,AgentRequestRoute.Legacy(true),text)
        assertEquals(LegacyDispatchDecision.STALE,decision(request,admission=admission.verify(lease,Any(),notice)))
        assertTrue(admission.close(owner))
        assertEquals(LegacyDispatchDecision.STALE,decision(request,admission=admission.verify(lease,owner,notice)))
    }
}
