package com.example.mpfor200.agent.orchestration

import com.example.mpfor200.agent.photography.*
import org.junit.Assert.*
import org.junit.Test

class AgentToolContractTest {
    private val conversation=Any(); private val page=Any(); private val notice=Any()
    private val continuity=Any(); private val presentation=Any(); private val request=Any()
    private fun scope(ordinal:Long=3,conversation:Any=this.conversation,page:Any=this.page,
        notice:Any=this.notice,continuity:Any=this.continuity,presentation:Any=this.presentation,
        request:Any=this.request) = MainAgentScope(conversation,page,notice,continuity,presentation,ordinal,request)
    private fun context(scope:MainAgentScope=scope(),inventory:AgentToolInventory,
        source:MainAgentSource=MainAgentSource.KNOWN_NONE,foreground:Boolean=true,
        surface:MainAgentSurface=MainAgentSurface.ASSISTANT,chat:Boolean=true) =
        MainIntentContext(scope,foreground,surface,source,chat,inventory)
    private fun recipe() = (AgentCameraRecipePlanner.inferLocal("拍照，喜欢尼康风格",
        AgentCameraContext(true)) as AgentCameraProposal.Proposed).recipe
    private fun inventory(open:Boolean=false) = AgentToolInventory(
        if (open) setOf(AgentToolId.CAMERA_RECIPE,AgentToolId.CAMERA_OPEN) else setOf(AgentToolId.CAMERA_RECIPE))

