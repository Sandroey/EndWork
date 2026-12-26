package com.example.mpfor200.screens.map

import org.junit.Assert.*
import org.junit.Test

class MapInteractionPolicyTest {
    private fun apply(state: MapSheetState, event: MapSheetEvent) = MapSheetReducer.reduce(state, event)
    private fun publish(state: MapSheetState = MapSheetReducer.initial(), generation: Long = 1) =
        apply(state, MapSheetEvent.MirrorPublished(generation)).state
    private fun ready(input: MapClusterInput, rows: List<ProjectedMapPost>) =
        MapMarkerClusters.cluster(input, rows) as MapClusterResult.Ready
    private fun point(id: Long, x: Double, y: Double, thumb: Boolean = true) =
        ProjectedMapPost(id, x, y, thumb)
    private val viewport = MapClusterInput(1, 12.0, 800, 600, 64.0)

    @Test fun initialAndMirrorUpdatesDoNotSelectOrConsumeOuterBack() {
        val initial = MapSheetReducer.initial()
        assertEquals(MapSheetAnchor.HIDDEN, initial.anchor)
        assertNull(initial.postScope)
        assertFalse(apply(initial, MapSheetEvent.Back).handled)
        val mirrored = publish(initial, 1)
        assertEquals(MapSheetAnchor.HIDDEN, mirrored.anchor)
        assertNull(mirrored.target)
        assertEquals(0L, mirrored.selectionGeneration)
        assertFalse(apply(mirrored, MapSheetEvent.MirrorPublished(1)).handled)
        assertFalse(apply(mirrored, MapSheetEvent.MirrorPublished(-1)).handled)
        assertFalse(apply(mirrored, MapSheetEvent.TapPost(7, 0)).handled)
        assertFalse(apply(mirrored, MapSheetEvent.TapPost(-1, 1)).handled)
    }

    @Test fun samePostAndAnchorChangesKeepExactDetailScopeUntilHidden() {
        val half = apply(publish(), MapSheetEvent.TapPost(7, 1)).state
        assertEquals(MapSheetAnchor.HALF, half.anchor)
        val scope = requireNotNull(half.postScope)
        assertEquals(7L, scope.postId)
        val expanded = apply(half, MapSheetEvent.Expand(scope.selectionGeneration)).state
        assertEquals(MapSheetAnchor.EXPANDED, expanded.anchor)
        assertTrue(expanded.accepts(scope))
        val same = apply(expanded, MapSheetEvent.TapPost(7, 1))
        assertTrue(same.handled)
        assertSame(expanded, same.state)
        val down = apply(expanded, MapSheetEvent.Back).state
        assertEquals(MapSheetAnchor.HALF, down.anchor)
        assertTrue(down.accepts(scope))
        val hidden = apply(down, MapSheetEvent.Collapse(scope.selectionGeneration)).state
        assertEquals(MapSheetAnchor.HIDDEN, hidden.anchor)
        assertFalse(hidden.accepts(scope))
        assertFalse(apply(hidden, MapSheetEvent.Back).handled)
        val reopened = apply(hidden, MapSheetEvent.TapPost(7, 1)).state
        assertNotEquals(scope, reopened.postScope)
        assertFalse(reopened.accepts(scope))
    }

    @Test fun newerMirrorPreservesSelectedPostButRejectsOldMarkersAndOldGestures() {
        val a = apply(publish(), MapSheetEvent.TapPost(1, 1)).state
        val aScope = requireNotNull(a.postScope)
        val mirrored = publish(a, 3)
        assertTrue(mirrored.accepts(aScope))
        assertFalse(apply(mirrored, MapSheetEvent.TapPost(2, 1)).handled)
        assertFalse(apply(mirrored, MapSheetEvent.MirrorPublished(2)).handled)
        assertSame(mirrored, apply(mirrored, MapSheetEvent.TapPost(1, 3)).state)
        val b = apply(mirrored, MapSheetEvent.TapPost(2, 3)).state
        assertFalse(b.accepts(aScope))
        assertFalse(apply(b, MapSheetEvent.Expand(aScope.selectionGeneration)).handled)
        assertFalse(apply(b, MapSheetEvent.Close(aScope.selectionGeneration)).handled)
        val bScope = requireNotNull(b.postScope)
        val closed = apply(b, MapSheetEvent.Close(bScope.selectionGeneration)).state
        assertEquals(MapSheetAnchor.HIDDEN, closed.anchor)
        assertFalse(closed.accepts(bScope))
    }

