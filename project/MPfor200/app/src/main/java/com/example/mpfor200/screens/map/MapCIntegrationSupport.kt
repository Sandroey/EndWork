package com.example.mpfor200.screens.map

import com.example.mpfor200.server.MapPostResponse
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Collections
import java.net.URI
import kotlin.math.abs

/** Only samples that have been supplied to the current screen projection are eligible. */
internal data class MapProjectedPublicRow(val post: MapPostResponse, val projected: ProjectedMapPost)
internal data class MapMarkerTap(val generation: Long, val key: MapMarkerKey)

internal class MapPublishedMirror private constructor(
    val generation: Long,
    groups: List<MapMarkerGroup>,
    posts: Map<Long, MapPostResponse>
) {
    val groups: List<MapMarkerGroup> = Collections.unmodifiableList(ArrayList(groups))
    val postsById: Map<Long, MapPostResponse> = Collections.unmodifiableMap(LinkedHashMap(posts))
    init {
        require(generation > 0)
        require(this.groups.flatMap { it.key.postIds }.toSet() == postsById.keys)
    }

    fun group(key: MapMarkerKey): MapMarkerGroup? = groups.singleOrNull { it.key == key }
    fun members(key: MapMarkerKey): List<MapPostResponse>? = group(key)?.let {
        val items = it.key.postIds.mapNotNull(postsById::get)
        items.takeIf { rows -> rows.size == it.sampleCount }
    }

    fun onlyInstalled(keys: Set<String>): MapPublishedMirror {
        val installed = groups.filter { it.key.stableId in keys }
        val memberIds = installed.flatMap { it.key.postIds }.toSet()
        return MapPublishedMirror(generation, installed, postsById.filterKeys { it in memberIds })
    }

    /** Do not pass arbitrary positive IDs to the pure sheet reducer. */
    fun eventFor(tap: MapMarkerTap): MapSheetEvent? {
        if (tap.generation != generation || members(tap.key) == null) return null
        return when (val key = tap.key) {
            is MapMarkerKey.Single -> MapSheetEvent.TapPost(key.postId, generation)
            is MapMarkerKey.Cluster -> MapSheetEvent.TapCluster(key, generation)
        }
    }

    companion object {
        fun empty(generation: Long) = MapPublishedMirror(generation, emptyList(), emptyMap())

        fun from(input: MapClusterInput, result: MapClusterResult, rows: List<MapProjectedPublicRow>): MapPublishedMirror {
            val ready = result as? MapClusterResult.Ready ?: return empty(input.mirrorGeneration)
            if (ready.mirrorGeneration != input.mirrorGeneration) return empty(input.mirrorGeneration)
            val eligible = rows.filter {
                it.post.id > 0 && it.post.id == it.projected.postId &&
                    it.projected.xPx.isFinite() && it.projected.yPx.isFinite() &&
                    it.projected.xPx >= 0.0 && it.projected.xPx < input.widthPx &&
                    it.projected.yPx >= 0.0 && it.projected.yPx < input.heightPx
            }.groupBy { it.post.id }
            val byId = linkedMapOf<Long, MapPostResponse>()
            for (id in ready.groups.flatMap { it.key.postIds }) {
                // A compatible duplicate may have a thumbnail; select predictably from actual rows.
                val candidates = eligible[id].orEmpty()
                if (candidates.isEmpty() || candidates.any {
                        it.projected.xPx != candidates.first().projected.xPx ||
                            it.projected.yPx != candidates.first().projected.yPx
                    }) return empty(input.mirrorGeneration)
                val row = candidates.sortedWith(
                    compareByDescending<MapProjectedPublicRow> { it.projected.thumbnailAvailable }
                        .thenBy { it.post.thumbnail_url }.thenBy { it.post.location_name }
                        .thenBy { it.post.username }.thenBy { it.post.description }
                        .thenBy { it.post.latitude }.thenBy { it.post.longitude }.thenBy { it.post.like_count }
                ).first()
                byId[id] = row.post
            }
            return MapPublishedMirror(input.mirrorGeneration, ready.groups, byId)
        }
    }
}

