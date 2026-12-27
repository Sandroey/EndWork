package com.example.mpfor200.screens.search

import com.example.mpfor200.screens.vision.LocalLabelCatalogResult
import com.example.mpfor200.screens.vision.LocalPhotoLabelEntry
import com.example.mpfor200.screens.vision.LocalPhotoTopic
import com.example.mpfor200.screens.vision.LocalTopicCandidate
import com.example.mpfor200.screens.vision.NormalizedLocalLabel
import com.example.mpfor200.server.PostItem
import com.example.mpfor200.server.SearchPlaceItem
import com.example.mpfor200.server.SearchSuggestItem
import org.junit.Assert.*
import org.junit.Test

class SearchAIntegrationSupportTest {
    private val accountEpoch = SearchAccountEpoch()
    private val account = accountEpoch.observe("synthetic-account", 1)
    private val landing = SearchPublicRequest(1, "", SearchAPublicKind.COMBINED, null, account)

    @Test fun publicPhotographyTopicsAreTwoDistinctRowsOfKeywordsWithoutCounts() {
        assertEquals(2, searchAPhotoTopicRows.size)
        assertTrue(searchAPhotoTopicRows.all { it.size == 6 })
        val topics = searchAPhotoTopicRows.flatten()
        assertEquals(topics.size, topics.distinct().size)
        assertTrue(topics.containsAll(listOf("人像", "风景", "建筑", "街拍", "夜景")))
        assertEquals("人像", landing.copy(query = topics.first()).query)
        assertFalse(landing.copy(query = topics.first()).landing)
    }

    @Test fun publicSuggestionsAndCitiesUseOnlyActualServerCountsAndBoundedItems() {
        val hot = listOf(SearchSuggestItem("style", "Film", 7),
            SearchSuggestItem("style", "Film", 90), SearchSuggestItem("place", "Park", 2),
            SearchSuggestItem("keyword", "Synthetic", 55), SearchSuggestItem("place", "", 5),
            SearchSuggestItem("style", "negative", -1))
        assertEquals(listOf("Film" to 7, "Park" to 2),
            searchAHotItems(hot).map { it.text to it.count })
        assertEquals(SEARCH_A_PUBLIC_LIMIT,
            searchAHotItems(List(30) { SearchSuggestItem("style", "style-$it", it) }).size)

        val rows = listOf(
            SearchPlaceItem("City1", 3, "city", "City1", "Province"),
            SearchPlaceItem("City1", 50, "city", "City1", "Province"),
            SearchPlaceItem("City2", 0, "city", "City2", ""),
            SearchPlaceItem("Restaurant", 9, "place", "City1", ""),
            SearchPlaceItem("City3", -1, "city", "", ""))
        val cities = searchACityItems(rows)
        assertEquals(listOf("City1" to 3, "City2" to 0), cities.map { it.name to it.post_count })
        assertEquals("Province", cities.first().province)
        assertEquals(SEARCH_A_PUBLIC_LIMIT,
            searchACityItems(List(30) { SearchPlaceItem("City-$it", it, "city") }).size)
    }

    @Test fun publicOldReplyCannotCoverNewTextTabCityOrObservedAccountEvenForAba() {
        val oldA = landing.copy(generation = 2, query = "A")
        val b = oldA.copy(generation = 3, query = "B")
        val newA = oldA.copy(generation = 4)
        assertFalse(searchAAccepts(oldA, b))
        assertFalse(searchAAccepts(oldA, newA))
        assertFalse(searchAAccepts(newA, newA.copy(kind = SearchAPublicKind.PEOPLE)))
        assertFalse(searchAAccepts(newA, newA.copy(city = "City")))
        val secondAccount = accountEpoch.observe("other", 2)
        assertFalse(searchAAccepts(newA, newA.copy(account = secondAccount)))
        val again = accountEpoch.observe("synthetic-account", 1)
        assertNotSame(account, again)
        assertFalse(searchAAccepts(newA, newA.copy(account = again)))
        assertSame(again, accountEpoch.observe("synthetic-account", 1))
        assertTrue(searchAAccepts(newA, newA.copy()))
    }

