package com.example.mpfor200.screens

import org.junit.Assert.*
import org.junit.Test

class PostEditResultGateTest {
    @Test fun onlyOneCurrentExactRequestAndOnceAccepted() {
        val gate = PostEditResultGate()
        val owner = Any()
        val notice = Any()
        val draft = Any()
        val request = gate.begin(PostEditRoute.STUDIO, owner, notice, 2, draft)!!
        assertNull(gate.begin(PostEditRoute.EDITOR, owner, notice, 2, draft))
        assertTrue(gate.matches(request, owner, notice, 2, draft))
        assertTrue(gate.consume(PostEditRoute.STUDIO, request.nonce, true, owner, notice, 2, draft)!!.accepted)
        assertNull(gate.consume(PostEditRoute.STUDIO, request.nonce, true, owner, notice, 2, draft))
    }

    @Test fun equalDraftOrDifferentSlotNotCurrent() {
        data class Draft(val name: String)
        val owner = Any()
        val notice = Any()
        val actual = Draft("same")
        val replacement = Draft("same")
        assertEquals(actual, replacement)
        val gate = PostEditResultGate()
        val first = gate.begin(PostEditRoute.EDITOR, owner, notice, 0, actual)!!
        assertFalse(gate.consume(PostEditRoute.EDITOR, first.nonce, true, owner, notice, 0, replacement)!!.accepted)
        val second = gate.begin(PostEditRoute.EDITOR, owner, notice, 0, actual)!!
        assertFalse(gate.consume(PostEditRoute.EDITOR, second.nonce, true, owner, notice, 1, actual)!!.accepted)
    }

    @Test fun wrongNoticeOrMissingSuccessNonceNotAccepted() {
        val gate = PostEditResultGate()
        val owner = Any()
        val notice = Any()
        val draft = Any()
        val first = gate.begin(PostEditRoute.STUDIO, owner, notice, 0, draft)!!
        assertFalse(gate.consume(PostEditRoute.STUDIO, first.nonce, true, owner, Any(), 0, draft)!!.accepted)
        val second = gate.begin(PostEditRoute.STUDIO, owner, notice, 0, draft)!!
        assertFalse(gate.consume(PostEditRoute.STUDIO, null, true, owner, notice, 0, draft)!!.accepted)
        assertFalse(gate.matches(second, owner, notice, 0, draft))
    }

    @Test fun oldRouteNonceOwnerCannotConsumeNewRequest() {
        val gate = PostEditResultGate()
        val owner = Any()
        val notice = Any()
        val draft = Any()
        val old = gate.begin(PostEditRoute.EDITOR, owner, notice, 0, draft)!!
        assertTrue(gate.cancel(old))
        val fresh = gate.begin(PostEditRoute.EDITOR, owner, notice, 0, draft)!!
        assertNull(gate.consume(PostEditRoute.EDITOR, old.nonce, true, owner, notice, 0, draft))
        assertNull(gate.consume(PostEditRoute.STUDIO, fresh.nonce, true, owner, notice, 0, draft))
        assertNull(gate.consume(PostEditRoute.EDITOR, fresh.nonce, true, Any(), notice, 0, draft))
        assertFalse(gate.cancel(old))
        assertTrue(gate.matches(fresh, owner, notice, 0, draft))
        assertTrue(gate.consume(PostEditRoute.EDITOR, fresh.nonce, true, owner, notice, 0, draft)!!.accepted)
    }

    @Test fun cancelledSingleOutstandingRouteSettlesWithoutGrant() {
        val gate = PostEditResultGate()
        val owner = Any()
        val notice = Any()
        val draft = Any()
        val request = gate.begin(PostEditRoute.STUDIO, owner, notice, 0, draft)!!
        val cancelled = gate.consume(PostEditRoute.STUDIO, null, false, owner, notice, 0, draft)!!
        assertSame(request, cancelled.request)
        assertFalse(cancelled.accepted)
        assertNotNull(gate.begin(PostEditRoute.EDITOR, owner, notice, 0, draft))
    }
}