internal data class MapCState(
    val sheet: MapSheetState = MapSheetReducer.initial(),
    val mirror: MapPublishedMirror? = null,
    val selected: List<MapPostResponse> = emptyList()
) {
    val post: MapPostResponse? get() = sheet.postScope?.let { scope ->
        selected.singleOrNull { it.id == scope.postId }
    }
    val clusterCurrent: Boolean get() {
        val scope = sheet.clusterScope ?: return false
        val members = mirror?.members(scope.key) ?: return false
        return members == selected && members.map { it.id } == scope.key.postIds
    }

    fun publish(next: MapPublishedMirror): MapCState {
        val transition = MapSheetReducer.reduce(sheet, MapSheetEvent.MirrorPublished(next.generation))
        return if (transition.handled) copy(sheet = transition.state, mirror = next) else this
    }

    fun tap(tap: MapMarkerTap): MapCState {
        val current = mirror ?: return this
        val event = current.eventFor(tap) ?: return this
        val members = current.members(tap.key) ?: return this
        // A user can explicitly reopen the same key after its public member snapshots changed.
        val base = if (sheet.clusterScope?.key == tap.key && !clusterCurrent)
            MapSheetReducer.reduce(sheet, MapSheetEvent.Close(sheet.selectionGeneration)).state else sheet
        val transition = MapSheetReducer.reduce(base, event)
        if (!transition.handled || transition.state == sheet) return this
        return copy(sheet = transition.state, selected = members.toList())
    }

    fun choose(scope: MapClusterSelectionScope, postId: Long): MapCState {
        if (sheet.clusterScope != scope || !clusterCurrent) return this
        val member = selected.singleOrNull { it.id == postId } ?: return this
        val transition = MapSheetReducer.reduce(sheet, MapSheetEvent.ChooseMember(scope, postId))
        return if (transition.handled) copy(sheet = transition.state, selected = listOf(member)) else this
    }

    fun move(event: MapSheetEvent): MapCState {
        if (event !is MapSheetEvent.Expand && event !is MapSheetEvent.Collapse &&
            event !is MapSheetEvent.Close && event != MapSheetEvent.Back) return this
        val transition = MapSheetReducer.reduce(sheet, event)
        return if (transition.handled) copy(sheet = transition.state,
            selected = if (transition.state.anchor == MapSheetAnchor.HIDDEN) emptyList() else selected) else this
    }
}

/** The outgoing panel is valid only for the Hidden generation that closed it. */
internal data class MapPanelExit(
    val hiddenGeneration: Long,
    val previous: MapSheetState
)

internal fun mapPanelExit(previous: MapSheetState, next: MapSheetState): MapPanelExit? =
    if (previous.anchor != MapSheetAnchor.HIDDEN && next.anchor == MapSheetAnchor.HIDDEN)
        MapPanelExit(next.selectionGeneration, previous) else null

internal fun mapPanelExitIsCurrent(current: MapSheetState, exit: MapPanelExit?): Boolean =
    exit != null && current.anchor == MapSheetAnchor.HIDDEN &&
        current.selectionGeneration == exit.hiddenGeneration

/** Only a concrete post in the main, root-hosted map occupies the bottom navigation area. */
internal fun mapPostPanelGrounded(rootHosted: Boolean, current: MapSheetState, exit: MapPanelExit?): Boolean =
    rootHosted && (current.postScope != null ||
        (mapPanelExitIsCurrent(current, exit) && exit?.previous?.postScope != null))

/** Stale animation completion must not show app navigation over a newly opened panel. */
internal fun mapCanFinishPanelExit(
    current: MapSheetState, exit: MapPanelExit?, expectedHiddenGeneration: Long, heightDp: Float
): Boolean = heightDp.isFinite() && heightDp <= 0f && mapPanelExitIsCurrent(current, exit) &&
    exit?.hiddenGeneration == expectedHiddenGeneration

internal data class MapPanelLayout(
    val outerBottomDp: Float,
    val contentSystemInsetDp: Float,
    val halfHeightDp: Float,
    val fullHeightDp: Float,
    val controlsBottomBaseDp: Float
)

