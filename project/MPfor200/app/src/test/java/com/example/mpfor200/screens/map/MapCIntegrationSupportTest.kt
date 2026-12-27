package com.example.mpfor200.screens.map

import com.example.mpfor200.server.MapPostResponse
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MapCIntegrationSupportTest {
    private val origin = "https://photos.example.test/"
    private fun row(id: Long, x: Double, y: Double, url: String = "/static/uploads/p$id" + "_t.jpg",
                    description: String = "synthetic"): MapProjectedPublicRow {
        val post = MapPostResponse(id = id, latitude = 32.0, longitude = 120.0,
            location_name = "sample", thumbnail_url = url, description = description)
        return MapProjectedPublicRow(post, ProjectedMapPost(id, x, y, publicMapThumbnailUrl(url, origin) != null))
    }
    private fun mirror(generation: Long, rows: List<MapProjectedPublicRow>): MapPublishedMirror {
        val input = MapClusterInput(generation, 12.0, 1500, 1000, 36.0)
        return MapPublishedMirror.from(input, MapMarkerClusters.cluster(input, rows.map { it.projected }), rows)
    }

    @Test fun onlyExactlyPublishedMarkerKeyAndGenerationCanSelectARealMember() {
        val published = mirror(1, listOf(row(1, 50.0, 50.0), row(2, 65.0, 50.0), row(3, 300.0, 300.0)))
        val cluster = MapMarkerKey.Cluster.of(listOf(1, 2))
        val state = MapCState().publish(published)
        assertSame(state, state.tap(MapMarkerTap(1, MapMarkerKey.Single(99))))
        assertSame(state, state.tap(MapMarkerTap(1, MapMarkerKey.Single(1)))) // member is not a single marker
        assertSame(state, state.tap(MapMarkerTap(1, MapMarkerKey.Cluster.of(listOf(1, 3)))))
        assertSame(state, state.tap(MapMarkerTap(0, cluster)))
        val grouped = state.tap(MapMarkerTap(1, cluster))
        val scope = requireNotNull(grouped.sheet.clusterScope)
        assertEquals(MapSheetAnchor.HALF, grouped.sheet.anchor)
        assertEquals(listOf(1L, 2L), grouped.selected.map { it.id })
        assertNull(grouped.post)
        assertSame(grouped, grouped.choose(scope, 3))
        val chosen = grouped.choose(scope, 2)
        assertEquals(2L, chosen.post?.id)
        assertEquals(MapSheetAnchor.HALF, chosen.sheet.anchor)
        assertSame(chosen, chosen.choose(scope, 1))
    }

    @Test fun staleMarkerAndChangedClusterCannotSelectOldSnapshotEvenWhenIdStillPositive() {
        val first = mirror(1, listOf(row(1, 50.0, 50.0), row(2, 60.0, 50.0)))
        val key = MapMarkerKey.Cluster.of(listOf(1, 2))
        val open = MapCState().publish(first).tap(MapMarkerTap(1, key))
        val old = requireNotNull(open.sheet.clusterScope)
        val changed = open.publish(mirror(2, listOf(row(1, 50.0, 50.0), row(3, 60.0, 50.0))))
        assertFalse(changed.clusterCurrent)
        assertSame(changed, changed.choose(old, 1))
        assertSame(changed, changed.tap(MapMarkerTap(1, key)))
        val newKey = MapMarkerKey.Cluster.of(listOf(1, 3))
        val new = changed.tap(MapMarkerTap(2, newKey))
        val current = requireNotNull(new.sheet.clusterScope)
        assertNotEquals(old.selectionGeneration, current.selectionGeneration)
        assertTrue(new.clusterCurrent)
        assertEquals(3L, new.choose(current, 3).post?.id)

        // Same member IDs but updated public metadata still require an explicit refreshed cluster.
        val updated = open.publish(mirror(3, listOf(row(1, 50.0, 50.0, description = "updated"), row(2, 60.0, 50.0))))
        assertFalse(updated.clusterCurrent)
        assertSame(updated, updated.choose(old, 1))
        val reopened = updated.tap(MapMarkerTap(3, key))
        assertTrue(reopened.clusterCurrent)
        assertNotEquals(old.selectionGeneration, reopened.sheet.selectionGeneration)
    }

    @Test fun samePostScopePersistsThroughAnchorAndViewportUntilExplicitClose() {
        val first = mirror(1, listOf(row(7, 120.0, 120.0)))
        val open = MapCState().publish(first).tap(MapMarkerTap(1, MapMarkerKey.Single(7)))
        val selected = requireNotNull(open.sheet.postScope)
        val expand = open.move(MapSheetEvent.Expand(selected.selectionGeneration))
        assertTrue(expand.sheet.accepts(selected))
        assertEquals(MapSheetAnchor.EXPANDED, expand.sheet.anchor)
        val refreshed = expand.publish(mirror(2, listOf(row(7, 200.0, 200.0))))
        assertSame(refreshed, refreshed.tap(MapMarkerTap(2, MapMarkerKey.Single(7))))
        assertTrue(refreshed.sheet.accepts(selected))
        val empty = refreshed.publish(mirror(3, emptyList()))
        assertTrue(empty.mirror!!.groups.isEmpty())
        assertTrue(empty.sheet.accepts(selected))
        assertSame(empty, empty.tap(MapMarkerTap(2, MapMarkerKey.Single(7))))
        val half = empty.move(MapSheetEvent.Back)
        assertEquals(MapSheetAnchor.HALF, half.sheet.anchor)
        assertTrue(half.sheet.accepts(selected))
        val hidden = half.move(MapSheetEvent.Back)
        assertEquals(MapSheetAnchor.HIDDEN, hidden.sheet.anchor)
        assertNull(hidden.post)
        assertFalse(hidden.sheet.accepts(selected))
    }

    @Test fun failedOverlayAndInvalidProjectionAreNotPublishedAsClickablePostIds() {
        val rows = listOf(row(1, 40.0, 40.0), row(2, 200.0, 200.0), row(3, Double.NaN, 80.0))
        val original = mirror(1, rows)
        assertEquals(setOf(1L, 2L), original.postsById.keys)
        val installed = original.onlyInstalled(setOf(MapMarkerKey.Single(1).stableId))
        assertEquals(setOf(1L), installed.postsById.keys)
        assertNull(installed.eventFor(MapMarkerTap(1, MapMarkerKey.Single(2))))
        assertNull(installed.eventFor(MapMarkerTap(1, MapMarkerKey.Single(3))))
        assertEquals(MapSheetEvent.TapPost(1, 1), installed.eventFor(MapMarkerTap(1, MapMarkerKey.Single(1))))

        val input = MapClusterInput(2, 12.0, 1500, 1000, 36.0)
        val result = MapMarkerClusters.cluster(input, listOf(rows.first().projected))
        val mismatched = MapPublishedMirror.from(input, result, listOf(rows.first().copy(post = rows[1].post)))
        assertTrue(mismatched.groups.isEmpty())
        assertTrue(mismatched.postsById.isEmpty())
    }

    @Test fun netReleaseMovesOnlyOneAnchorAndClusterUpNeverSelectsAPost() {
        val open = MapCState().publish(mirror(1, listOf(row(1, 50.0, 50.0))))
            .tap(MapMarkerTap(1, MapMarkerKey.Single(1)))
        val gen = open.sheet.selectionGeneration
        assertNull(mapSheetDragEvent(open.sheet, -10f, 160f))
        assertNull(mapSheetDragEvent(open.sheet, -150f, 160f, cancelled = true))
        assertEquals(MapSheetEvent.Expand(gen), mapSheetDragEvent(open.sheet, -60f, 160f))
        assertEquals(MapSheetEvent.Collapse(gen), mapSheetDragEvent(open.sheet, 60f, 160f))
        val expanded = open.move(MapSheetEvent.Expand(gen))
        assertNull(mapSheetDragEvent(expanded.sheet, -160f, 160f))
        assertEquals(MapSheetAnchor.HALF, expanded.move(mapSheetDragEvent(expanded.sheet, 80f, 160f)!!).sheet.anchor)
        assertSame(open, open.move(MapSheetEvent.Collapse(gen + 1)))
        val group = MapCState().publish(mirror(1, listOf(row(1, 50.0, 50.0), row(2, 55.0, 50.0))))
            .tap(MapMarkerTap(1, MapMarkerKey.Cluster.of(listOf(1, 2))))
        assertNull(mapSheetDragEvent(group.sheet, -500f, 160f))
        assertEquals(MapSheetAnchor.HIDDEN, group.move(mapSheetDragEvent(group.sheet, 500f, 160f)!!).sheet.anchor)
    }

    @Test fun onlyExactConfiguredPublicThumbnailPathQualifiesNeverOriginalOrForeignUri() {
        val actual = "/static/uploads/photo_t.jpg"
        assertEquals(origin + "static/uploads/photo_t.jpg", publicMapThumbnailUrl(actual, origin))
        assertEquals(origin + "static/uploads/photo_t.jpg", publicMapThumbnailUrl("static/uploads/photo_t.jpg", origin))
        assertEquals(origin + "static/uploads/photo_t.jpg", publicMapThumbnailUrl(origin + "static/uploads/photo_t.jpg", origin))
        for (invalid in listOf(
            "content://media/private/photo", "file:///private/photo_t.jpg", "/static/uploads/photo.jpg",
            "https://foreign.example.test/static/uploads/photo_t.jpg", "http://photos.example.test/static/uploads/photo_t.jpg",
            "https://user@photos.example.test/static/uploads/photo_t.jpg", "https://photos.example.test:81/static/uploads/photo_t.jpg",
            "/static/uploads/photo_t.jpg?redirect=foreign", "/static/uploads/photo_t.jpg#fragment",
            "/static/uploads/../uploads/photo_t.jpg", "/static/uploads/%70hoto_t.jpg",
            "/static/uploads/sub/photo_t.jpg", "/private/photo_t.jpg", "https://photos.example.test.evil.test/static/uploads/photo_t.jpg"
        )) assertNull(invalid, publicMapThumbnailUrl(invalid, origin))
        assertNull(publicMapThumbnailUrl("/static/uploads/photo.jpeg", origin))
        assertEquals(origin + "static/uploads/photo.jpeg", publicMapDetailUrl("/static/uploads/photo.jpeg", origin))
        assertNull(publicMapDetailUrl("content://media/private", origin))
    }

    @Test fun perMirrorPlanIsBoundedDeduplicatedAndUsesOnlyEligiblePreviews() {
        val rows = (1L..40L).map { id ->
            row(id, 60.0 + ((id - 1) % 8) * 160, 80.0 + ((id - 1) / 8) * 160)
        }
        val published = mirror(1, rows)
        fun key(p: MapPostResponse) = publicMapThumbnailUrl(p.thumbnail_url, origin)?.let { MapThumbKey(it, 96) }
        val first = mapThumbRequestPlan(published, 1500, 1000, ::key, emptySet())
        assertEquals(24, first.size)
        assertEquals(first.size, first.toSet().size)
        val next = mapThumbRequestPlan(published, 1500, 1000, ::key, first.toSet())
        assertEquals(16, next.size)
        assertTrue(first.toSet().intersect(next.toSet()).isEmpty())
        assertTrue(mapThumbRequestPlan(published, 1500, 1000, { MapThumbKey(origin + "static/uploads/same_t.jpg", 96) },
            emptySet()).size == 1)
        assertTrue(mapThumbRequestPlan(mirror(2, emptyList()), 1500, 1000, ::key, emptySet()).isEmpty())
    }

    @Test fun thumbnailOfflineGateRechecksAtEachBoundaryWithoutRealNetwork() {
        val request = Request.Builder().url(origin + "static/uploads/sample_t.jpg").get().build()
        var offline = false
        var failCheck = false
        var checks = 0
        var applicationProceeds = 0
        var exchangeProceeds = 0
        val check = {
            checks++
            if (failCheck) error("synthetic unreadable setting")
            offline
        }
        val applicationGate = mapThumbnailOfflineInterceptor(check)
        val networkGate = mapThumbnailOfflineInterceptor(check)
        fun fakeChain(onProceed: (Request) -> Response) = object : Interceptor.Chain {
            override fun request() = request
            override fun proceed(request: Request): Response = onProceed(request)
            override fun connection(): Connection? = null
            override fun call(): Call = error("No real call")
            override fun connectTimeoutMillis() = 0
            override fun readTimeoutMillis() = 0
            override fun writeTimeoutMillis() = 0
            override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        }
        fun attempt(flipBeforeExchange: Boolean): Response = applicationGate.intercept(fakeChain {
            assertSame(request, it)
            applicationProceeds++
            if (flipBeforeExchange) offline = true
            networkGate.intercept(fakeChain { actual ->
                assertSame(request, actual)
                assertNull(actual.header("Authorization"))
                assertEquals("GET", actual.method)
                exchangeProceeds++
                Response.Builder().request(actual).protocol(Protocol.HTTP_1_1)
                    .code(204).message("synthetic only").build()
            })
        })

        offline = true
        assertTrue(runCatching { attempt(false) }.exceptionOrNull() is IOException)
        assertEquals(0, applicationProceeds)
        assertEquals(0, exchangeProceeds)
        assertEquals(1, checks)

        offline = false
        assertTrue(runCatching { attempt(true) }.exceptionOrNull() is IOException)
        assertEquals(1, applicationProceeds)
        assertEquals(0, exchangeProceeds)
        assertEquals(3, checks)

        offline = false
        assertEquals(204, attempt(false).code)
        assertEquals(2, applicationProceeds)
        assertEquals(1, exchangeProceeds)
        assertEquals(5, checks)

        failCheck = true
        assertTrue(runCatching { attempt(false) }.exceptionOrNull() is IOException)
        assertEquals(2, applicationProceeds)
        assertEquals(1, exchangeProceeds)
        assertEquals(6, checks)
    }

    @Test fun rootPostPanelGroundsOnlyConcreteSelectionAndKeepsNavHiddenThroughBackExit() {
        val published = mirror(1, listOf(row(1, 50.0, 50.0), row(2, 63.0, 50.0), row(3, 300.0, 300.0)))
        val browse = MapCState().publish(published)
        assertFalse(mapPostPanelGrounded(true, browse.sheet, null))
        val cluster = browse.tap(MapMarkerTap(1, MapMarkerKey.Cluster.of(listOf(1, 2))))
        assertFalse(mapPostPanelGrounded(true, cluster.sheet, null))
        val post = cluster.choose(requireNotNull(cluster.sheet.clusterScope), 2)
        assertEquals(MapSheetAnchor.HALF, post.sheet.anchor)
        assertTrue(mapPostPanelGrounded(true, post.sheet, null))
        assertFalse(mapPostPanelGrounded(false, post.sheet, null)) // standalone GuidedAction

        val scope = requireNotNull(post.sheet.postScope)
        val expanded = post.move(MapSheetEvent.Expand(scope.selectionGeneration))
        assertTrue(expanded.sheet.accepts(scope))
        assertEquals(MapSheetAnchor.EXPANDED, expanded.sheet.anchor)
        assertTrue(mapPostPanelGrounded(true, expanded.sheet, null))
        val half = expanded.move(MapSheetEvent.Back)
        assertTrue(half.sheet.accepts(scope))
        assertTrue(mapPostPanelGrounded(true, half.sheet, null))

        val hidden = half.move(MapSheetEvent.Back)
        val outgoing = requireNotNull(mapPanelExit(half.sheet, hidden.sheet))
        assertTrue(mapPanelExitIsCurrent(hidden.sheet, outgoing))
        assertTrue(mapPostPanelGrounded(true, hidden.sheet, outgoing))
        assertFalse(mapCanFinishPanelExit(hidden.sheet, outgoing, hidden.sheet.selectionGeneration, 0.01f))
        assertFalse(mapCanFinishPanelExit(hidden.sheet, outgoing, hidden.sheet.selectionGeneration, Float.NaN))
        assertTrue(mapCanFinishPanelExit(hidden.sheet, outgoing, hidden.sheet.selectionGeneration, 0f))
        assertFalse(mapPostPanelGrounded(true, hidden.sheet, null))
        assertSame(hidden, hidden.move(MapSheetEvent.Back))
    }

    @Test fun closingGenerationRejectsOldCompletionAfterRapidReopenOrDifferentPostOrCluster() {
        val published = mirror(1, listOf(row(1, 50.0, 50.0), row(2, 200.0, 200.0),
            row(3, 500.0, 500.0), row(4, 513.0, 500.0)))
        val browse = MapCState().publish(published)
        val first = browse.tap(MapMarkerTap(1, MapMarkerKey.Single(1)))
        val closed = first.move(MapSheetEvent.Close(first.sheet.selectionGeneration))
        val exit1 = requireNotNull(mapPanelExit(first.sheet, closed.sheet))
        // A public mirror refresh does not invalidate a still-closing selection.
        val emptyMirror = closed.publish(mirror(2, emptyList()))
        assertTrue(mapPanelExitIsCurrent(emptyMirror.sheet, exit1))
        assertTrue(mapPostPanelGrounded(true, emptyMirror.sheet, exit1))
        val reopened = closed.tap(MapMarkerTap(1, MapMarkerKey.Single(1)))
        assertTrue(mapPostPanelGrounded(true, reopened.sheet, exit1))
        assertFalse(mapCanFinishPanelExit(reopened.sheet, exit1, exit1.hiddenGeneration, 0f))
        val other = reopened.tap(MapMarkerTap(1, MapMarkerKey.Single(2)))
        assertEquals(2L, other.post!!.id)
        assertFalse(mapPanelExitIsCurrent(other.sheet, exit1))
        val close2 = other.move(MapSheetEvent.Back)
        val exit2 = requireNotNull(mapPanelExit(other.sheet, close2.sheet))
        assertFalse(mapCanFinishPanelExit(close2.sheet, exit1, exit1.hiddenGeneration, 0f))
        assertFalse(mapCanFinishPanelExit(close2.sheet, exit2, exit1.hiddenGeneration, 0f))
        assertTrue(mapCanFinishPanelExit(close2.sheet, exit2, exit2.hiddenGeneration, 0f))

        val cluster = other.tap(MapMarkerTap(1, MapMarkerKey.Cluster.of(listOf(3, 4))))
        assertFalse(mapPostPanelGrounded(true, cluster.sheet, exit1))
        val closeCluster = cluster.move(MapSheetEvent.Back)
        val exitCluster = requireNotNull(mapPanelExit(cluster.sheet, closeCluster.sheet))
        assertFalse(mapPostPanelGrounded(true, closeCluster.sheet, exitCluster))
        assertTrue(mapCanFinishPanelExit(closeCluster.sheet, exitCluster, exitCluster.hiddenGeneration, 0f))
    }

    @Test fun groundedGeometryConsumesSystemInsetInsideOnceAndNeverUsesHiddenAppNavReserve() {
        val browse = mapPanelLayout(800f, 100f, 24f, grounded = false)
        assertEquals(112f, browse.outerBottomDp, .001f)
        assertEquals(0f, browse.contentSystemInsetDp, .001f)
        assertEquals(122f, browse.controlsBottomBaseDp, .001f)
        assertEquals(624f, browse.fullHeightDp, .001f)

        for (system in listOf(0f, 24f, 48f)) {
            val detail = mapPanelLayout(800f, 100f, system, grounded = true)
            assertEquals(detail, mapPanelLayout(800f, 220f, system, grounded = true))
            assertEquals(0f, detail.outerBottomDp, .001f)
            assertEquals(system, detail.contentSystemInsetDp, .001f)
            assertEquals(22f, detail.controlsBottomBaseDp, .001f)
            assertEquals(724f, detail.fullHeightDp, .001f)
            assertTrue(detail.halfHeightDp >= system)
            assertTrue(detail.halfHeightDp <= detail.fullHeightDp)
        }
        val guided = mapPanelLayout(800f, 0f, 48f, grounded = false)
        assertEquals(12f, guided.outerBottomDp, .001f)
        assertEquals(0f, guided.contentSystemInsetDp, .001f)
        assertEquals(22f, guided.controlsBottomBaseDp, .001f)
    }

    @Test fun geometryRemainsFiniteBoundedInSmallWindowsAndDuringInsetChanges() {
        for (height in listOf(1f, 16f, 48f, 180f, 320f, 800f)) {
            for (reserve in listOf(0f, 90f, 160f, Float.NaN, -4f)) {
                for (system in listOf(0f, 24f, 48f, 300f, Float.POSITIVE_INFINITY)) {
                    for (grounded in listOf(false, true)) {
                        val layout = mapPanelLayout(height, reserve, system, grounded)
                        assertTrue(layout.outerBottomDp.isFinite() && layout.outerBottomDp >= 0f)
                        assertTrue(layout.contentSystemInsetDp.isFinite() && layout.contentSystemInsetDp >= 0f)
                        assertTrue(layout.halfHeightDp >= 1f && layout.halfHeightDp <= layout.fullHeightDp)
                        assertTrue(layout.fullHeightDp + layout.outerBottomDp <= height + .001f)
                        assertTrue(layout.contentSystemInsetDp < layout.halfHeightDp)
                        assertTrue(layout.controlsBottomBaseDp.isFinite() && layout.controlsBottomBaseDp >= 0f)
                        if (grounded) assertEquals(0f, layout.outerBottomDp, .001f)
                        else assertEquals(0f, layout.contentSystemInsetDp, .001f)
                    }
                }
            }
        }
    }

    @Test fun onlyCurrentActiveFeedOwnerCanHideNavAndOldDisposeCannotReleaseNewOwner() {
        val gate = MapFeedNavOwnerGate()
        val first = Any()
        val second = Any()
        assertFalse(gate.accepts(first, true))
        gate.claim(first)
        assertTrue(gate.accepts(first, true))
        assertFalse(gate.accepts(first, false))
        assertFalse(mapRootNavVisible(true, true))
        assertTrue(mapRootNavVisible(false, true)) // Camera/Profile are never hidden by stale Feed
        gate.claim(second)
        assertFalse(gate.release(first))
        assertFalse(gate.accepts(first, true))
        assertTrue(gate.accepts(second, true))
        assertTrue(gate.release(second))
        assertFalse(gate.accepts(second, true))
        assertTrue(mapRootNavVisible(true, false))
    }


    @Test fun mirrorSharedHardLimitAndIndependentWeightedLruDoNotReplayOldGeneration() {
        val budget = MapThumbMirrorBudget()
        fun key(i: Int) = MapThumbKey(origin + "static/uploads/p" + i + "_t.jpg", 96)
        assertFalse(budget.reserve(0, key(0)))
        budget.begin(5)
        assertTrue(budget.reserve(5, key(0)))
        assertFalse(budget.reserve(5, key(0)))
        for (i in 1 until 24) assertTrue(budget.reserve(5, key(i)))
        assertFalse(budget.reserve(5, key(24)))
        budget.begin(4)
        assertFalse(budget.reserve(5, key(24)))
        budget.begin(6)
        assertFalse(budget.reserve(5, key(0)))
        assertTrue(budget.reserve(6, key(0)))
        val cache = MapThumbLru<String, Int>(maxEntries = 2, maxBytes = 5) { it }
        cache.put("a", 2); cache.put("b", 2)
        assertEquals(2, cache.get("a"))
        cache.put("c", 2)
        assertNull(cache.get("b"))
        assertEquals(setOf("a", "c"), cache.keys())
        assertEquals(4L, cache.totalBytes())
        cache.put("a", 3)
        assertEquals(5L, cache.totalBytes())
        cache.put("oversize", 6)
        assertNull(cache.get("oversize"))
        cache.clear()
        assertEquals(0L, cache.totalBytes())
    }

    @Test fun closeRevokesSynchronouslyButAllSocketCleanupRunsOffCallerAndContinuesAfterFailure() {
        val lifetime = MapThumbnailLifetime()
        val caller = Thread.currentThread()
        val worker = AtomicReference<Thread>()
        val localClears = AtomicInteger()
        val actions = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val lockHeldByWorker = AtomicBoolean()
        val inline = AtomicBoolean()
        val cache = MapThumbLru<String, Int> { it }
        cache.put("cached", 1)
        val failed = mutableSetOf("failed")
        fun observeWorker() {
            if (Thread.currentThread() === caller) inline.set(true)
            if (Thread.holdsLock(lifetime.budgetLock)) lockHeldByWorker.set(true)
            actions.incrementAndGet()
        }
        try {
            assertTrue(lifetime.closeOnce({
                assertSame(caller, Thread.currentThread())
                assertTrue(Thread.holdsLock(lifetime.budgetLock))
                assertTrue(lifetime.closed)
                localClears.incrementAndGet()
                cache.clear()
                failed.clear()
            }, {
                observeWorker()
                worker.set(Thread.currentThread())
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                throw IOException("synthetic TLS cleanup failure")
            }, { observeWorker() }, { observeWorker(); completed.countDown() }))
            assertTrue(lifetime.closed)
            assertEquals(1, localClears.get())
            assertEquals(0L, cache.totalBytes())
            assertTrue(failed.isEmpty())
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertNotSame(caller, worker.get())
            // The disposal call returned even while the fake transport was blocked.
            assertEquals(1L, completed.count)
            assertFalse(lifetime.closeOnce({ fail("Duplicate logical close") }, { fail("Duplicate cleanup") }))
        } finally {
            release.countDown()
        }
        assertTrue(completed.await(5, TimeUnit.SECONDS))
        assertEquals(3, actions.get())
        assertFalse(inline.get())
        assertFalse(lockHeldByWorker.get())
    }

    @Test fun concurrentCloseClearsAndSchedulesCleanupOnlyOnce() {
        val lifetime = MapThumbnailLifetime()
        val callers = Executors.newFixedThreadPool(4)
        val start = CountDownLatch(1)
        val completed = CountDownLatch(1)
        val localClears = AtomicInteger()
        val actionCalls = AtomicInteger()
        val inline = AtomicBoolean()
        try {
            val outcomes = (1..12).map {
                callers.submit<Boolean> {
                    start.await(5, TimeUnit.SECONDS)
                    val caller = Thread.currentThread()
                    lifetime.closeOnce({ localClears.incrementAndGet() }, {
                        if (Thread.currentThread() === caller) inline.set(true)
                        actionCalls.incrementAndGet()
                        completed.countDown()
                    })
                }
            }
            start.countDown()
            assertEquals(1, outcomes.count { it.get(5, TimeUnit.SECONDS) })
            assertTrue(completed.await(5, TimeUnit.SECONDS))
            assertTrue(lifetime.closed)
            assertEquals(1, localClears.get())
            assertEquals(1, actionCalls.get())
            assertFalse(inline.get())
        } finally {
            start.countDown()
            callers.shutdownNow()
        }
    }

    @Test fun singleCallCancellationUsesTheSharedOffCallerSocketCleanup() {
        val caller = Thread.currentThread()
        val actual = AtomicReference<Thread>()
        val completed = CountDownLatch(1)
        scheduleMapThumbnailSocketCleanup({
            actual.set(Thread.currentThread())
            completed.countDown()
        })
        assertTrue(completed.await(5, TimeUnit.SECONDS))
        assertNotSame(caller, actual.get())
    }

    @Test fun cancelledSupersededAndClosedThumbnailRequestsCannotPassEitherWireGate() {
        val lifetime = MapThumbnailLifetime()
        val budget = MapThumbMirrorBudget()
        val active = AtomicBoolean(true)
        budget.begin(1L)
        val gate = MapThumbnailRequestGate {
            active.get() && !lifetime.closed && budget.isCurrent(1L)
        }
        val request = Request.Builder().url(origin + "static/uploads/p1_t.jpg").get()
            .tag(MapThumbnailRequestGate::class.java, gate).build()
        val application = mapThumbnailOfflineInterceptor { lifetime.closed }
        val network = mapThumbnailOfflineInterceptor { lifetime.closed }
        var applicationProceeds = 0
        var exchangeProceeds = 0
        fun chain(onProceed: (Request) -> Response) = object : Interceptor.Chain {
            override fun request() = request
            override fun proceed(request: Request): Response = onProceed(request)
            override fun connection(): Connection? = null
            override fun call(): Call = error("No real call")
            override fun connectTimeoutMillis() = 0
            override fun readTimeoutMillis() = 0
            override fun writeTimeoutMillis() = 0
            override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
            override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        }
        fun attempt(beforeExchange: () -> Unit = {}): Response = application.intercept(chain {
            assertSame(request, it)
            applicationProceeds++
            beforeExchange()
            network.intercept(chain { actual ->
                assertSame(request, actual)
                assertEquals("GET", actual.method)
                assertNull(actual.header("Authorization"))
                exchangeProceeds++
                Response.Builder().request(actual).protocol(Protocol.HTTP_1_1)
                    .code(204).message("synthetic only").build()
            })
        })
        assertEquals(204, attempt().code)
        assertEquals(1, applicationProceeds)
        assertEquals(1, exchangeProceeds)
        active.set(false)
        assertTrue(runCatching { attempt() }.exceptionOrNull() is IOException)
        assertEquals(1, applicationProceeds)
        active.set(true)
        assertTrue(runCatching { attempt { active.set(false) } }.exceptionOrNull() is IOException)
        assertEquals(2, applicationProceeds)
        assertEquals(1, exchangeProceeds)
        active.set(true)
        assertTrue(runCatching { attempt { budget.begin(2L) } }.exceptionOrNull() is IOException)
        assertEquals(3, applicationProceeds)
        assertEquals(1, exchangeProceeds)
        assertTrue(runCatching { attempt() }.exceptionOrNull() is IOException)
        assertEquals(3, applicationProceeds)
        // New mirror cannot make a terminal lifetime live again.
        assertTrue(lifetime.closeOnce({}))
        budget.begin(3L)
        assertTrue(runCatching { attempt() }.exceptionOrNull() is IOException)
        assertEquals(3, applicationProceeds)
        assertEquals(1, exchangeProceeds)
    }

    @Test fun actualLoaderCloseIsIdempotentAndCannotReopenOrApplyLateCacheState() = runBlocking {
        // Non-networkable source; even a broken guard cannot contact a real endpoint.
        val loader = MapThumbnailMarkerLoader("not-an-http-origin")
        val key = MapThumbKey("not-a-url", 96)
        loader.beginMirror(1L)
        loader.close()
        loader.close()
        loader.beginMirror(2L)
        assertNull(loader.load(1L, key))
        assertNull(loader.load(2L, key))
        assertNull(loader.cached(key))
        assertTrue(loader.cachedKeys().isEmpty())
        assertEquals(0L, loader.cacheVersion.value)
    }

}
