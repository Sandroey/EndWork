package com.example.mpfor200.screens.feed

import com.example.mpfor200.server.PostItem
import org.junit.Assert.*
import org.junit.Test

class HomeFeedMenuSupportTest {
    private fun post(id: Long, likes: Int = 0, views: Int = 0, status: String = "approved") =
        PostItem(id = id, like_count = likes, view_count = views, status = status)

    @Test fun menuKeepsOriginalPublicSourceAndDistinctModes() {
        assertEquals(listOf("全部", "关注", "最新", "热门"), HomeFeedFilter.entries.map { it.label })
        assertFalse(homeFeedSourceChanges(HomeFeedFilter.ALL, HomeFeedFilter.LATEST))
        assertFalse(homeFeedSourceChanges(HomeFeedFilter.LATEST, HomeFeedFilter.ALL))
        assertTrue(homeFeedSourceChanges(HomeFeedFilter.ALL, HomeFeedFilter.FOLLOWING))
        assertTrue(homeFeedSourceChanges(HomeFeedFilter.FOLLOWING, HomeFeedFilter.POPULAR))
        assertEquals(HomeFeedSource.POPULAR, HomeFeedFilter.POPULAR.source)
    }

    @Test fun sampleRanksOnlyActualLoadedCountsWithStableIdTiebreak() {
        val posts = listOf(post(1, 3, 100), post(2, 5, 1), post(3, 5, 8), post(4, 5, 8))
        assertEquals(listOf(4L,3L,2L,1L), rankHomePopularSample(posts).map { it.id })
        assertEquals(listOf(1L,2L,3L,4L), posts.map { it.id })
    }

    @Test fun excludesInvalidUnapprovedAndDuplicateRows() {
        val result = rankHomePopularSample(listOf(post(0,100), post(-1), post(Int.MAX_VALUE.toLong()+1),
            post(5,7,status="pending"), post(6,9,status="rejected"), post(2,3), post(2,100), post(1,4)))
        assertEquals(listOf(1L,2L), result.map { it.id })
        assertEquals(3, result.last().like_count)
    }

    @Test fun noPublicSampleProducesEmptySnapshotWithoutInventedPosts() {
        val owner = Any()
        val gate = HomeFeedSampleGate(owner)
        assertTrue(gate.freezePopular(owner).isEmpty())
        gate.beginPublisher(owner)
        assertTrue(gate.freezePopular(owner).isEmpty())
    }

    @Test fun exactPublisherCannotPublishAfterRouteRetired() {
        val owner = Any()
        val gate = HomeFeedSampleGate(owner)
        val ticket = gate.beginPublisher(owner)!!
        assertTrue(gate.publish(ticket,owner,listOf(post(1,2))))
        gate.retire(ticket)
        assertFalse(gate.publish(ticket,owner,listOf(post(99,100))))
        assertEquals(listOf(1L),gate.freezePopular(owner).map { it.id })
    }

    @Test fun snapshotRemainsFrozenAcrossLaterPublicLoad() {
        val owner = Any()
        val gate = HomeFeedSampleGate(owner)
        val first = gate.beginPublisher(owner)!!
        gate.publish(first,owner,listOf(post(1,2)))
        gate.retire(first)
        val frozen = gate.freezePopular(owner)
        val next = gate.beginPublisher(owner)!!
        gate.publish(next,owner,listOf(post(8,99)))
        assertEquals(listOf(1L),frozen.map { it.id })
        assertEquals(listOf(8L),gate.freezePopular(owner).map { it.id })
    }

    @Test fun stalePublisherReleaseDoesNotRevokeReplacement() {
        val owner = Any()
        val gate = HomeFeedSampleGate(owner)
        val old = gate.beginPublisher(owner)!!
        val newer = gate.beginPublisher(owner)!!
        gate.retire(old)
        assertFalse(gate.publish(old,owner,listOf(post(1))))
        assertTrue(gate.publish(newer,owner,listOf(post(2))))
        assertEquals(listOf(2L),gate.freezePopular(owner).map { it.id })
    }

    @Test fun accountReplacementAndCloseNeverExposeOldPublicSample() {
        val owner = Any()
        val other = Any()
        val gate = HomeFeedSampleGate(owner)
        val ticket = gate.beginPublisher(owner)!!
        assertTrue(gate.publish(ticket,owner,listOf(post(1))))
        assertNull(gate.beginPublisher(other))
        assertFalse(gate.publish(ticket,other,listOf(post(3))))
        assertTrue(gate.freezePopular(other).isEmpty())
        gate.close()
        assertTrue(gate.freezePopular(owner).isEmpty())
        assertFalse(gate.publish(ticket,owner,listOf(post(9))))
        assertNull(gate.beginPublisher(owner))
    }

    @Test fun emptySuccessfulPublicPageReplacesStaleSnapshot() {
        val owner = Any()
        val gate = HomeFeedSampleGate(owner)
        val ticket = gate.beginPublisher(owner)!!
        gate.publish(ticket,owner,listOf(post(1)))
        assertTrue(gate.publish(ticket,owner,emptyList()))
        assertTrue(gate.freezePopular(owner).isEmpty())
    }

    @Test fun onlyPublicOrAuthenticatedFollowingCanLoadNetwork() {
        assertTrue(homeFeedAllowsNetwork(HomeFeedSource.PUBLIC,false))
        assertTrue(homeFeedAllowsNetwork(HomeFeedSource.PUBLIC,true))
        assertFalse(homeFeedAllowsNetwork(HomeFeedSource.FOLLOWING,false))
        assertTrue(homeFeedAllowsNetwork(HomeFeedSource.FOLLOWING,true))
        assertFalse(homeFeedAllowsNetwork(HomeFeedSource.POPULAR,false))
        assertFalse(homeFeedAllowsNetwork(HomeFeedSource.POPULAR,true))
    }

    @Test fun routeEntryMatchesExactOwnerEpochAndSource() {
        val owner = Any()
        val epoch = Any()
        val entry = HomeFeedRouteEntry(HomeFeedSource.PUBLIC,owner,epoch,HomeFeedPublishTicket())
        assertTrue(entry.matches(HomeFeedSource.PUBLIC,owner,epoch))
        assertFalse(entry.matches(HomeFeedSource.PUBLIC,Any(),epoch))
        assertFalse(entry.matches(HomeFeedSource.PUBLIC,owner,Any()))
        assertFalse(entry.matches(HomeFeedSource.POPULAR,owner,epoch))
    }

}
