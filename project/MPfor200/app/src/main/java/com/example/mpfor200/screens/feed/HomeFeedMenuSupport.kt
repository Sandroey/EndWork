package com.example.mpfor200.screens.feed

import com.example.mpfor200.server.PostItem

internal enum class HomeFeedSource { PUBLIC, FOLLOWING, POPULAR }

internal enum class HomeFeedFilter(val label: String, val source: HomeFeedSource) {
    ALL("全部", HomeFeedSource.PUBLIC),
    FOLLOWING("关注", HomeFeedSource.FOLLOWING),
    LATEST("最新", HomeFeedSource.PUBLIC),
    POPULAR("热门", HomeFeedSource.POPULAR)
}

/** All and Latest are the same checked server order, not two network sources. */
internal fun homeFeedSourceChanges(before: HomeFeedFilter, after: HomeFeedFilter): Boolean =
    before.source != after.source

/** Caller owns an approved public GET result; ranking is on this existing sample only. */
internal fun rankHomePopularSample(posts: List<PostItem>): List<PostItem> =
    posts.asSequence()
        .filter { it.id in 1L..Int.MAX_VALUE.toLong() && it.status == "approved" }
        .distinctBy { it.id }
        .sortedWith(compareByDescending<PostItem> { it.like_count }
            .thenByDescending { it.view_count }.thenByDescending { it.id })
        .toList()

internal class HomeFeedPublishTicket internal constructor()

internal data class HomeFeedRouteEntry(
    val source: HomeFeedSource,
    val owner: Any,
    val epoch: Any,
    val publisher: HomeFeedPublishTicket?
) {
    fun matches(expectedSource: HomeFeedSource, expectedOwner: Any, expectedEpoch: Any): Boolean =
        source == expectedSource && owner === expectedOwner && epoch === expectedEpoch
}

internal fun homeFeedAllowsNetwork(source: HomeFeedSource, loggedIn: Boolean): Boolean =
    source == HomeFeedSource.PUBLIC || (source == HomeFeedSource.FOLLOWING && loggedIn)

/** Main-thread UI sample. Only the exact active public publisher can update it. */
internal class HomeFeedSampleGate(private val owner: Any) {
    private var active: HomeFeedPublishTicket? = null
    private var sample = emptyList<PostItem>()
    private var closed = false

    fun beginPublisher(currentOwner: Any): HomeFeedPublishTicket? {
        if (closed || currentOwner !== owner) return null
        return HomeFeedPublishTicket().also { active = it }
    }

    fun accepts(ticket: HomeFeedPublishTicket, currentOwner: Any): Boolean =
        !closed && currentOwner === owner && active === ticket

    fun publish(ticket: HomeFeedPublishTicket, currentOwner: Any, posts: List<PostItem>): Boolean {
        if (!accepts(ticket, currentOwner)) return false
        sample = posts.toList()
        return true
    }

    fun retire(ticket: HomeFeedPublishTicket) {
        if (active === ticket) active = null
    }

    fun freezePopular(currentOwner: Any): List<PostItem> =
        if (!closed && currentOwner === owner) rankHomePopularSample(sample) else emptyList()

    fun close() {
        closed = true
        active = null
        sample = emptyList()
    }
}