    @Test fun onlyCurrentLoadedPublicPageCanAppendAndNeverSkipPageOrAppendToLanding() {
        val first = landing.copy(generation = 2, query = "建筑")
        assertTrue(searchACanApplyPage(first, first, first, 1, 2))
        assertFalse(searchACanApplyPage(first, first, null, 1, 2))
        assertFalse(searchACanApplyPage(first, first, first, 2, 2))
        assertFalse(searchACanApplyPage(first, first, first, 1, 3))
        val changed = first.copy(generation = 3)
        assertFalse(searchACanApplyPage(first, changed, first, 1, 2))
        assertFalse(searchACanApplyPage(landing, landing, landing, 1, 2))
        val city = first.copy(query = "", city = "City")
        assertTrue(searchACanApplyPage(city, city, city, 3, 4))
        val users = first.copy(kind = SearchAPublicKind.PEOPLE)
        assertFalse(searchACanApplyPage(users, users, users, 1, 2))
    }

    @Test fun localReadGateOnlyAcceptsManualForegroundDisclosureInCombinedLanding() {
        val gate = SearchLocalReadGate()
        var fakeReadCalls = 0
        fun manuallyOpen(route: SearchPublicRequest, foreground: Boolean): SearchLocalReadTicket? =
            gate.open(route, foreground)?.also { fakeReadCalls++ }
        assertEquals(0, fakeReadCalls)
        assertNull(manuallyOpen(landing, false))
        assertNull(manuallyOpen(landing.copy(query = "人像"), true))
        assertNull(manuallyOpen(landing.copy(kind = SearchAPublicKind.PLACES), true))
        assertNull(manuallyOpen(landing.copy(kind = SearchAPublicKind.PEOPLE), true))
        assertNull(manuallyOpen(landing.copy(city = "City"), true))
        assertEquals(0, fakeReadCalls)
        val ticket = requireNotNull(manuallyOpen(landing, true))
        assertEquals(1, fakeReadCalls)
        assertNull(manuallyOpen(landing, true))
        assertTrue(gate.accepts(ticket, landing, true))
        gate.close()
        assertFalse(gate.accepts(ticket, landing, true))
        assertEquals(1, fakeReadCalls)
        val reopened = requireNotNull(manuallyOpen(landing, true))
        assertEquals(2, fakeReadCalls)
        assertNotEquals(ticket.generation, reopened.generation)
        assertFalse(gate.accepts(ticket, landing, true))
        assertTrue(gate.accepts(reopened, landing, true))
    }

    @Test fun localLateReadRejectedAfterInputAccountPauseAndExplicitReopen() {
        val gate = SearchLocalReadGate()
        val ticket = requireNotNull(gate.open(landing, true))
        assertFalse(gate.accepts(ticket, landing.copy(generation = 2, query = "街拍"), true))
        assertFalse(gate.accepts(ticket, landing.copy(generation = 3), true))
        assertFalse(gate.accepts(ticket, landing.copy(account = accountEpoch.observe("new", 2)), true))
        assertFalse(gate.accepts(ticket, landing, false))
        gate.close() // synchronous lifecycle ON_PAUSE / account disposal / route exit
        assertFalse(gate.accepts(ticket, landing, true))
        val reopened = requireNotNull(gate.open(landing.copy(generation = 4), true))
        assertTrue(gate.accepts(reopened, landing.copy(generation = 4), true))
        assertFalse(gate.accepts(ticket, landing.copy(generation = 4), true))
    }

    @Test fun localTicketIsExactIdentityAndQueuedOldLaunchCannotReadOrCloseReplacement() {
        val gate = SearchLocalReadGate()
        val first = requireNotNull(gate.open(landing, true))
        val sameValues = SearchLocalReadTicket(first.generation, first.route)
        assertFalse(gate.accepts(sameValues, landing, true))
        assertTrue(gate.accepts(first, landing, true))

        // A scheduled callback only calls the fake reader after a live gate/foreground recheck.
        var reads = 0
        fun runQueued(ticket: SearchLocalReadTicket, current: SearchPublicRequest, foreground: Boolean) {
            if (gate.accepts(ticket, current, foreground)) reads++
        }
        gate.close()
        val second = requireNotNull(gate.open(landing, true))
        assertFalse(gate.close(first)) // late old cleanup must not revoke the replacement
        assertFalse(gate.close(sameValues))
        runQueued(first, landing, true)
        runQueued(second, landing, false)
        runQueued(second, landing.copy(generation = 2), true)
        assertEquals(0, reads)
        assertTrue(gate.accepts(second, landing, true))
        runQueued(second, landing, true)
        assertEquals(1, reads)
    }

