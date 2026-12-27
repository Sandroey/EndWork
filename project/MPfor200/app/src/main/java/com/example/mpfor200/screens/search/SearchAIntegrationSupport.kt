package com.example.mpfor200.screens.search

import com.example.mpfor200.screens.map.MapThumbKey
import com.example.mpfor200.screens.map.publicMapThumbnailUrl
import com.example.mpfor200.screens.vision.LOCAL_LABEL_MAX_DEVICE_KEYS
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.screens.vision.LocalLabelBucket
import com.example.mpfor200.screens.vision.LocalLabelCatalogResult
import com.example.mpfor200.screens.vision.LocalLabelMapper
import com.example.mpfor200.screens.vision.LocalPhotoTopic
import com.example.mpfor200.screens.vision.LocalTopicBucket
import com.example.mpfor200.server.SearchPlaceItem
import com.example.mpfor200.server.SearchSuggestItem

internal enum class SearchAPublicKind(val title: String) {
    COMBINED("综合"), PEOPLE("用户"), PLACES("地点");

    companion object {
        fun fromTitle(title: String) = entries.firstOrNull { it.title == title } ?: COMBINED
    }
}

/** Public discovery keywords, not an inferred label taxonomy or a public count source. */
internal val searchAPhotoTopicRows = listOf(
    listOf("人像", "风景", "建筑", "街拍", "夜景", "光影"),
    listOf("静物", "美食", "动物", "微距", "运动", "自然")
)

internal const val SEARCH_A_PUBLIC_LIMIT = 20

internal fun searchAHotItems(items: List<SearchSuggestItem>): List<SearchSuggestItem> =
    items.asSequence().filter {
        (it.type == "style" || it.type == "place") && it.text.isNotBlank() && it.count >= 0
    }.distinctBy { it.type to it.text }.take(SEARCH_A_PUBLIC_LIMIT).toList()

internal fun searchACityItems(items: List<SearchPlaceItem>): List<SearchPlaceItem> =
    items.asSequence().filter { it.kind == "city" && it.name.isNotBlank() && it.post_count >= 0 }
        .distinctBy { it.name }.take(SEARCH_A_PUBLIC_LIMIT).toList()

/** In-memory observation stamp, including observed A -> B -> A account changes. */
internal class SearchAccountStamp internal constructor(
    private val token: String, private val userId: Long, val epoch: Long
) {
    internal fun matches(token: String, userId: Long) = this.token == token && this.userId == userId
    override fun toString() = "SearchAccountStamp(redacted)"
}

internal class SearchAccountEpoch {
    private var tick = 0L
    private var previous: SearchAccountStamp? = null
    @Synchronized fun observe(token: String, userId: Long): SearchAccountStamp {
        previous?.let { if (it.matches(token, userId)) return it }
        return SearchAccountStamp(token, userId, ++tick).also { previous = it }
    }
}

/** Freeze the exact public query, tab, city, account observation and route generation. */
internal data class SearchPublicRequest(
    val generation: Long,
    val query: String,
    val kind: SearchAPublicKind,
    val city: String?,
    val account: SearchAccountStamp
) {
    val blank: Boolean get() = query.isBlank() && city.isNullOrBlank()
    val landing: Boolean get() = blank && kind != SearchAPublicKind.PLACES
    val discovery: Boolean get() = blank && kind == SearchAPublicKind.COMBINED
    override fun toString() = "SearchPublicRequest(redacted)"
}

internal fun searchAAccepts(issued: SearchPublicRequest, current: SearchPublicRequest) = issued == current

internal fun searchACanApplyPage(
    issued: SearchPublicRequest,
    current: SearchPublicRequest,
    loaded: SearchPublicRequest?,
    currentPage: Int,
    requestedPage: Int
) = searchAAccepts(issued, current) && loaded == issued &&
    issued.kind == SearchAPublicKind.COMBINED && !issued.landing &&
    currentPage >= 1 && requestedPage.toLong() == currentPage.toLong() + 1

internal const val SEARCH_A_LATEST_LIMIT = 6

internal enum class SearchLandingStatus { LOADING, READY, EMPTY, UNAVAILABLE }
internal enum class SearchLandingSection { HOT, CITIES, LATEST }

internal fun searchALandingAllows(issued: SearchPublicRequest, section: SearchLandingSection): Boolean =
    issued.landing && (section == SearchLandingSection.HOT || issued.discovery)

/** Explicit retry is scoped to one currently failed public section, without changing the route. */
internal fun searchACanRetryLanding(
    issued: SearchPublicRequest, current: SearchPublicRequest,
    section: SearchLandingSection, status: SearchLandingStatus
): Boolean = searchAAccepts(issued, current) && searchALandingAllows(issued, section) &&
    status == SearchLandingStatus.UNAVAILABLE

/** A failed request is distinct from a successful response containing no eligible rows. */
internal fun searchALandingStatus(resultCount: Int?): SearchLandingStatus = when {
    resultCount == null || resultCount < 0 -> SearchLandingStatus.UNAVAILABLE
    resultCount == 0 -> SearchLandingStatus.EMPTY
    else -> SearchLandingStatus.READY
}

/** Only the minimum actual public card fields; no coordinates, private URI or original image. */
internal data class SearchLatestPublicPost(
    val id: Long,
    val description: String,
    val author: String,
    val place: String,
    val thumbnail: MapThumbKey?
)

