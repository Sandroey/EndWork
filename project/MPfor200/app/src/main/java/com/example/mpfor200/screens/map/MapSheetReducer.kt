package com.example.mpfor200.screens.map

/** A map detail sheet is independent of the root navigation and of any data loader. */
internal enum class MapSheetAnchor { HIDDEN, HALF, EXPANDED }

/** Mirror means the current published marker snapshot, not a proof that a post still exists. */
internal sealed interface MapSheetTarget {
    val selectedAtMirror: Long

    data class Post(val postId: Long, override val selectedAtMirror: Long) : MapSheetTarget {
        init { require(postId > 0 && selectedAtMirror > 0) }
    }
    data class Cluster(val key: MapMarkerKey.Cluster, override val selectedAtMirror: Long) : MapSheetTarget {
        init { require(selectedAtMirror > 0) }
    }
}

/** Use the frozen token for detail results; a newer viewport alone does not invalidate this post. */
internal data class MapPostSelectionScope(
    val postId: Long, val selectionGeneration: Long, val selectedAtMirror: Long
)

internal data class MapClusterSelectionScope(
    val key: MapMarkerKey.Cluster, val selectionGeneration: Long, val selectedAtMirror: Long
)

internal data class MapSheetState(
    val anchor: MapSheetAnchor = MapSheetAnchor.HIDDEN,
    val target: MapSheetTarget? = null,
    val selectionGeneration: Long = 0,
    val mirrorGeneration: Long = 0
) {
    init {
        require(selectionGeneration >= 0 && mirrorGeneration >= 0)
        require((anchor == MapSheetAnchor.HIDDEN) == (target == null))
        require(target == null || (selectionGeneration > 0 && target.selectedAtMirror <= mirrorGeneration))
        require(anchor != MapSheetAnchor.EXPANDED || target is MapSheetTarget.Post)
    }

    val postScope: MapPostSelectionScope?
        get() = (target as? MapSheetTarget.Post)?.let {
            MapPostSelectionScope(it.postId, selectionGeneration, it.selectedAtMirror)
        }

    val clusterScope: MapClusterSelectionScope?
        get() = (target as? MapSheetTarget.Cluster)?.let {
            MapClusterSelectionScope(it.key, selectionGeneration, it.selectedAtMirror)
        }

    fun accepts(scope: MapPostSelectionScope): Boolean = postScope == scope
}

internal sealed interface MapSheetEvent {
    data class MirrorPublished(val generation: Long) : MapSheetEvent
    data class TapPost(val postId: Long, val mirrorGeneration: Long) : MapSheetEvent
    data class TapCluster(val key: MapMarkerKey.Cluster, val mirrorGeneration: Long) : MapSheetEvent
    data class ChooseMember(val scope: MapClusterSelectionScope, val postId: Long) : MapSheetEvent
    data class Expand(val expectedSelectionGeneration: Long) : MapSheetEvent
    /** Step down exactly one anchor; a half sheet can be fully hidden. */
    data class Collapse(val expectedSelectionGeneration: Long) : MapSheetEvent
    data class Close(val expectedSelectionGeneration: Long) : MapSheetEvent
    data object Back : MapSheetEvent
}

internal data class MapSheetTransition(val state: MapSheetState, val handled: Boolean)

/**
 * Pure, deterministic state reducer. No automatic nearest selection, fetch, navigation or SDK.
 * Viewport generations reject old marker taps; a chosen post is independent of panning.
 * Anchor changes preserve the selection scope, so they do not request another detail load.
 */
internal object MapSheetReducer {
    fun initial() = MapSheetState()

    fun reduce(state: MapSheetState, event: MapSheetEvent): MapSheetTransition = when (event) {
        is MapSheetEvent.MirrorPublished -> {
            if (event.generation <= state.mirrorGeneration) unchanged(state, false)
            else MapSheetTransition(state.copy(mirrorGeneration = event.generation), true)
        }
        is MapSheetEvent.TapPost -> {
            if (event.postId <= 0 || !matchesMirror(state, event.mirrorGeneration)) unchanged(state, false)
            else if (state.postScope?.postId == event.postId) unchanged(state, true)
            else select(state, MapSheetTarget.Post(event.postId, event.mirrorGeneration))
        }
        is MapSheetEvent.TapCluster -> {
            if (!matchesMirror(state, event.mirrorGeneration)) unchanged(state, false)
            else if (state.clusterScope?.key == event.key) unchanged(state, true)
            else select(state, MapSheetTarget.Cluster(event.key, event.mirrorGeneration))
        }
        is MapSheetEvent.ChooseMember -> {
            val current = state.clusterScope
            if (current == null || current != event.scope || event.postId !in current.key.postIds)
                unchanged(state, false)
            else select(state, MapSheetTarget.Post(event.postId, current.selectedAtMirror))
        }
        is MapSheetEvent.Expand -> {
            if (!matchesSelection(state, event.expectedSelectionGeneration) ||
                state.target !is MapSheetTarget.Post) unchanged(state, false)
            else if (state.anchor == MapSheetAnchor.EXPANDED) unchanged(state, true)
            else MapSheetTransition(state.copy(anchor = MapSheetAnchor.EXPANDED), true)
        }
        is MapSheetEvent.Collapse -> {
            if (!matchesSelection(state, event.expectedSelectionGeneration)) unchanged(state, false)
            else stepDown(state)
        }
        is MapSheetEvent.Close -> {
            if (!matchesSelection(state, event.expectedSelectionGeneration)) unchanged(state, false)
            else hide(state)
        }
        MapSheetEvent.Back -> stepDown(state)
    }

    private fun matchesMirror(state: MapSheetState, generation: Long) =
        generation > 0 && generation == state.mirrorGeneration

    private fun matchesSelection(state: MapSheetState, generation: Long) =
        state.target != null && state.selectionGeneration == generation

    private fun select(state: MapSheetState, target: MapSheetTarget): MapSheetTransition {
        if (state.selectionGeneration == Long.MAX_VALUE) return unchanged(state, false)
        return MapSheetTransition(state.copy(
            anchor = MapSheetAnchor.HALF,
            target = target,
            selectionGeneration = state.selectionGeneration + 1
        ), true)
    }

    private fun stepDown(state: MapSheetState): MapSheetTransition = when (state.anchor) {
        MapSheetAnchor.HIDDEN -> unchanged(state, false)
        MapSheetAnchor.HALF -> hide(state)
        MapSheetAnchor.EXPANDED -> MapSheetTransition(state.copy(anchor = MapSheetAnchor.HALF), true)
    }

    private fun hide(state: MapSheetState): MapSheetTransition {
        // Even at an exhausted generation the sheet can close safely; new selections fail closed.
        val generation = if (state.selectionGeneration == Long.MAX_VALUE) Long.MAX_VALUE
            else state.selectionGeneration + 1
        return MapSheetTransition(state.copy(
            anchor = MapSheetAnchor.HIDDEN, target = null, selectionGeneration = generation
        ), true)
    }

    private fun unchanged(state: MapSheetState, handled: Boolean) = MapSheetTransition(state, handled)
}