    @Test fun exactRegisteredStableIdsAndVersionOnly() {
        val ids=AgentToolId.entries
        assertEquals(ids.size,ids.map { it.wireId }.distinct().size)
        for (id in ids) {
            val spec=AgentToolContract.spec(id)
            assertSame(spec,AgentToolContract.exactSpec(id.wireId,1))
            assertNull(AgentToolContract.exactSpec(id.wireId,0))
            assertNull(AgentToolContract.exactSpec(id.wireId,2))
        }
        for (id in listOf("camera.recipe ","CAMERA.RECIPE","https://example.invalid","camera.launch_shell","")) {
            assertNull(AgentToolContract.exactSpec(id,1))
        }
    }
    @Test fun noImplicitAvailabilityAndInventorySnapshotsAreDefensive() {
        val none=AgentToolInventory()
        AgentToolId.entries.forEach { assertFalse(none.has(it)); assertNull(none.installedSpec(it.wireId,1)) }
        val input=mutableSetOf(AgentToolId.CAMERA_RECIPE)
        val actual=AgentToolInventory(input)
        input.clear();input.add(AgentToolId.CAMERA_OPEN)
        assertTrue(actual.has(AgentToolId.CAMERA_RECIPE))
        assertFalse(actual.has(AgentToolId.CAMERA_OPEN))
        assertNull(actual.installedSpec("camera.open",1))
    }
    @Test fun explicitExternalEffectsRemainSeparateNotGenericApproval() {
        val requirements=mapOf(
            AgentToolId.CAMERA_RECIPE to AgentInvocation.PROPOSAL_ONLY,
            AgentToolId.CAMERA_OPEN to AgentInvocation.EXACT_USER_CLICK,
            AgentToolId.APP_THEME to AgentInvocation.CURRENT_LOCAL_ACTION,
            AgentToolId.DISCOVER_QUERY to AgentInvocation.SEPARATE_PUBLIC_QUERY_APPROVAL,
            AgentToolId.SELECTED_TEXT to AgentInvocation.EXISTING_Q_TEXT_CONFIRMATION,
            AgentToolId.CLOUD_REFINE to AgentInvocation.EXISTING_Q_IMAGE_CONFIRMATION,
            AgentToolId.CAMERA_SAVE to AgentInvocation.USER_SHUTTER_ONLY,
            AgentToolId.PUBLISH_FORM to AgentInvocation.EXPLICIT_PUBLISH_FORM)
        requirements.forEach { (tool,mode) -> assertEquals(mode,AgentToolContract.spec(tool).invocation) }
        assertEquals(AgentToolEffect.PAID_IMAGE,AgentToolContract.spec(AgentToolId.CLOUD_REFINE).effect)
        assertEquals(AgentToolEffect.PUBLISH,AgentToolContract.spec(AgentToolId.PUBLISH_FORM).effect)
    }
    @Test fun candidateSchemaAndWorkerTypeCannotSupplyInstallationOrAnAction() {
        val hint=AgentCameraHint(true,recipe().preferences)
        val good=AgentModelToolCandidate(1,"camera.recipe",hint)
        assertSame(hint,AgentToolContract.cameraHint(good,inventory()))
        assertNull(AgentToolContract.cameraHint(good,AgentToolInventory()))
        for (c in listOf(AgentModelToolCandidate(2,"camera.recipe",hint),
            AgentModelToolCandidate(1,"camera.open",hint),AgentModelToolCandidate(1,"image.cloud_refine",hint),
            AgentModelToolCandidate(1,"https://example.invalid",hint),AgentModelToolCandidate(1,"camera.recipe",null),
            AgentModelToolCandidate(1,"camera.recipe",AgentCameraHint(false,hint.preferences)))) {
            assertNull(AgentToolContract.cameraHint(c,inventory(true)))
        }
    }
    @Test fun recipeProposalOnlyCannotClaimCameraOpenBeforeActualHandlerInstalled() {
        val actual=inventory()
        val r=recipe();val proposal=requireNotNull(AgentToolContract.cameraProposal(scope(),actual,r))
        assertSame(r,proposal.recipe)
        assertTrue(proposal.matchesCurrent(context(inventory=actual)))
        assertFalse(proposal.handoffAvailable)
        assertFalse(proposal.canOfferHandoff(context(inventory=actual)))
        val installed=inventory(true)
        assertFalse(proposal.canOfferHandoff(context(inventory=installed)))
        val current=requireNotNull(AgentToolContract.cameraProposal(scope(),installed,r))
        assertTrue(current.canOfferHandoff(context(inventory=installed)))
    }
    @Test fun absentRecipeWorkerOrInvalidScopeCannotMintASuggestion() {
        assertNull(AgentToolContract.cameraProposal(scope(),AgentToolInventory(),recipe()))
        assertNull(AgentToolContract.cameraProposal(scope(0),inventory(true),recipe()))
        assertNull(AgentToolContract.cameraProposal(scope(Long.MAX_VALUE),inventory(true),recipe()))
        assertNull(AgentToolContract.cameraProposal(scope(),AgentToolInventory(setOf(AgentToolId.CAMERA_OPEN)),recipe()))
    }
    @Test fun currentProposalCannotBeReusedAfterAnyRequestOrUiFenceChange() {
        val actual=inventory(true)
        val card=requireNotNull(AgentToolContract.cameraProposal(scope(),actual,recipe()))
        assertTrue(card.canOfferHandoff(context(inventory=actual)))
        for (stale in listOf(scope(4),scope(conversation=Any()),scope(page=Any()),scope(notice=Any()),
            scope(continuity=Any()),scope(presentation=Any()),scope(request=Any()))) {
            assertFalse(card.matchesCurrent(context(stale,actual)))
        }
        assertFalse(card.canOfferHandoff(context(inventory=inventory(true))))
    }
    @Test fun selectedUnknownPausedOtherRouteAndEditModeCannotOfferOldCard() {
        val actual=inventory(true);val card=requireNotNull(AgentToolContract.cameraProposal(scope(),actual,recipe()))
        for (c in listOf(context(inventory=actual,source=MainAgentSource.SELECTED),
            context(inventory=actual,source=MainAgentSource.UNKNOWN),context(inventory=actual,foreground=false),
            context(inventory=actual,surface=MainAgentSurface.OTHER),context(inventory=actual,chat=false))) {
            assertFalse(card.canOfferHandoff(c))
        }
    }
    @Test fun consecutiveNewPresentationMayCarryOnlyTheSameRealContinuityBoundary() {
        val before=scope()
        assertTrue(scope(4,presentation=Any(),request=Any()).immediatelyFollows(before))
        for (stale in listOf(scope(5,request=Any()),scope(4),scope(4,notice=Any(),request=Any()),
            scope(4,page=Any(),request=Any()),scope(4,continuity=Any(),request=Any()),
            scope(4,conversation=Any(),request=Any()))) assertFalse(stale.immediatelyFollows(before))
        assertFalse(scope(1,request=Any()).immediatelyFollows(scope(Long.MAX_VALUE-1)))
    }
    @Test fun proposalAndModelObjectsDoNotLogUserContentOrOpaqueRefs() {
        val inv=inventory(true);val card=requireNotNull(AgentToolContract.cameraProposal(scope(),inv,recipe()))
        assertFalse(card.toString().contains("NIKON"))
        assertFalse(scope().toString().contains(request.toString()))
        assertFalse(AgentModelToolCandidate(1,"private-label",null).toString().contains("private-label"))
    }
}
