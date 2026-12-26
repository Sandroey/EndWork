package com.example.mpfor200.screens.map

import java.security.MessageDigest
import java.util.Collections
import kotlin.math.floor
import kotlin.math.hypot

internal const val MAX_PROJECTED_MAP_POSTS = 300
internal const val MAX_MAP_MARKER_GROUPS = 96
internal const val MAX_MAP_MARKER_PREVIEWS = 3

/** Already projected by a caller: no geographic coordinates, URLs, image bytes or SDK objects. */
internal data class ProjectedMapPost(
    val postId: Long, val xPx: Double, val yPx: Double, val thumbnailAvailable: Boolean
)

internal data class MapClusterInput(
    val mirrorGeneration: Long,
    val zoom: Double,
    val widthPx: Int,
    val heightPx: Int,
    val collisionDistancePx: Double
)

internal sealed interface MapMarkerKey {
    val stableId: String
    val postIds: List<Long>

    data class Single(val postId: Long) : MapMarkerKey {
        init { require(postId > 0) }
        override val stableId: String = "post:$postId"
        override val postIds: List<Long> = listOf(postId)
    }

    /** Identity is the full, immutable sorted set of members, independent of viewport/order/zoom. */
    class Cluster private constructor(members: List<Long>) : MapMarkerKey {
        override val postIds: List<Long> = Collections.unmodifiableList(ArrayList(members))
        override val stableId: String = "cluster:" + digest(postIds.joinToString(","))
        override fun equals(other: Any?): Boolean = other is Cluster && postIds == other.postIds
        override fun hashCode(): Int = postIds.hashCode()
        override fun toString(): String = "Cluster(stableId=$stableId, sampleCount=${postIds.size})"

        companion object {
            /** Useful when reconstructing a typed marker key from a validated set of public post IDs. */
            fun of(memberIds: List<Long>): Cluster {
                require(memberIds.size in 2..MAX_PROJECTED_MAP_POSTS)
                require(memberIds.all { it > 0 } && memberIds.distinct().size == memberIds.size)
                return Cluster(memberIds.sorted())
            }
        }
    }
}

private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") {
        ((it.toInt() and 0xff) + 0x100).toString(16).substring(1)
    }

internal data class MapMarkerPreview(val postId: Long, val hasThumbnail: Boolean)

/** Anchor is an actual member point; the caller can use that member's existing map position. */
internal data class MapMarkerGroup(
    val key: MapMarkerKey,
    val anchorPostId: Long,
    val anchorXPx: Double,
    val anchorYPx: Double,
    val previews: List<MapMarkerPreview>
) {
    val sampleCount: Int get() = key.postIds.size
    init {
        require(anchorPostId in key.postIds && anchorXPx.isFinite() && anchorYPx.isFinite())
        require(previews.size in 1..MAX_MAP_MARKER_PREVIEWS && previews.all { it.postId in key.postIds })
        require(previews.map(MapMarkerPreview::postId).distinct().size == previews.size)
    }
}

internal enum class MapClusterRejectReason { INVALID_VIEWPORT, INVALID_ZOOM, INVALID_MIRROR, INVALID_DISTANCE, TOO_MANY_SAMPLES }

internal sealed interface MapClusterResult {
    data class Rejected(val reason: MapClusterRejectReason) : MapClusterResult

    /**
     * All counts refer only to this supplied, projected sample, never a city/viewport total.
     * Conflicting samples are all rows for an ID with disagreeing valid projected positions.
     * Duplicate count covers the extra compatible one-ID rows, not conflicts or invalid rows.
     */
    data class Ready(
        val mirrorGeneration: Long,
        val zoomBucket: Int,
        val effectiveCollisionDistancePx: Double,
        val suppliedSampleCount: Int,
        val validUniqueCount: Int,
        val invalidSampleCount: Int,
        val duplicateSampleCount: Int,
        val conflictingPostIdCount: Int,
        val conflictingSampleCount: Int,
        val groups: List<MapMarkerGroup>
    ) : MapClusterResult {
        init {
            require(groups.size <= MAX_MAP_MARKER_GROUPS)
            require(groups.sumOf { it.sampleCount } == validUniqueCount)
            require(suppliedSampleCount == validUniqueCount + invalidSampleCount +
                duplicateSampleCount + conflictingSampleCount)
        }
    }
}

/**
 * Bounded screen-space clustering. Bucket adjacent cells together when their points overlap;
 * cap marker count by coarsening the distance, without silently dropping valid unique samples.
 * This does not load a thumbnail or infer any missing posts.
 */
internal object MapMarkerClusters {
    private const val MAX_VIEWPORT_PX = 32768
    private const val MAX_DISTANCE_PX = 65536.0