    @Test fun clusterOpensMemberListAndOnlyExplicitValidCurrentMemberOpensPost() {
        val key = MapMarkerKey.Cluster.of(listOf(9, 2, 7))
        val half = apply(publish(), MapSheetEvent.TapCluster(key, 1)).state
        assertEquals(MapSheetAnchor.HALF, half.anchor)
        assertNull(half.postScope)
        val list = requireNotNull(half.clusterScope)
        assertEquals(listOf(2L, 7L, 9L), list.key.postIds)
        assertFalse(apply(half, MapSheetEvent.Expand(list.selectionGeneration)).handled)
        assertFalse(apply(half, MapSheetEvent.ChooseMember(list, 10)).handled)
        val mirrored = publish(half, 2)
        assertEquals(list, mirrored.clusterScope)
        val member = apply(mirrored, MapSheetEvent.ChooseMember(list, 7)).state
        assertEquals(MapSheetAnchor.HALF, member.anchor)
        assertEquals(7L, member.postScope?.postId)
        assertNull(member.clusterScope)
        assertFalse(apply(member, MapSheetEvent.ChooseMember(list, 2)).handled)
    }

    @Test fun exhaustedSelectionGenerationCanHideButCannotWrapOrReopen() {
        val ready = apply(publish(), MapSheetEvent.TapPost(1, 1)).state
            .copy(selectionGeneration = Long.MAX_VALUE)
        val hidden = apply(ready, MapSheetEvent.Close(Long.MAX_VALUE)).state
        assertNull(hidden.target)
        assertEquals(Long.MAX_VALUE, hidden.selectionGeneration)
        assertFalse(apply(hidden, MapSheetEvent.TapPost(2, 1)).handled)
    }

    @Test fun clustersOverlapAcrossGridBoundaryAndAreOrderIndependent() {
        val rows = listOf(point(2, 65.0, 30.0), point(1, 63.0, 30.0),
            point(3, 360.0, 250.0), point(4, 390.0, 400.0))
        val first = ready(viewport, rows)
        val reversed = ready(viewport, rows.reversed())
        assertEquals(first, reversed)
        assertEquals(4, first.validUniqueCount)
        assertEquals(3, first.groups.size)
        val cluster = first.groups.first()
        assertEquals(listOf(1L, 2L), cluster.key.postIds)
        assertEquals(1L, cluster.anchorPostId)
        assertEquals(2, cluster.sampleCount)
        val newerMirrorZoom = ready(viewport.copy(mirrorGeneration = 2, zoom = 13.0), rows)
        assertEquals(first.groups.map { it.key.stableId }, newerMirrorZoom.groups.map { it.key.stableId })
        assertNotEquals(first.zoomBucket, newerMirrorZoom.zoomBucket)
    }

    @Test fun repeatedIdsAreDeduplicatedAndConflictingPositionsAreDropped() {
        val rows = listOf(point(1, 25.0, 25.0, false), point(1, 25.0, 25.0),
            point(2, 30.0, 30.0), point(2, 300.0, 300.0),
            point(3, -1.0, 20.0), point(4, 800.0, 12.0),
            point(5, Double.NaN, 28.0), point(0, 5.0, 5.0), point(6, 300.0, 300.0, false))
        val result = ready(viewport, rows)
        assertEquals(9, result.suppliedSampleCount)
        assertEquals(2, result.validUniqueCount)
        assertEquals(4, result.invalidSampleCount)
        assertEquals(1, result.duplicateSampleCount)
        assertEquals(1, result.conflictingPostIdCount)
        assertEquals(2, result.conflictingSampleCount)
        assertEquals(listOf(1L, 6L), result.groups.flatMap { it.key.postIds })
        assertTrue(result.groups.first().previews.single().hasThumbnail)
        assertFalse(result.groups.last().previews.single().hasThumbnail)
        assertEquals(result, ready(viewport, rows.reversed()))
    }

