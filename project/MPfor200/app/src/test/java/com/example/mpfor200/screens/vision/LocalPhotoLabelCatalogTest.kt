package com.example.mpfor200.screens.vision

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class LocalPhotoLabelCatalogTest {
    private fun media(id: Long, volume: String = "external") =
        "content://media/$volume/images/media/$id"

    private class FakeStore(
        val keys: List<String> = emptyList(),
        val tags: Map<String, String?> = emptyMap()
    ) : ExistingLabelStore, ExistingLabelSession {
        var opens = 0
        var closes = 0
        val limits = mutableListOf<Int>()
        val tagReads = mutableListOf<String>()
        val trace = mutableListOf<String>()
        var openResult: LabelStoreOpen? = null
        var failQuery = false
        var failTagRead = false
        var onClose: () -> Unit = {}

        override fun open(): LabelStoreOpen {
            opens++
            trace += "open"
            return openResult ?: LabelStoreOpen.Opened(this)
        }

        override fun candidateUriKeys(limit: Int): List<String> {
            limits += limit
            trace += "keys"
            if (failQuery) error("test")
            return keys // Deliberately may exceed the requested cap.
        }

        override fun tagsFor(exactUri: String): String? {
            tagReads += exactUri
            trace += "tag:$exactUri"
            if (failTagRead) error("test")
            return tags[exactUri]
        }

        override fun close() {
            closes++
            onClose()
        }

        fun fakeAccess(
            allowed: (LocalMediaLabelUri, LocalLabelProof) -> Boolean
        ) = LocalLabelUriAccess { uri, proof ->
            trace += "access:${uri.exact}"
            allowed(uri, proof)
        }
    }

    private fun fresh() = LocalLabelSource.DeviceSample.forUserOpenedPanel()

    private fun load(
        store: FakeStore,
        source: LocalLabelSource = fresh(),
        proof: LocalLabelUriAccess = store.fakeAccess { _, _ -> true }
    ) = LocalLabelCatalogLoader.load(source, true, store, proof)

    private fun loaded(result: LocalLabelCatalogResult): LocalLabelCatalogResult.Loaded {
        assertTrue(result is LocalLabelCatalogResult.Loaded)
        return result as LocalLabelCatalogResult.Loaded
    }

    @Test
    fun disabledDoesNotOpenAnyStoreOrCheckAnyUri() {
        val store = FakeStore(listOf(media(1)))
        val result = LocalLabelCatalogLoader.load(fresh(), false, store, LocalLabelUriAccess { _, _ ->
            fail("Must not verify access")
            false
        })
        assertSame(LocalLabelCatalogResult.Disabled, result)
        assertEquals(0, store.opens)
        assertTrue(store.trace.isEmpty())
    }

    @Test
    fun missingAndUnavailableStoreAreDistinctAndDoNotCreateData() {
        val store = FakeStore()
        store.openResult = LabelStoreOpen.Missing
        assertSame(LocalLabelCatalogResult.MissingIndex, load(store))
        assertEquals(0, store.closes)
        assertTrue(store.limits.isEmpty())
        store.openResult = LabelStoreOpen.Unavailable
        assertSame(LocalLabelCatalogResult.Unavailable, load(store))
        assertTrue(store.tagReads.isEmpty())
    }

    @Test
    fun emptyExistingIndexIsLoadedEmptyNotMissing() {
        val store = FakeStore()
        val result = loaded(load(store))
        assertEquals(0, result.inspected)
        assertEquals(0, result.authorized)
        assertTrue(result.entries.isEmpty())
        assertTrue(result.labels.isEmpty())
        assertEquals(listOf(24), store.limits)
        assertEquals(1, store.closes)
    }

    @Test
    fun automaticCandidateLimitHasNoRefillEvenWithMalformedOrDeniedKeys() {
        val keys = listOf("not-a-uri") + (1L..40L).map { media(it) }
        val store = FakeStore(keys)
        val result = loaded(load(store, proof = store.fakeAccess { _, _ -> false }))
        assertEquals(24, result.inspected)
        assertEquals(24, result.unavailableCount)
        assertEquals(0, result.authorized)
        assertEquals(listOf(24), store.limits)
        assertTrue(store.tagReads.isEmpty())
        assertEquals(23, store.trace.count { it.startsWith("access:") })
    }

    @Test
    fun exactCurrentAccessPrecedesAnyReadAndRevokedOrUnknownRowsAreNotRead() {
        val good = media(11)
        val denied = media(12)
        val malformed = "content://other/images/media/12"
        val store = FakeStore(listOf(good, denied, malformed), mapOf(good to """{"dog":90}"""))
        val result = loaded(load(store, proof = store.fakeAccess { uri, proof ->
            proof == LocalLabelProof.DeviceOwned && uri.exact == good
        }))
        assertEquals(listOf(good), store.tagReads)
        assertEquals(listOf("open", "keys", "access:$good", "tag:$good", "access:$denied",
            "access:$good"), store.trace)
        assertEquals(1, result.authorized)
        assertEquals(2, result.unavailableCount)
        assertEquals(1, result.entries.size)
        assertEquals("狗", result.entries.single().labels.single().displayName)
        assertEquals(LocalPhotoTopic.ANIMAL, result.topics.single().topic)
    }

    @Test
    fun accessRevokedBeforeOutputDropsPreviouslyReadEntry() {
        val key = media(1)
        val store = FakeStore(listOf(key), mapOf(key to """{"flower":91}"""))
        var checks = 0
        val result = loaded(load(store, proof = store.fakeAccess { _, _ -> ++checks == 1 }))
        assertEquals(2, checks)
        assertEquals(listOf(key), store.tagReads)
        assertEquals(0, result.authorized)
        assertEquals(1, result.unavailableCount)
        assertTrue(result.entries.isEmpty())
        assertTrue(result.topics.isEmpty())
    }

    @Test
    fun duplicateUriIsReadOnceAndSameNumericIdDifferentVolumesNeverAliased() {
        val own = media(9)
        val otherVolume = media(9, "external_primary")
        val store = FakeStore(listOf(own, own, otherVolume), mapOf(own to """{"dog":88}"""))
        val result = loaded(load(store, proof = store.fakeAccess { uri, _ -> uri.exact == own }))
        assertEquals(listOf(own), store.tagReads)
        assertEquals(3, result.inspected)
        assertEquals(1, result.duplicateCount)
        assertEquals(1, result.unavailableCount)
        assertEquals(1, result.labels.single().count)
    }

    @Test
    fun strictMediaUriDoesNotGuessVolumeOrAcceptOtherProviders() {
        assertEquals(41L, LocalMediaLabelUri.parse(media(41))?.id)
        assertEquals(2L, LocalMediaLabelUri.parse(media(2, "ABCD-1234"))?.id)
        assertEquals(media(7, "external_primary"), LocalMediaLabelUri.parse(media(7, "external_primary"))?.exact)
        for (bad in listOf(
            "", "file:///foo.jpg", "https://media/external/images/media/1",
            "content://media.evil/external/images/media/1",
            "content://u@media/external/images/media/1",
            "content://media:1/external/images/media/1",
            "content://media/external/images/media/0", "content://media/external/images/media/-1",
            "content://media/external/images/media/01", "content://media/external/images/media/9223372036854775808",
            "content://media/external/images/media/1?X=1", "content://media/external/images/media/1#X",
            "content://media/external/images/media/%31", "content://media/external/images/media/1/",
            "content://media/external/images/../images/media/1",
            "content://media/external/video/media/1", "content://media/internal/images/media/1",
            "content://media/wrongvolume/images/media/1", "content://media/picker/0/item/1",
            "content://media/external/images/media/" + "1".repeat(1024)
        )) assertNull("Unexpected URI accepted", LocalMediaLabelUri.parse(bad))
    }

    @Test
    fun explicitContractUsesOnlyTheCallbackKeysNoAutomaticEnumeration() {
        val chosen = media(3)
        val other = media(99)
        val original = mutableListOf(chosen)
        val source = requireNotNull(LocalLabelSource.ExplicitSelection.fromConfirmedSelection(original))
        original[0] = other // proof snapshot, not mutable caller list
        val store = FakeStore(listOf(other), mapOf(chosen to """{"flower":90}"""))
        val result = loaded(load(store, source, store.fakeAccess { uri, proof ->
            uri.exact == chosen && proof == LocalLabelProof.ConfirmedSelection
        }))
        assertTrue(store.limits.isEmpty())
        assertEquals(listOf(chosen), store.tagReads)
        assertEquals(1, result.inspected)
        assertEquals(LocalPhotoTopic.PLANT, result.topics.single().topic)
        // The real Android adapter does not expose this test-only contract.
        assertNull(LocalLabelSource.ExplicitSelection.fromConfirmedSelection(emptyList()))
        assertNull(LocalLabelSource.ExplicitSelection.fromConfirmedSelection((1L..10L).map { media(it) }))
        assertNull(LocalLabelSource.ExplicitSelection.fromConfirmedSelection(listOf("arbitrary")))
    }

    @Test
    fun currentSaveContractStillRequiresExactCurrentAccessAndIsSingleUse() {
        val chosen = media(3)
        val source = requireNotNull(LocalLabelSource.CurrentSave.fromSuccessfulCallback(chosen))
        val store = FakeStore(listOf(media(99)), mapOf(chosen to """{"food":90}"""))
        val result = loaded(load(store, source, store.fakeAccess { _, proof ->
            assertEquals(LocalLabelProof.CurrentSave, proof)
            false
        }))
        assertEquals(1, result.unavailableCount)
        assertTrue(store.limits.isEmpty())
        assertTrue(store.tagReads.isEmpty())
        assertSame(LocalLabelCatalogResult.Unavailable, load(store, source))
        assertEquals(1, store.opens)
        assertNull(LocalLabelSource.CurrentSave.fromSuccessfulCallback("https://example.invalid/photo"))
    }

    @Test
    fun deviceRequestReplayDoesNotReopenStore() {
        val store = FakeStore()
        val source = fresh()
        loaded(load(store, source))
        assertSame(LocalLabelCatalogResult.Unavailable, load(store, source))
        assertEquals(1, store.opens)
    }

    @Test
    fun strictJsonAcceptsIntegerConfidenceAndRejectsMalformedPayloads() {
        val parsed = requireNotNull(LocalLabelJson.parse("""{"dog":55,"花":100,"未知":0}"""))
        assertEquals(listOf(55, 100, 0), parsed.map { it.score })
        assertEquals(emptyList<LocalLabelHit>(), LocalLabelJson.parse("{}"))
        for (bad in listOf(
            "", "[]", "null", """{"dog":"88"}""", """{"dog":88.0}""",
            """{"dog":8e1}""", """{"dog":true}""", """{"dog":null}""",
            """{"dog":-1}""", """{"dog":101}""", """{"dog":88,"dog":75}""",
            """{"dog":{}}""", """{"dog":[]}""", """{"dog":88}{"cat":90}""",
            """{"":99}""", """{"dog":88,}""", """{"dog":88,"cat":77,"bird":66,"plant":55,"flower":55,"house":88,"baby":90}""",
            """{"https://example.invalid":99}""", """{"dog":88,"\u0000":91}""",
            """{"${"a".repeat(LOCAL_LABEL_MAX_JSON_BYTES)}":100}"""
        )) assertNull("Malformed payload was accepted", LocalLabelJson.parse(bad))
    }

    @Test
    fun normalizeKnownDictionaryAliasesMaxScoreAndConfidenceCutoff() {
        val normalized = LocalLabelMapper.labels(listOf(
            LocalLabelHit(" Dog ", 68), LocalLabelHit("狗", 89), LocalLabelHit("ＤＯＧ", 72),
            LocalLabelHit("flower", 54), LocalLabelHit("lake", 55), LocalLabelHit("sunset", 69),
            LocalLabelHit("bird", 101), LocalLabelHit("food", -1)
        ))
        assertEquals(listOf("狗", "日落", "湖泊"), normalized.map { it.displayName })
        assertEquals(listOf(89, 69, 55), normalized.map { it.confidence })
        assertEquals(listOf(LocalPhotoTopic.ANIMAL), LocalLabelMapper.topics(normalized).map { it.topic })
    }

    @Test
    fun conservativeTopicMapUsesActualDictionaryAndNeverSubstringMatches() {
        val labels = LocalLabelMapper.labels(listOf(
            LocalLabelHit("mountain", 77), LocalLabelHit("skyline", 70),
            LocalLabelHit("cathedral", 90), LocalLabelHit("hot dog", 85),
            LocalLabelHit("moon", 100), LocalLabelHit("neon", 100),
            LocalLabelHit("macro", 98), LocalLabelHit("night", 98), LocalLabelHit("street", 98)
        ))
        assertTrue(labels.any { it.displayName == "山地" })
        assertTrue(labels.any { it.displayName == "城市天际线" })
        val topics = LocalLabelMapper.topics(labels)
        assertEquals(listOf(LocalPhotoTopic.ARCHITECTURE, LocalPhotoTopic.FOOD, LocalPhotoTopic.SCENERY),
            topics.map { it.topic })
        assertFalse(topics.any { it.topic == LocalPhotoTopic.ANIMAL })
        assertEquals(listOf(90, 85, 77), topics.map { it.confidence })
    }

    @Test
    fun topicsAndLabelsCountDistinctAuthorizedUrisAndTakeMaxWithinOnePhoto() {
        val one = media(1)
        val two = media(2)
        val first = LocalLabelMapper.labels(listOf(
            LocalLabelHit("dog", 75), LocalLabelHit("cat", 98), LocalLabelHit("pet", 90)
        ))
        val newer = LocalLabelMapper.labels(listOf(LocalLabelHit("狗", 99)))
        val second = LocalLabelMapper.labels(listOf(LocalLabelHit("dog", 82)))
        val entries = listOf(
            LocalPhotoLabelEntry(one, first, LocalLabelMapper.topics(first)),
            LocalPhotoLabelEntry(one, newer, LocalLabelMapper.topics(newer)),
            LocalPhotoLabelEntry(two, second, LocalLabelMapper.topics(second))
        )
        val dog = LocalLabelMapper.labelBuckets(entries).first { it.key == "狗" }
        assertEquals(2, dog.count)
        assertEquals(99, dog.maxConfidence)
        val animal = LocalLabelMapper.topicBuckets(entries).single()
        assertEquals(2, animal.count)
        assertEquals(99, animal.maxConfidence)
    }

    @Test
    fun missingEmptyInvalidAndUnavailableRowsStayDistinct() {
        val keys = (1L..5L).map { media(it) }
        val store = FakeStore(keys, mapOf(keys[1] to "{}", keys[2] to """{"x":50}""",
            keys[3] to """{"cat":1.5}""", keys[4] to """{"dog":88}"""))
        val result = loaded(load(store))
        assertEquals(5, result.inspected)
        assertEquals(5, result.authorized)
        assertEquals(3, result.noLabelsCount)
        assertEquals(1, result.unavailableCount)
        assertEquals(1, result.entries.size)
        assertEquals(keys[4], result.entries[0].uriKey)
    }

    @Test
    fun storeReadErrorsReturnUnavailableOrPartialUnavailableWithoutFakingLabels() {
        val store = FakeStore(listOf(media(1)))
        store.failQuery = true
        assertSame(LocalLabelCatalogResult.Unavailable, load(store))
        assertEquals(1, store.closes)
        store.failQuery = false
        store.failTagRead = true
        val result = loaded(load(store))
        assertEquals(1, result.unavailableCount)
        assertTrue(result.entries.isEmpty())
        assertEquals(2, store.closes)
    }

    @Test
    fun cancellationBeforeOpenOrDuringAccessDoesNotReturnPartialData() {
        val store = FakeStore(listOf(media(1)))
        try {
            LocalLabelCatalogLoader.load(fresh(), true, store, store.fakeAccess { _, _ -> true }) {
                throw CancellationException("test")
            }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {}
        assertEquals(0, store.opens)
        try {
            load(store, proof = store.fakeAccess { _, _ -> throw CancellationException("test") })
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {}
        assertEquals(1, store.closes)
        assertTrue(store.tagReads.isEmpty())
    }

    @Test
    fun cancelledAtCloseCannotExposePreviouslyReadPrivateResult() {
        val key = media(1)
        val store = FakeStore(listOf(key), mapOf(key to """{"dog":88}"""))
        var cancelled = false
        store.onClose = { cancelled = true }
        try {
            LocalLabelCatalogLoader.load(fresh(), true, store, store.fakeAccess { _, _ -> true }) {
                if (cancelled) throw CancellationException("test")
            }
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {}
        assertEquals(1, store.closes)
        assertEquals(listOf(key), store.tagReads)
    }

    @Test
    fun privateCarrierToStringsDoNotPrintUrisOrRawLabels() {
        val key = media(1)
        val store = FakeStore(listOf(key), mapOf(key to """{"privateMarker":88}"""))
        val result = loaded(load(store))
        for (carrier in listOf<Any>(
            result, requireNotNull(LocalMediaLabelUri.parse(key)), result.entries.single(),
            result.labels.single(), result.entries.single().labels.single(),
            LocalLabelHit("privateMarker", 88),
            requireNotNull(LocalLabelSource.CurrentSave.fromSuccessfulCallback(key))
        )) {
            assertFalse(carrier.toString().contains(key))
            assertFalse(carrier.toString().contains("privateMarker"))
        }
    }
}