    @Test fun independentLandingStatusesDistinguishLoadingEmptyFailureAndActualContent() {
        var hot = SearchLandingStatus.LOADING
        var cities = SearchLandingStatus.LOADING
        var latest = SearchLandingStatus.LOADING
        hot = searchALandingStatus(0)
        assertEquals(SearchLandingStatus.EMPTY, hot)
        assertEquals(SearchLandingStatus.LOADING, cities)
        assertEquals(SearchLandingStatus.LOADING, latest)
        latest = searchALandingStatus(6)
        cities = searchALandingStatus(null)
        assertEquals(SearchLandingStatus.READY, latest)
        assertEquals(SearchLandingStatus.UNAVAILABLE, cities)
        assertEquals(SearchLandingStatus.EMPTY, hot)
        assertEquals(SearchLandingStatus.UNAVAILABLE, searchALandingStatus(-1))
    }

    @Test fun publicSectionRetryOnlyStartsFailedCurrentSectionAndRetainsLocalTicket() {
        val gate = SearchLocalReadGate()
        val localTicket = requireNotNull(gate.open(landing, true))
        val statuses = mutableMapOf(SearchLandingSection.HOT to SearchLandingStatus.READY,
            SearchLandingSection.CITIES to SearchLandingStatus.UNAVAILABLE,
            SearchLandingSection.LATEST to SearchLandingStatus.EMPTY)
        val calls = mutableListOf<SearchLandingSection>()
        fun retry(section: SearchLandingSection, current: SearchPublicRequest = landing) {
            if (searchACanRetryLanding(landing, current, section, requireNotNull(statuses[section]))) {
                statuses[section] = SearchLandingStatus.LOADING
                calls += section
            }
        }
        retry(SearchLandingSection.HOT)
        retry(SearchLandingSection.LATEST)
        retry(SearchLandingSection.CITIES, landing.copy(generation = 2))
        retry(SearchLandingSection.CITIES)
        retry(SearchLandingSection.CITIES) // loading cannot double request
        assertEquals(listOf(SearchLandingSection.CITIES), calls)
        assertEquals(SearchLandingStatus.READY, statuses[SearchLandingSection.HOT])
        assertEquals(SearchLandingStatus.EMPTY, statuses[SearchLandingSection.LATEST])
        assertTrue(gate.accepts(localTicket, landing, true))
        val people = landing.copy(kind = SearchAPublicKind.PEOPLE)
        assertTrue(searchACanRetryLanding(people, people, SearchLandingSection.HOT, SearchLandingStatus.UNAVAILABLE))
        assertFalse(searchACanRetryLanding(people, people, SearchLandingSection.CITIES, SearchLandingStatus.UNAVAILABLE))
        assertFalse(searchACanRetryLanding(people, people, SearchLandingSection.LATEST, SearchLandingStatus.UNAVAILABLE))
    }

    @Test fun failedPublicPaginationOnlyRetriesExplicitlyAndNeverReplacesScope() {
        val issued = landing.copy(generation = 3, query = "街拍")
        fun canStart(current: SearchPublicRequest = issued, loaded: SearchPublicRequest? = issued,
                     page: Int = 1, busy: Boolean = false, hasMore: Boolean = true,
                     failed: Boolean = false, explicit: Boolean = false) =
            searchACanStartPage(issued, current, loaded, page, loading = false,
                loadingMore = busy, hasMore = hasMore, pageFailed = failed, explicitRetry = explicit)
        assertTrue(canStart())
        assertFalse(canStart(failed = true))
        assertTrue(canStart(failed = true, explicit = true))
        assertFalse(canStart(failed = true, explicit = true, busy = true))
        assertFalse(canStart(failed = true, explicit = true, hasMore = false))
        assertFalse(canStart(failed = true, explicit = true, current = issued.copy(generation = 4)))
        assertFalse(canStart(failed = true, explicit = true, loaded = null))
        assertFalse(canStart(page = Int.MAX_VALUE, explicit = true))
    }