/** One bottom inset: a grounded detail includes the system inset inside its surface. */
internal fun mapPanelLayout(
    viewportDp: Float, rootReservedDp: Float, systemInsetDp: Float, grounded: Boolean
): MapPanelLayout {
    val viewport = viewportDp.takeIf { it.isFinite() && it >= 1f } ?: 1f
    val inset = (if (grounded) systemInsetDp else rootReservedDp)
        .takeIf { it.isFinite() && it >= 0f }?.coerceAtMost(viewport - 1f) ?: 0f
    val outerBottom = if (grounded) 0f else (inset + 12f).coerceAtMost(viewport - 1f)
    val innerBottom = if (grounded) inset else 0f
    // Retain the original 48%/minimum/near-full body anchors.
    val available = (viewport - inset - 12f).coerceAtLeast(1f)
    val maxBody = (available - 64f).coerceAtLeast(minOf(available, 242f)).coerceAtMost(available)
    val halfBody = (available * .48f).coerceAtLeast(minOf(maxBody, 242f)).coerceAtMost(maxBody)
    val maxSurface = (viewport - outerBottom).coerceAtLeast(1f)
    return MapPanelLayout(
        outerBottom, innerBottom,
        (halfBody + innerBottom).coerceAtMost(maxSurface),
        (maxBody + innerBottom).coerceAtMost(maxSurface),
        if (grounded) 22f else inset + 22f
    )
}

/** AppRoot navigation is owned by the currently composed Feed instance, never an old exit. */
internal class MapFeedNavOwnerGate {
    private var active: Any? = null

    fun claim(owner: Any) { active = owner }

    fun accepts(owner: Any, feedActive: Boolean): Boolean = feedActive && active === owner

    fun release(owner: Any): Boolean {
        if (active !== owner) return false
        active = null
        return true
    }
}

internal fun mapRootNavVisible(feedActive: Boolean, hideForPost: Boolean): Boolean =
    !feedActive || !hideForPost


/** Net travel, not individual animation-frame deltas; clusters cannot expand into a post by dragging. */
internal fun mapSheetDragEvent(
    sheet: MapSheetState, deltaDp: Float, travelDp: Float, cancelled: Boolean = false
): MapSheetEvent? {
    if (cancelled || !deltaDp.isFinite() || !travelDp.isFinite() || travelDp <= 0f ||
        sheet.anchor == MapSheetAnchor.HIDDEN) return null
    val threshold = (travelDp * 0.25f).coerceIn(28f, 80f)
    if (abs(deltaDp) < threshold) return null
    return if (deltaDp > 0f) MapSheetEvent.Collapse(sheet.selectionGeneration)
    else if (sheet.anchor == MapSheetAnchor.HALF && sheet.postScope != null)
        MapSheetEvent.Expand(sheet.selectionGeneration) else null
}

internal const val MAP_THUMB_MAX_NEW_PER_MIRROR = 24
internal const val MAP_THUMB_MAX_CACHE_ENTRIES = 48
internal const val MAP_THUMB_MAX_CACHE_BYTES = 4 * 1024 * 1024

/** An actual returned server thumbnail, never an inferred original/thumbnail pair or arbitrary host. */
internal fun publicMapThumbnailUrl(raw: String, configuredOrigin: String): String? {
    val base = configuredOrigin.toHttpUrlOrNull() ?: return null
    val value = raw.trim()
    if (value.isEmpty() || value.length > 1024) return null
    val suppliedPath = runCatching { URI(value).rawPath }.getOrNull() ?: return null
    val parsed = when {
        value.startsWith("/static/uploads/") -> base.resolve(value)
        value.startsWith("static/uploads/") -> base.resolve("/$value")
        value.startsWith("https://") || value.startsWith("http://") -> value.toHttpUrlOrNull()
        else -> null
    } ?: return null
    if (parsed.scheme != base.scheme || parsed.host != base.host || parsed.port != base.port ||
        parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
        parsed.query != null || parsed.fragment != null ||
        (if (suppliedPath.startsWith("/")) suppliedPath else "/$suppliedPath") != parsed.encodedPath) return null
    val file = parsed.pathSegments.singleOrNull { it.endsWith("_t.jpg") } ?: return null
    if (!file.matches(Regex("[A-Za-z0-9_-]{1,128}_t\\.jpg")) ||
        parsed.encodedPath != "/static/uploads/$file") return null
    return parsed.toString()
}

