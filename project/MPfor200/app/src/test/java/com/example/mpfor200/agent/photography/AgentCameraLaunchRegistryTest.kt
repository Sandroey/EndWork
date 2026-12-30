package com.example.mpfor200.agent.photography

import com.example.mpfor200.agent.consent.AgentPageAdmission
import com.example.mpfor200.agent.consent.AgentPageAdmissionLease
import com.example.mpfor200.agent.consent.AgentPageNotice
import com.example.mpfor200.agent.orchestration.*
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Test

class AgentCameraLaunchRegistryTest {
    private class Action(val proposal: MainCameraProposal, val context: MainIntentContext)

    private class Fixture {
        var time = 0L
        var clockFailure = false
        val registry = AgentCameraLaunchRegistry { if (clockFailure) error("synthetic clock") else time }
        val page = Any()
        val conversation = Any()
        val noticeReference = Any()
        val notice = AgentPageNotice(noticeReference,3L)
        val boundary = Any()
        val admission = AgentPageAdmission(page)
        val inventory = AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE,AgentToolId.CAMERA_OPEN))
        var lease: AgentPageAdmissionLease
        private var ordinal = 0L

        init {
            assertTrue(admission.resume(page,notice))
            lease = requireNotNull(admission.acquire(page,notice))
        }

        fun action(raw: String = "想去南京拍照，喜欢尼康风格", installed: AgentToolInventory = inventory,
            requestIdentity: Any = Any()): Action {
            val context = MainIntentContext(
                MainAgentScope(conversation,page,noticeReference,boundary,Any(),++ordinal,requestIdentity),
                true,MainAgentSurface.ASSISTANT,MainAgentSource.KNOWN_NONE,true,installed
            )
            val result = MainAgentIntent.plan(raw,context).decision as MainIntentDecision.CameraSuggested
            return Action(result.proposal,context)
        }

        fun prepare(a: Action): AgentCameraLaunchTicket = requireNotNull(registry.prepareClick(
            a.proposal,a.proposal,a.context,admission,lease,notice))

        fun authorize(a: Action,t: AgentCameraLaunchTicket) {
            assertTrue(registry.authorizeDeparture(t,a.proposal,a.context,notice))
            assertTrue(lease.isRevoked())
            assertFalse(admission.isCurrent(lease))
            assertNull(admission.acquire(page,notice))
        }

        fun dispatch(t: AgentCameraLaunchTicket): String =
            requireNotNull(registry.dispatchAfterDeparture(t,notice,conversation))

        fun handoff(a: Action = action()): Pair<AgentCameraLaunchTicket,String> {
            val t = prepare(a)
            authorize(a,t)
            return t to dispatch(t)
        }

        fun target(nonce: String, owner: Any): AgentCameraRecipeSession =
            requireNotNull(registry.consume(nonce,notice,conversation,owner,true,true))

        fun resumeNewSource() {
            assertTrue(admission.resume(page,notice))
            lease = requireNotNull(admission.acquire(page,notice))
        }
    }

    @Test fun actualUserCameraProposalTransferRevokesSourceAndConsumesOneTarget() {
        val f = Fixture()
        val a = f.action()
        val (ticket,nonce) = f.handoff(a)
        assertEquals(nonce,UUID.fromString(nonce).toString())
        assertEquals(AgentCameraLaunchRegistry.EXTRA_NONCE,"agent_camera_recipe_nonce")
        assertNull(f.registry.dispatchAfterDeparture(ticket,f.notice,f.conversation))
        val target = Any()
        val session = f.target(nonce,target)
        assertSame(a.proposal.recipe,session.recipe)
        assertSame(ticket,session.sourceHandoffIdentity)
        assertNotSame(ticket,session.launchIdentity)
        assertEquals(RecipeBrand.NIKON_INSPIRED,session.recipe.preferences.brand)
        assertTrue(f.registry.isCurrent(session,f.notice,f.conversation,target))
        assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        assertFalse(f.registry.cancel(ticket))
        assertTrue(f.registry.isCurrent(session,f.notice,f.conversation,target))
        assertTrue(f.lease.isRevoked())
        assertNull(f.admission.acquire(f.page,f.notice))
        assertTrue(AgentRecipeEffects.permits(RecipeEffect.CONFIGURE_LOCAL))
        assertFalse(AgentRecipeEffects.permits(RecipeEffect.USER_SHUTTER))
        assertFalse(AgentRecipeEffects.permits(RecipeEffect.SAVE_CAPTURE_LOCAL))
        for (effect in listOf(RecipeEffect.AUTO_SHUTTER,RecipeEffect.CLOUD_FILTER,RecipeEffect.CLOUD_COACH,
            RecipeEffect.AUTO_AGENT,RecipeEffect.GPS,RecipeEffect.PUBLISH,RecipeEffect.HIGH_RESOLUTION)) {
            assertFalse(AgentRecipeEffects.permits(effect,true))
        }
        assertTrue(f.registry.closeSession(session,target))
        assertFalse(f.registry.isCurrent(session,f.notice,f.conversation,target))
    }

    @Test fun recipeWithoutInstalledHandoffCannotPrepare() {
        val f = Fixture()
        val a = f.action(installed=AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE)))
        assertFalse(a.proposal.handoffAvailable)
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,f.lease,f.notice))
        // An unavailable proposal cannot disturb the actual source lease.
        assertTrue(f.admission.verify(f.lease,f.page,f.notice))
    }

    @Test fun selectedUnknownOtherModeOrNonForegroundCannotPrepareCamera() {
        val f = Fixture()
        val a = f.action()
        fun context(source: MainAgentSource = MainAgentSource.KNOWN_NONE,foreground: Boolean = true,
            surface: MainAgentSurface = MainAgentSurface.ASSISTANT,ordinary: Boolean = true) =
            MainIntentContext(a.context.scope,foreground,surface,source,ordinary,f.inventory)
        for (c in listOf(context(source=MainAgentSource.SELECTED),context(source=MainAgentSource.UNKNOWN),
            context(foreground=false),context(surface=MainAgentSurface.OTHER),context(ordinary=false))) {
            assertNull(f.registry.prepareClick(a.proposal,a.proposal,c,f.admission,f.lease,f.notice))
        }
    }

    @Test fun displayedCardScopeAndActualInventoryMustBeExact() {
        val f = Fixture()
        val a = f.action()
        val b = f.action()
        assertNull(f.registry.prepareClick(a.proposal,null,a.context,f.admission,f.lease,f.notice))
        assertNull(f.registry.prepareClick(a.proposal,b.proposal,a.context,f.admission,f.lease,f.notice))
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,b.context,f.admission,f.lease,f.notice))
        val fakeInventory = AgentToolInventory(setOf(AgentToolId.CAMERA_RECIPE,AgentToolId.CAMERA_OPEN))
        val reconstructed = MainIntentContext(a.context.scope,true,MainAgentSurface.ASSISTANT,
            MainAgentSource.KNOWN_NONE,true,fakeInventory)
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,reconstructed,f.admission,f.lease,f.notice))
        f.prepare(b)
    }

    @Test fun exactNoticeAndActualU0LeaseNeededIncludingGuestNotice() {
        val f = Fixture() // notice carries no identity/available flag; valid guest is a local route only.
        val a = f.action()
        val foreign = AgentPageAdmission(f.page)
        assertTrue(foreign.resume(f.page,f.notice))
        val otherLease = requireNotNull(foreign.acquire(f.page,f.notice))
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,otherLease,f.notice))
        for (bad in listOf(null,AgentPageNotice(Any(),3L),AgentPageNotice(f.noticeReference,4L),
            AgentPageNotice(f.noticeReference,Long.MAX_VALUE,true),AgentPageNotice(f.noticeReference,-1L))) {
            assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,f.lease,bad))
        }
        f.prepare(a)
    }

    @Test fun oneCardCannotMintAgainBeforeOrAfterExactCancellation() {
        val f = Fixture()
        val a = f.action()
        val t = f.prepare(a)
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,f.lease,f.notice))
        assertTrue(f.registry.cancel(t))
        assertFalse(f.registry.cancel(t))
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,f.lease,f.notice))
        val b = f.action()
        assertNotSame(t,f.prepare(b))
    }

    @Test fun remintOfSameSubmittedRequestCannotReplayEvenWithAnExactReplacementCard() {
        val f = Fixture()
        // Equal content is not an identity. Two genuine submission objects may compare equal.
        data class EqualIdentity(val text: String)
        val sourceIdentity = EqualIdentity("synthetic")
        val a = f.action(requestIdentity=sourceIdentity)
        val first = f.prepare(a)
        assertTrue(f.registry.cancel(first))
        val remint = (MainAgentIntent.plan("想去南京拍照，喜欢尼康风格",a.context).decision
            as MainIntentDecision.CameraSuggested).proposal
        assertNotSame(a.proposal,remint)
        assertSame(sourceIdentity,remint.scope.requestIdentity)
        assertNull(f.registry.prepareClick(remint,remint,a.context,f.admission,f.lease,f.notice))
        val secondIdentity = EqualIdentity("synthetic")
        assertNotSame(sourceIdentity,secondIdentity)
        assertEquals(sourceIdentity,secondIdentity)
        val b = f.action(requestIdentity=secondIdentity)
        assertNotSame(first,f.prepare(b))
    }

    @Test fun deliberateRouteLeaveMustWinBeforeDispatchNoArbitraryPauseTransfer() {
        val f = Fixture()
        val a = f.action()
        val t = f.prepare(a)
        assertNull(f.registry.dispatchAfterDeparture(t,f.notice,f.conversation))
        assertTrue(f.admission.pause(f.page))
        assertTrue(f.lease.isRevoked())
        assertFalse(f.registry.authorizeDeparture(t,a.proposal,a.context,f.notice))
        assertNull(f.registry.dispatchAfterDeparture(t,f.notice,f.conversation))
        f.resumeNewSource()
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,f.lease,f.notice))
        val b = f.action()
        val u = f.prepare(b)
        f.authorize(b,u)
        assertFalse(f.registry.authorizeDeparture(u,b.proposal,b.context,f.notice))
        f.dispatch(u)
    }

    @Test fun changedOwnerNoticeOrDisplayedActionCannotAuthorizeOldDeparture() {
        for (kind in 0..2) {
            val f = Fixture()
            val a = f.action()
            val t = f.prepare(a)
            val b = f.action()
            val ok = when(kind) {
                0 -> f.registry.authorizeDeparture(t,b.proposal,b.context,f.notice)
                1 -> f.registry.authorizeDeparture(t,a.proposal,a.context,AgentPageNotice(Any(),4))
                else -> f.registry.authorizeDeparture(AgentCameraLaunchTicket(),a.proposal,a.context,f.notice)
            }
            assertFalse(ok)
            assertTrue(f.admission.verify(f.lease,f.page,f.notice))
            if (kind == 2) f.authorize(a,t) // foreign ticket was inert
        }
    }

    @Test fun resumingSourceBeforeDispatchOrTargetConsumeRetiresOldTransfer() {
        val f = Fixture()
        val a = f.action()
        val t = f.prepare(a)
        f.authorize(a,t)
        f.resumeNewSource()
        assertNull(f.registry.dispatchAfterDeparture(t,f.notice,f.conversation))
        assertTrue(f.admission.verify(f.lease,f.page,f.notice))
        val b = f.action()
        val (u,nonce) = f.handoff(b)
        f.resumeNewSource()
        assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        assertFalse(f.registry.cancel(u))
        assertTrue(f.admission.verify(f.lease,f.page,f.notice))
    }

    @Test fun expectedDeparturePauseAndStopRetainOnlyTheDeliberateTransfer() {
        val f = Fixture()
        val (ticket,nonce) = f.handoff()
        // Actual expected source ON_PAUSE and ON_STOP after U0 deliberate leave do not
        // revoke the one non-grant transfer. The old source admission stays revoked.
        assertTrue(f.admission.pause(f.page))
        assertTrue(f.admission.pause(f.page))
        assertTrue(f.lease.isRevoked())
        val owner = Any()
        val target = f.target(nonce,owner)
        assertTrue(f.registry.isCurrent(target,f.notice,f.conversation,owner))
        assertFalse(f.registry.cancel(ticket))
    }

    @Test fun exactSourceCancellationBeforeGenuineResumePreventsHistoricalResumePauseAba() {
        val f = Fixture()
        val (old,nonce) = f.handoff()
        // Actual UI must cancel its retained exact pending ticket BEFORE later resume.
        assertTrue(f.registry.cancel(old))
        f.resumeNewSource()
        val resumedLease = f.lease
        assertTrue(f.admission.pause(f.page))
        assertTrue(resumedLease.isRevoked())
        // Current U0 is again nonforeground, so a boolean alone would not prove no ABA.
        assertNull(f.admission.acquire(f.page,f.notice))
        assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        f.resumeNewSource()
        val (replacement,replacementNonce) = f.handoff()
        assertFalse(f.registry.cancel(old))
        val targetOwner = Any()
        assertTrue(f.registry.isCurrent(f.target(replacementNonce,targetOwner),f.notice,f.conversation,targetOwner))
        assertFalse(f.registry.cancel(replacement))
    }

    @Test fun exactSourceCancellationBeforeRealCloseCannotTransferOldNonce() {
        val f = Fixture()
        val (old,nonce) = f.handoff()
        assertTrue(f.registry.cancel(old))
        assertTrue(f.admission.close(f.page))
        assertFalse(f.admission.resume(f.page,f.notice))
        assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        assertFalse(f.registry.cancel(old))
    }

    @Test fun mismatchedActualConversationOrNoticeAfterDepartureCannotDispatch() {
        for (kind in 0..2) {
            val f = Fixture()
            val a = f.action()
            val t = f.prepare(a)
            f.authorize(a,t)
            val value = when(kind) {
                0 -> f.registry.dispatchAfterDeparture(t,f.notice,Any())
                1 -> f.registry.dispatchAfterDeparture(t,null,f.conversation)
                else -> f.registry.dispatchAfterDeparture(t,AgentPageNotice(f.noticeReference,4),f.conversation)
            }
            assertNull(value)
            assertNull(f.registry.dispatchAfterDeparture(t,f.notice,f.conversation))
        }
    }

    @Test fun unrelatedNonceOrNewProcessCannotConsumeActualPendingTransfer() {
        val f = Fixture()
        val (_,nonce) = f.handoff()
        for (wrong in listOf(null,"",UUID.randomUUID().toString(),nonce.uppercase())) {
            // An uppercase form is not the exact ASCII nonce; UUID letter case is not canonicalized.
            if (wrong == nonce) continue
            assertNull(f.registry.consume(wrong,f.notice,f.conversation,Any(),true,true))
        }
        val newProcess = AgentCameraLaunchRegistry { f.time }
        assertNull(newProcess.consume(nonce,f.notice,f.conversation,Any(),true,true))
        val owner = Any()
        assertTrue(f.registry.isCurrent(f.target(nonce,owner),f.notice,f.conversation,owner))
    }

    @Test fun exactInvalidMixedOrRestoredTargetBurnsNonceWithoutOrdinaryFallback() {
        for ((fresh,extras) in listOf(false to true,true to false,false to false)) {
            val f = Fixture()
            val (t,nonce) = f.handoff()
            assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),fresh,extras))
            assertFalse(f.registry.cancel(t))
            assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        }
    }

    @Test fun exactTargetRequiresActualSameConversationNoticeAndDistinctOwner() {
        for (which in 0..4) {
            val f = Fixture()
            val (_,nonce) = f.handoff()
            val n = when(which) {
                0 -> null
                1 -> AgentPageNotice(Any(),3)
                2 -> AgentPageNotice(f.noticeReference,4)
                else -> f.notice
            }
            val conversation = if (which == 3) Any() else f.conversation
            val owner = if (which == 4) f.page else Any()
            assertNull(f.registry.consume(nonce,n,conversation,owner,true,true))
            assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        }
    }

    @Test fun timeoutIncludesPreparationDepartureAndTargetConsumption() {
        for (phase in 0..2) {
            val f = Fixture()
            val a = f.action()
            val t = f.prepare(a)
            if (phase == 0) {
                f.time = AgentCameraLaunchRegistry.TTL_MILLIS+1
                assertFalse(f.registry.authorizeDeparture(t,a.proposal,a.context,f.notice))
            } else {
                f.authorize(a,t)
                if (phase == 1) {
                    f.time = AgentCameraLaunchRegistry.TTL_MILLIS+1
                    assertNull(f.registry.dispatchAfterDeparture(t,f.notice,f.conversation))
                } else {
                    val nonce = f.dispatch(t)
                    f.time = AgentCameraLaunchRegistry.TTL_MILLIS+1
                    assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
                }
            }
        }
    }

    @Test fun exactFifteenSecondLimitThenConsumedSessionCanWaitForUser() {
        val f = Fixture()
        val a = f.action("想去南京拍照，索尼黑卡风格")
        val t = f.prepare(a)
        f.time = AgentCameraLaunchRegistry.TTL_MILLIS-1
        f.authorize(a,t)
        f.time = AgentCameraLaunchRegistry.TTL_MILLIS
        val nonce = f.dispatch(t)
        val owner = Any()
        val session = f.target(nonce,owner)
        assertEquals(RecipeBrand.RX100_INSPIRED,session.recipe.preferences.brand)
        f.time += 120_000
        assertTrue(f.registry.isCurrent(session,f.notice,f.conversation,owner))
        assertFalse(AgentRecipeEffects.permits(RecipeEffect.USER_SHUTTER))
    }

    @Test fun brokenOrReversedClockCannotRestoreAnOldTransfer() {
        val f = Fixture()
        f.time = 100L
        val a = f.action()
        f.clockFailure = true
        assertNull(f.registry.prepareClick(a.proposal,a.proposal,a.context,f.admission,f.lease,f.notice))
        f.clockFailure = false
        val t = f.prepare(a)
        f.time = 99L
        assertFalse(f.registry.authorizeDeparture(t,a.proposal,a.context,f.notice))
        f.time = 100L
        assertFalse(f.registry.authorizeDeparture(t,a.proposal,a.context,f.notice))
    }

    @Test fun failedStartActivityCancellationIsExactAndDoesNotRestoreSourceGrant() {
        val f = Fixture()
        val (t,nonce) = f.handoff()
        assertTrue(f.registry.cancel(t))
        assertNull(f.registry.consume(nonce,f.notice,f.conversation,Any(),true,true))
        assertTrue(f.lease.isRevoked())
        assertNull(f.admission.acquire(f.page,f.notice))
        f.resumeNewSource()
        val newer = f.action()
        val replacement = f.prepare(newer)
        assertFalse(f.registry.cancel(t))
        f.authorize(newer,replacement)
    }

    @Test fun oldTicketCannotPoisonNewCurrentPreparedClickOrTarget() {
        val f = Fixture()
        val a = f.action()
        val old = f.prepare(a)
        val b = f.action()
        val t = f.prepare(b)
        assertFalse(f.registry.cancel(old))
        assertFalse(f.registry.authorizeDeparture(old,a.proposal,a.context,f.notice))
        f.authorize(b,t)
        val nonce = f.dispatch(t)
        val owner = Any()
        val s = f.target(nonce,owner)
        assertFalse(f.registry.cancel(old))
        assertFalse(f.registry.cancel(t))
        assertTrue(f.registry.isCurrent(s,f.notice,f.conversation,owner))
    }

    @Test fun oldSessionOrWrongOwnerCannotCloseReplacementAndAuthMismatchIsOneWay() {
        val f = Fixture()
        val (firstTicket,firstNonce) = f.handoff()
        val firstOwner = Any()
        val first = f.target(firstNonce,firstOwner)
        assertFalse(f.registry.closeSession(first,Any()))
        assertFalse(f.registry.isCurrent(first,f.notice,f.conversation,Any()))
        assertTrue(f.registry.isCurrent(first,f.notice,f.conversation,firstOwner))
        f.resumeNewSource()
        val (secondTicket,secondNonce) = f.handoff()
        val secondOwner = Any()
        val second = f.target(secondNonce,secondOwner)
        assertNotEquals(firstNonce,secondNonce)
        assertNotSame(first.launchIdentity,second.launchIdentity)
        assertSame(firstTicket,first.sourceHandoffIdentity)
        assertSame(secondTicket,second.sourceHandoffIdentity)
        assertNotSame(first.sourceHandoffIdentity,second.sourceHandoffIdentity)
        assertFalse(f.registry.closeSession(first,firstOwner))
        assertFalse(f.registry.isCurrent(first,AgentPageNotice(Any(),4),f.conversation,firstOwner))
        assertTrue(f.registry.isCurrent(second,f.notice,f.conversation,secondOwner))
        assertFalse(f.registry.isCurrent(second,AgentPageNotice(Any(),4),f.conversation,secondOwner))
        assertFalse(f.registry.isCurrent(second,f.notice,f.conversation,secondOwner))
    }

    @Test fun activeTargetConversationChangeCannotRecoverViaOldCallback() {
        val f = Fixture()
        val (_,nonce) = f.handoff()
        val target = Any()
        val session = f.target(nonce,target)
        assertFalse(f.registry.isCurrent(session,f.notice,Any(),target))
        assertFalse(f.registry.isCurrent(session,f.notice,f.conversation,target))
    }

    @Test fun concurrentExactNonceConsumersHaveOnlyOneWinner() {
        val f = Fixture()
        val (_,nonce) = f.handoff()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val consumers = (1..20).map {
                val owner = Any()
                Callable { f.registry.consume(nonce,f.notice,f.conversation,owner,true,true) }
            }
            val results = pool.invokeAll(consumers).mapNotNull { it.get() }
            assertEquals(1,results.size)
        } finally { pool.shutdownNow() }
    }

    @Test fun handlesDoNotExposeNonceOrUserPromptInStringRepresentation() {
        val f = Fixture()
        val a = f.action()
        val (t,nonce) = f.handoff(a)
        val session = f.target(nonce,Any())
        assertFalse(t.toString().contains(nonce))
        assertFalse(session.toString().contains(nonce))
        assertFalse(t.toString().contains("南京"))
        assertFalse(session.toString().contains("尼康"))
    }
}