    @Test fun countsAllValidSamplesUnderMarkerBudgetRatherThanDroppingGroups() {
        val grid = (0 until 300).map { i ->
            point(i.toLong() + 1L, 50.0 + (i % 20) * 100.0, 50.0 + (i / 20) * 100.0)
        }
        val input = viewport.copy(widthPx = 2200, heightPx = 1700, collisionDistancePx = 10.0)
        val result = ready(input, grid)
        assertTrue(result.groups.size <= MAX_MAP_MARKER_GROUPS)
        assertTrue(result.effectiveCollisionDistancePx > input.collisionDistancePx)
        assertEquals(300, result.validUniqueCount)
        assertEquals(300, result.groups.sumOf { it.sampleCount })
        assertEquals((1L..300L).toList(), result.groups.flatMap { it.key.postIds }.sorted())
        assertEquals(result, ready(input, grid.reversed()))
    }

    @Test fun representativeSlotsAreBoundedAndIncludeExplicitPlaceholders() {
        val rows = (1L..5L).map { point(it, 10.0, 10.0, it == 2L || it == 5L) }
        val group = ready(viewport, rows).groups.single()
        assertEquals(5, group.sampleCount)
        assertEquals(3, group.previews.size)
        assertEquals(listOf(2L, 5L), group.previews.filter { it.hasThumbnail }.map { it.postId })
        assertEquals(1, group.previews.count { !it.hasThumbnail })
        assertEquals(1L, group.anchorPostId)
        val noThumbnails = ready(viewport, rows.map { it.copy(thumbnailAvailable = false) }).groups.single()
        assertEquals(3, noThumbnails.previews.size)
        assertTrue(noThumbnails.previews.none { it.hasThumbnail })
        assertEquals(group.key, noThumbnails.key)
    }

    @Test fun badInputRejectedAndEmptyVisibleSampleClearsOldGroups() {
        val normal = listOf(point(1, 10.0, 10.0))
        assertEquals(MapClusterResult.Rejected(MapClusterRejectReason.INVALID_VIEWPORT),
            MapMarkerClusters.cluster(viewport.copy(widthPx = 0), normal))
        assertEquals(MapClusterResult.Rejected(MapClusterRejectReason.INVALID_DISTANCE),
            MapMarkerClusters.cluster(viewport.copy(collisionDistancePx = Double.POSITIVE_INFINITY), normal))
        assertEquals(MapClusterResult.Rejected(MapClusterRejectReason.INVALID_ZOOM),
            MapMarkerClusters.cluster(viewport.copy(zoom = Double.NaN), normal))
        assertEquals(MapClusterResult.Rejected(MapClusterRejectReason.INVALID_MIRROR),
            MapMarkerClusters.cluster(viewport.copy(mirrorGeneration = 0), normal))
        assertEquals(MapClusterResult.Rejected(MapClusterRejectReason.TOO_MANY_SAMPLES),
            MapMarkerClusters.cluster(viewport, List(301) { point(it.toLong() + 1, 10.0, 10.0) }))
        val empty = ready(viewport, emptyList())
        assertEquals(0, empty.suppliedSampleCount)
        assertTrue(empty.groups.isEmpty())
    }

    @Test fun markerKeyStoresImmutableCanonicalMembers() {
        val input = mutableListOf(13L, 5L, 8L)
        val key = MapMarkerKey.Cluster.of(input)
        input.clear()
        assertEquals(listOf(5L, 8L, 13L), key.postIds)
        assertEquals(MapMarkerKey.Cluster.of(listOf(8L, 13L, 5L)), key)
        assertEquals(MapMarkerKey.Cluster.of(listOf(8L, 13L, 5L)).stableId, key.stableId)
        assertNotEquals(MapMarkerKey.Cluster.of(listOf(8L, 13L)), key)
    }
}