/** Existing public post-detail images are only used after an explicit same-post selection/expansion. */
internal fun publicMapDetailUrl(raw: String, configuredOrigin: String): String? {
    val base = configuredOrigin.toHttpUrlOrNull() ?: return null
    val value = raw.trim()
    if (value.isEmpty() || value.length > 1024) return null
    val suppliedPath = runCatching { URI(value).rawPath }.getOrNull() ?: return null
    val parsed = when {
        value.startsWith("/static/uploads/") -> base.resolve(value)
        value.startsWith("static/uploads/") -> base.resolve("/$value")
        value.startsWith("https://") || value.startsWith("http://") -> value.toHttpUrlOrNull()
        else -> null
    } ?: return null
    if (parsed.scheme != base.scheme || parsed.host != base.host || parsed.port != base.port ||
        parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
        parsed.query != null || parsed.fragment != null ||
        (if (suppliedPath.startsWith("/")) suppliedPath else "/$suppliedPath") != parsed.encodedPath) return null
    val file = parsed.pathSegments.lastOrNull() ?: return null
    return parsed.toString().takeIf {
        file.matches(Regex("[A-Za-z0-9_-]{1,160}\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE)) &&
            parsed.encodedPath == "/static/uploads/$file"
    }
}

internal data class MapThumbKey(val url: String, val edgePx: Int) {
    init { require(edgePx in 1..192) }
}

/** Per-mirror priority is screen-center first, cache hits are not new requests. */
internal fun mapThumbRequestPlan(
    mirror: MapPublishedMirror, widthPx: Int, heightPx: Int,
    keyForPost: (MapPostResponse) -> MapThumbKey?, cached: Set<MapThumbKey>
): List<MapThumbKey> = mirror.groups.sortedWith(compareBy<MapMarkerGroup> {
    val x = it.anchorXPx - widthPx / 2.0
    val y = it.anchorYPx - heightPx / 2.0
    x * x + y * y
}.thenBy { it.key.stableId }).asSequence()
    .flatMap { it.previews.asSequence() }
    .filter { it.hasThumbnail }
    .mapNotNull { mirror.postsById[it.postId]?.let(keyForPost) }
    .distinct().filterNot { it in cached }.take(MAP_THUMB_MAX_NEW_PER_MIRROR).toList()

/** Shared hard limit for marker and selected-card requests, separate from bitmap/cache sizes. */
internal class MapThumbMirrorBudget(private val limit: Int = MAP_THUMB_MAX_NEW_PER_MIRROR) {
    private var generation = 0L
    private val requested = linkedSetOf<MapThumbKey>()
    init { require(limit > 0) }
    @Synchronized fun begin(next: Long) {
        if (next > generation) { generation = next; requested.clear() }
    }
    @Synchronized fun isCurrent(expected: Long): Boolean = expected > 0 && expected == generation
    @Synchronized fun reserve(expected: Long, key: MapThumbKey): Boolean =
        expected > 0 && expected == generation && requested.size < limit && requested.add(key)
}

/** Independent memory budget: never equate marker-group count with thumbnail cache capacity. */
internal class MapThumbLru<K, V>(
    private val maxEntries: Int = MAP_THUMB_MAX_CACHE_ENTRIES,
    private val maxBytes: Int = MAP_THUMB_MAX_CACHE_BYTES,
    private val weight: (V) -> Int
) {
    private val values = LinkedHashMap<K, V>(16, 0.75f, true)
    private var bytes = 0L
    init { require(maxEntries > 0 && maxBytes > 0) }

    @Synchronized fun get(key: K): V? = values[key]
    @Synchronized fun keys(): Set<K> = values.keys.toSet()
    @Synchronized fun totalBytes(): Long = bytes
    @Synchronized fun put(key: K, value: V) {
        val size = weight(value)
        if (size <= 0 || size > maxBytes) return
        values.remove(key)?.let { bytes -= weight(it) }
        values[key] = value
        bytes += size
        while (values.size > maxEntries || bytes > maxBytes) {
            val iterator = values.entries.iterator()
            val oldest = iterator.next()
            bytes -= weight(oldest.value)
            iterator.remove()
        }
    }
    @Synchronized fun clear() { values.clear(); bytes = 0 }
}