/** The approved public feed is already newest-first; preserve its order without invented curation. */
internal fun searchALatestPosts(items: List<PostItem>, origin: String): List<SearchLatestPublicPost> =
    items.asSequence().filter { it.id in 1L..Int.MAX_VALUE.toLong() && it.status == "approved" }
        .distinctBy { it.id }.take(SEARCH_A_LATEST_LIMIT).map { post ->
            SearchLatestPublicPost(post.id, post.description, post.username, post.location_name,
                publicMapThumbnailUrl(post.thumbnail_url, origin)?.let { MapThumbKey(it, 192) })
        }.toList()

/** Selecting a latest public card does not create a query or a search-history value. */
internal fun searchACanOpenLatest(
    issued: SearchPublicRequest, current: SearchPublicRequest,
    post: SearchLatestPublicPost, latest: List<SearchLatestPublicPost>
): Boolean = issued.discovery && searchAAccepts(issued, current) && post in latest

internal fun searchACanStartPage(
    issued: SearchPublicRequest, current: SearchPublicRequest, loaded: SearchPublicRequest?,
    currentPage: Int, loading: Boolean, loadingMore: Boolean, hasMore: Boolean,
    pageFailed: Boolean, explicitRetry: Boolean
): Boolean = !loading && !loadingMore && hasMore &&
    (!pageFailed || explicitRetry) && currentPage < Int.MAX_VALUE &&
    searchACanApplyPage(issued, current, loaded, currentPage, currentPage + 1)


/** Only a manual disclosure in the foreground combined landing creates a local read ticket. */
internal class SearchLocalReadTicket internal constructor(
    val generation: Long, val route: SearchPublicRequest
) {
    override fun toString() = "SearchLocalReadTicket(redacted)"
}

internal class SearchLocalReadGate {
    private var sequence = 0L
    private var active: SearchLocalReadTicket? = null

    @Synchronized fun open(route: SearchPublicRequest, foreground: Boolean): SearchLocalReadTicket? {
        if (!foreground || !route.discovery || active != null) return null
        return SearchLocalReadTicket(++sequence, route).also { active = it }
    }

    @Synchronized fun close(expected: SearchLocalReadTicket? = null): Boolean {
        if (expected != null && active !== expected) return false
        active = null
        return true
    }

    @Synchronized fun accepts(ticket: SearchLocalReadTicket, current: SearchPublicRequest, foreground: Boolean) =
        foreground && current.discovery && active === ticket && searchAAccepts(ticket.route, current)
}

/** A private label filter is deliberately not a public query string. */
internal sealed interface SearchLocalFilter {
    data object All : SearchLocalFilter
    data class Label(val key: String) : SearchLocalFilter {
        override fun toString() = "SearchLocalFilter.Label(redacted)"
    }
    data class Topic(val topic: LocalPhotoTopic) : SearchLocalFilter
}

/** No URI, storage path, pixel data or account identifier crosses this display boundary. */
internal data class SearchLocalSample(
    val labelKeys: Set<String>,
    val topics: Set<LocalPhotoTopic>
) {
    override fun toString() = "SearchLocalSample(redacted)"
}

internal sealed interface SearchLocalContent {
    data object Loading : SearchLocalContent
    data object Disabled : SearchLocalContent
    data object MissingIndex : SearchLocalContent
    data object Unavailable : SearchLocalContent

    data class Loaded(
        val samples: List<SearchLocalSample>,
        val labels: List<LocalLabelBucket>,
        val topics: List<LocalTopicBucket>,
        val inspected: Int
    ) : SearchLocalContent {
        fun matching(filter: SearchLocalFilter): List<SearchLocalSample> = when (filter) {
            SearchLocalFilter.All -> samples
            is SearchLocalFilter.Label -> samples.filter { filter.key in it.labelKeys }
            is SearchLocalFilter.Topic -> samples.filter { filter.topic in it.topics }
        }
        override fun toString() = "SearchLocalContent.Loaded(redacted)"
    }
}

/** Consume only the existing bounded DeviceSample output. Never pass URI keys to a view or query. */
internal fun searchALocalContent(result: LocalLabelCatalogResult): SearchLocalContent = when (result) {
    LocalLabelCatalogResult.Disabled -> SearchLocalContent.Disabled
    LocalLabelCatalogResult.MissingIndex -> SearchLocalContent.MissingIndex
    LocalLabelCatalogResult.Unavailable -> SearchLocalContent.Unavailable
    is LocalLabelCatalogResult.Loaded -> {
        // The reader validates exact owner-visible rows and caps candidate keys; also cap this display.
        val unique = result.entries.take(LOCAL_LABEL_MAX_DEVICE_KEYS).distinctBy { it.uriKey }
            .filter { LocalLabelMapper.labelBuckets(listOf(it)).isNotEmpty() }
        SearchLocalContent.Loaded(
            samples = unique.map { entry ->
                SearchLocalSample(LocalLabelMapper.labelBuckets(listOf(entry)).map { it.key }.toSet(),
                    LocalLabelMapper.topicBuckets(listOf(entry)).map { it.topic }.toSet())
            },
            labels = LocalLabelMapper.labelBuckets(unique),
            topics = LocalLabelMapper.topicBuckets(unique),
            inspected = result.inspected.coerceIn(0, LOCAL_LABEL_MAX_DEVICE_KEYS)
        )
    }
}