    fun cluster(input: MapClusterInput, samples: List<ProjectedMapPost>): MapClusterResult {
        if (samples.size > MAX_PROJECTED_MAP_POSTS) return rejected(MapClusterRejectReason.TOO_MANY_SAMPLES)
        if (input.mirrorGeneration <= 0) return rejected(MapClusterRejectReason.INVALID_MIRROR)
        if (!input.zoom.isFinite() || input.zoom !in 0.0..30.0) return rejected(MapClusterRejectReason.INVALID_ZOOM)
        if (input.widthPx !in 1..MAX_VIEWPORT_PX || input.heightPx !in 1..MAX_VIEWPORT_PX)
            return rejected(MapClusterRejectReason.INVALID_VIEWPORT)
        if (!input.collisionDistancePx.isFinite() || input.collisionDistancePx !in 1.0..MAX_DISTANCE_PX)
            return rejected(MapClusterRejectReason.INVALID_DISTANCE)

        val validRows = samples.filter { it.postId > 0 &&
            it.xPx.isFinite() && it.yPx.isFinite() &&
            it.xPx >= 0.0 && it.xPx < input.widthPx.toDouble() &&
            it.yPx >= 0.0 && it.yPx < input.heightPx.toDouble() }
        var duplicateCount = 0
        var conflictIds = 0
        var conflictSamples = 0
        val points = validRows.groupBy { it.postId }.toSortedMap().mapNotNull { (_, rows) ->
            val first = rows.first()
            if (rows.any { it.xPx != first.xPx || it.yPx != first.yPx }) {
                conflictIds++
                conflictSamples += rows.size
                null
            } else {
                duplicateCount += rows.size - 1
                first.copy(xPx = first.xPx + 0.0, yPx = first.yPx + 0.0,
                    thumbnailAvailable = rows.any { it.thumbnailAvailable })
            }
        }

        var effectiveDistance = input.collisionDistancePx
        var parts = components(points, effectiveDistance)
        // With bounded viewport and a minimum 1px distance, doubling terminates (upper limit
        // at the viewport diagonal clusters every eligible point together).
        val diagonal = hypot(input.widthPx.toDouble(), input.heightPx.toDouble())
        while (parts.size > MAX_MAP_MARKER_GROUPS && effectiveDistance < diagonal) {
            effectiveDistance = minOf(diagonal, effectiveDistance * 2.0)
            parts = components(points, effectiveDistance)
        }
        val groups = parts.map(::group).sortedBy { it.key.postIds.first() }
        return MapClusterResult.Ready(
            mirrorGeneration = input.mirrorGeneration,
            zoomBucket = floor(input.zoom * 2).toInt(),
            effectiveCollisionDistancePx = effectiveDistance,
            suppliedSampleCount = samples.size,
            validUniqueCount = points.size,
            invalidSampleCount = samples.size - validRows.size,
            duplicateSampleCount = duplicateCount,
            conflictingPostIdCount = conflictIds,
            conflictingSampleCount = conflictSamples,
            groups = Collections.unmodifiableList(groups)
        )
    }

    private fun rejected(reason: MapClusterRejectReason) = MapClusterResult.Rejected(reason)
    private data class Cell(val x: Int, val y: Int)

    private fun components(points: List<ProjectedMapPost>, distance: Double): List<List<ProjectedMapPost>> {
        if (points.isEmpty()) return emptyList()
        val parent = IntArray(points.size) { it }
        fun root(index: Int): Int {
            var rt = index
            while (parent[rt] != rt) rt = parent[rt]
            var at = index
            while (parent[at] != at) {
                val next = parent[at]
                parent[at] = rt
                at = next
            }
            return rt
        }
        fun unite(i: Int, j: Int) {
            val a = root(i)
            val b = root(j)
            if (a != b) parent[maxOf(a, b)] = minOf(a, b)
        }
        val limit = distance * distance
        val buckets = mutableMapOf<Cell, MutableList<Int>>()
        points.forEachIndexed { i, point ->
            val cell = Cell(floor(point.xPx / distance).toInt(), floor(point.yPx / distance).toInt())
            for (dy in -1..1) for (dx in -1..1) {
                buckets[Cell(cell.x + dx, cell.y + dy)]?.forEach { j ->
                    val other = points[j]
                    val x = point.xPx - other.xPx
                    val y = point.yPx - other.yPx
                    if (x * x + y * y <= limit) unite(i, j)
                }
            }
            buckets.getOrPut(cell) { mutableListOf() }.add(i)
        }
        return points.indices.groupBy { root(it) }.values.map { indexes -> indexes.map { points[it] } }
    }

    private fun group(points: List<ProjectedMapPost>): MapMarkerGroup {
        val members = points.sortedBy { it.postId }
        val ids = members.map { it.postId }
        val key = if (ids.size == 1) MapMarkerKey.Single(ids.single()) else MapMarkerKey.Cluster.of(ids)
        val meanX = members.sumOf { it.xPx } / members.size
        val meanY = members.sumOf { it.yPx } / members.size
        fun distanceSquared(p: ProjectedMapPost): Double {
            val dx = p.xPx - meanX
            val dy = p.yPx - meanY
            return dx * dx + dy * dy
        }
        val nearest = compareBy<ProjectedMapPost>({ distanceSquared(it) }, { it.postId })
        val anchor = members.minWithOrNull(nearest)!!
        val previews = members.sortedWith(compareByDescending<ProjectedMapPost> { it.thumbnailAvailable }.then(nearest))
            .take(MAX_MAP_MARKER_PREVIEWS).map { MapMarkerPreview(it.postId, it.thumbnailAvailable) }
        return MapMarkerGroup(key, anchor.postId, anchor.xPx, anchor.yPx, Collections.unmodifiableList(previews))
    }
}