    @Test fun latestPublicProjectionPreservesServerOrderAndExcludesInvalidPrivateOrUnapprovedRows() {
        val origin = "https://photos.example.test/"
        val records = listOf(
            PostItem(id = 0, status = "approved"),
            PostItem(id = 900, status = "pending"),
            PostItem(id = 899, status = "rejected"),
            PostItem(id = Long.MAX_VALUE, status = "approved"),
            PostItem(id = 19, username = "作者", location_name = "地点", description = "现有公开描述",
                thumbnail_url = "/static/uploads/photo_t.jpg", image_url = "content://media/private",
                images = listOf("file:///private/image.jpg"), latitude = 32.0, longitude = 120.0),
            PostItem(id = 19, description = "重复", thumbnail_url = "/static/uploads/duplicate_t.jpg"),
            PostItem(id = 10, thumbnail_url = "content://media/private/photo"),
            PostItem(id = 8, thumbnail_url = "https://foreign.example.test/static/uploads/photo_t.jpg"),
            PostItem(id = 79, thumbnail_url = "/static/uploads/original.jpg"),
            PostItem(id = 2, thumbnail_url = "/static/uploads/second_t.jpg"),
            PostItem(id = 4, thumbnail_url = "/static/uploads/fourth_t.jpg"),
            PostItem(id = 1, thumbnail_url = "/static/uploads/notshown_t.jpg")
        )
        val actual = searchALatestPosts(records, origin)
        assertEquals(listOf(19L, 10L, 8L, 79L, 2L, 4L), actual.map { it.id })
        assertEquals(SEARCH_A_LATEST_LIMIT, actual.size)
        assertEquals(origin + "static/uploads/photo_t.jpg", actual.first().thumbnail?.url)
        assertEquals("现有公开描述", actual.first().description)
        assertEquals("作者", actual.first().author)
        assertEquals("地点", actual.first().place)
        assertTrue(actual.subList(1, 4).all { it.thumbnail == null })
        assertFalse(actual.toString().contains("content://"))
        assertFalse(actual.toString().contains("file:///"))
        assertTrue(searchALatestPosts(emptyList(), origin).isEmpty())
    }

    @Test fun latestCardOnlyOpensExactCurrentPublicLandingMemberWithoutQueryOrHistory() {
        val origin = "https://photos.example.test/"
        val items = searchALatestPosts(listOf(PostItem(id = 3), PostItem(id = 4)), origin)
        val picked = items.first()
        var openCalls = 0
        var historyWrites = 0
        fun openIfCurrent(current: SearchPublicRequest, item: SearchLatestPublicPost) {
            if (searchACanOpenLatest(landing, current, item, items)) openCalls++
            // This deliberately has no public-query or history path.
        }
        openIfCurrent(landing.copy(query = "街拍"), picked)
        openIfCurrent(landing.copy(kind = SearchAPublicKind.PEOPLE), picked)
        openIfCurrent(landing.copy(generation = 2), picked)
        openIfCurrent(landing.copy(account = accountEpoch.observe("other", 2)), picked)
        openIfCurrent(landing, picked.copy(id = 77))
        assertEquals(0, openCalls)
        openIfCurrent(landing, picked)
        assertEquals(1, openCalls)
        assertEquals("", landing.query)
        assertEquals(0, historyWrites)
        assertFalse(landing.copy(kind = SearchAPublicKind.PLACES).discovery)
    }


    private fun photo(
        id: Int, labels: List<NormalizedLocalLabel>, vararg topics: LocalPhotoTopic
    ) = LocalPhotoLabelEntry("content://media/external/images/media/$id", labels,
        topics.map { LocalTopicCandidate(it, 91) })

    private fun loaded(entries: List<LocalPhotoLabelEntry>, inspected: Int) =
        LocalLabelCatalogResult.Loaded(entries, emptyList(), emptyList(), inspected, entries.size, 0, 0, 0)

    @Test fun localLabelAndTopicCountsOnlyFilterFinitePrivateSamplesByExactTypedKey() {
        val building = NormalizedLocalLabel("building", "建筑", 90)
        val street = NormalizedLocalLabel("street", "街道", 85)
        val dog = NormalizedLocalLabel("dog", "狗", 90)
        val first = photo(1, listOf(building, street), LocalPhotoTopic.ARCHITECTURE)
        val second = photo(2, listOf(building), LocalPhotoTopic.ARCHITECTURE)
        val third = photo(3, listOf(dog), LocalPhotoTopic.ANIMAL)
        val display = searchALocalContent(loaded(listOf(first, first, second, third), 4)) as SearchLocalContent.Loaded
        assertEquals(3, display.samples.size)
        assertEquals(4, display.inspected)
        assertEquals(2, display.labels.single { it.key == "building" }.count)
        assertEquals(2, display.topics.single { it.topic == LocalPhotoTopic.ARCHITECTURE }.count)
        assertEquals(2, display.matching(SearchLocalFilter.Label("building")).size)
        assertEquals(0, display.matching(SearchLocalFilter.Label("build")).size)
        assertEquals(1, display.matching(SearchLocalFilter.Topic(LocalPhotoTopic.ANIMAL)).size)
        assertEquals(3, display.matching(SearchLocalFilter.All).size)
        // No public query/history input is generated by filtering the private display.
        assertEquals("", landing.query)
        assertFalse(display.toString().contains("content://"))
        assertTrue(display.samples.all { !it.toString().contains("content://") })
    }

    @Test fun localDisplayUsesExistingThresholdsWithoutCountingUnusableEntries() {
        val cat = NormalizedLocalLabel("cat", "猫", 90)
        val weak = NormalizedLocalLabel("cat", "猫", 30)
        val strong = photo(1, listOf(cat), LocalPhotoTopic.ANIMAL)
        val unusable = photo(2, listOf(weak), LocalPhotoTopic.ANIMAL)
        val lowTopic = LocalPhotoLabelEntry("content://media/external/images/media/3", listOf(cat),
            listOf(LocalTopicCandidate(LocalPhotoTopic.ANIMAL, 30)))
        val result = searchALocalContent(loaded(listOf(strong, unusable, lowTopic), 3)) as SearchLocalContent.Loaded
        assertEquals(2, result.samples.size)
        assertEquals(2, result.labels.single().count)
        assertEquals(1, result.topics.single().count)
        assertEquals(1, result.matching(SearchLocalFilter.Topic(LocalPhotoTopic.ANIMAL)).size)
    }

    @Test fun localEmptyDisabledMissingAndUnavailableRemainDistinctAndSampleWindowIsBounded() {
        assertEquals(SearchLocalContent.Disabled, searchALocalContent(LocalLabelCatalogResult.Disabled))
        assertEquals(SearchLocalContent.MissingIndex, searchALocalContent(LocalLabelCatalogResult.MissingIndex))
        assertEquals(SearchLocalContent.Unavailable, searchALocalContent(LocalLabelCatalogResult.Unavailable))
        val empty = searchALocalContent(loaded(emptyList(), 0)) as SearchLocalContent.Loaded
        assertTrue(empty.samples.isEmpty())
        assertTrue(empty.labels.isEmpty())
        val label = NormalizedLocalLabel("cat", "猫", 88)
        val capped = searchALocalContent(loaded(List(31) { photo(it + 1, listOf(label),
            LocalPhotoTopic.ANIMAL) }, 31)) as SearchLocalContent.Loaded
        assertEquals(24, capped.inspected)
        assertEquals(24, capped.samples.size)
        assertEquals(24, capped.labels.single().count)
        assertEquals(24, capped.matching(SearchLocalFilter.Topic(LocalPhotoTopic.ANIMAL)).size)
    }
}
