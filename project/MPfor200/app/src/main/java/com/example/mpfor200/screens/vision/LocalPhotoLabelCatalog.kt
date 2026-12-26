package com.example.mpfor200.screens.vision

import com.squareup.moshi.JsonReader
import okio.Buffer
import java.io.Closeable
import java.net.URI
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

internal const val LOCAL_LABEL_MAX_DEVICE_KEYS = 24
internal const val LOCAL_LABEL_MAX_EXPLICIT_KEYS = 9
internal const val LOCAL_LABEL_MAX_URI_BYTES = 1024
internal const val LOCAL_LABEL_MAX_JSON_BYTES = 8192
private const val LOCAL_LABEL_MAX_HITS = 6
private const val MIN_LABEL_SCORE = 55
private const val MIN_TOPIC_SCORE = 70

/** Exact, non-aliased MediaStore image key. This parser is not an authorization check. */
internal class LocalMediaLabelUri private constructor(
    val exact: String,
    val id: Long
) {
    override fun toString() = "LocalMediaLabelUri(redacted)"

    companion object {
        private val path = Regex("^/([A-Za-z0-9_-]{1,64})/images/media/([1-9][0-9]{0,18})$")
        private val removable = Regex("^[A-Fa-f0-9]{4}-[A-Fa-f0-9]{4}$")

        fun parse(raw: String): LocalMediaLabelUri? {
            if (raw.length !in 1..LOCAL_LABEL_MAX_URI_BYTES ||
                raw.toByteArray(Charsets.UTF_8).size > LOCAL_LABEL_MAX_URI_BYTES
            ) return null
            val uri = try { URI(raw) } catch (_: Exception) { return null }
            if (uri.scheme != "content" || uri.rawAuthority != "media" ||
                uri.rawQuery != null || uri.rawFragment != null || uri.isOpaque
            ) return null
            val match = path.matchEntire(uri.rawPath ?: return null) ?: return null
            val volume = match.groupValues[1]
            if (volume != "external" && volume != "external_primary" && !removable.matches(volume)) {
                return null
            }
            val id = match.groupValues[2].toLongOrNull()?.takeIf { it > 0 } ?: return null
            return LocalMediaLabelUri(raw, id)
        }
    }
}

internal enum class LocalLabelProof { DeviceOwned, ConfirmedSelection, CurrentSave }

/**
 * A transient read request. No proof is reconstructed from stored URLs or intent text.
 * The Android production reader only accepts DeviceSample. The exact-source variants are
 * an internal contract for a future trusted callback, exercised by fake ports only.
 * Factory names are not evidence that a user chose a photo; callers must establish that.
 */
internal sealed class LocalLabelSource(
    internal val proof: LocalLabelProof,
    internal val exactKeys: List<String>?
) {
    private val used = AtomicBoolean(false)
    internal fun claim(): Boolean = used.compareAndSet(false, true)
    final override fun toString() = "LocalLabelSource(redacted)"

    internal class DeviceSample private constructor() :
        LocalLabelSource(LocalLabelProof.DeviceOwned, null) {
        companion object {
            fun forUserOpenedPanel() = DeviceSample()
        }
    }

    internal class ExplicitSelection private constructor(keys: List<String>) :
        LocalLabelSource(LocalLabelProof.ConfirmedSelection, keys) {
        companion object {
            /** Contract only: accept exact URI keys from the current confirmed callback. */
            fun fromConfirmedSelection(keys: List<String>): ExplicitSelection? {
                if (keys.size !in 1..LOCAL_LABEL_MAX_EXPLICIT_KEYS ||
                    keys.any { LocalMediaLabelUri.parse(it) == null }
                ) return null
                return ExplicitSelection(keys.toList())
            }
        }
    }

    internal class CurrentSave private constructor(key: String) :
        LocalLabelSource(LocalLabelProof.CurrentSave, listOf(key)) {
        companion object {
            /** Contract only: exact URI from the current successful save callback. */
            fun fromSuccessfulCallback(key: String): CurrentSave? =
                if (LocalMediaLabelUri.parse(key) != null) CurrentSave(key) else null
        }
    }
}

internal sealed interface LabelStoreOpen {
    data object Missing : LabelStoreOpen
    data object Unavailable : LabelStoreOpen
    class Opened(val reader: ExistingLabelSession) : LabelStoreOpen
}

internal fun interface ExistingLabelStore {
    fun open(): LabelStoreOpen
}

internal interface ExistingLabelSession : Closeable {
    /** At most [limit] candidate keys, no tag payloads. No refilling with further scans. */
    fun candidateUriKeys(limit: Int): List<String>

    /** Exact key only. The adapter must bound the stored byte length before materializing it. */
    fun tagsFor(exactUri: String): String?
}

internal fun interface LocalLabelUriAccess {
    /** Current exact-row metadata access, not account ownership or pixel readback. */
    fun permits(uri: LocalMediaLabelUri, proof: LocalLabelProof): Boolean
}

internal data class LocalLabelHit(val rawKey: String, val score: Int) {
    override fun toString() = "LocalLabelHit(redacted)"
}

internal data class NormalizedLocalLabel(
    val key: String,
    val displayName: String,
    val confidence: Int
) {
    override fun toString() = "NormalizedLocalLabel(redacted)"
}

internal enum class LocalPhotoTopic(val displayName: String) {
    PERSON("人物"), SCENERY("风光"), ARCHITECTURE("建筑"),
    ANIMAL("动物"), PLANT("植物"), FOOD("美食"), SPORT("运动")
}

internal data class LocalTopicCandidate(val topic: LocalPhotoTopic, val confidence: Int) {
    override fun toString() = "LocalTopicCandidate(redacted)"
}

/** Current authorized URI only; never use this result as a public community tag source. */
internal data class LocalPhotoLabelEntry(
    val uriKey: String,
    val labels: List<NormalizedLocalLabel>,
    val topics: List<LocalTopicCandidate>
) {
    override fun toString() = "LocalPhotoLabelEntry(redacted)"
}

internal data class LocalLabelBucket(
    val key: String,
    val displayName: String,
    val count: Int,
    val maxConfidence: Int
) {
    override fun toString() = "LocalLabelBucket(redacted)"
}

internal data class LocalTopicBucket(
    val topic: LocalPhotoTopic,
    val count: Int,
    val maxConfidence: Int
) {
    override fun toString() = "LocalTopicBucket(redacted)"
}

internal sealed interface LocalLabelCatalogResult {
    data object Disabled : LocalLabelCatalogResult
    data object MissingIndex : LocalLabelCatalogResult
    data object Unavailable : LocalLabelCatalogResult

    /** Counts are for this finite local read only, not the entire gallery or an account. */
    data class Loaded(
        val entries: List<LocalPhotoLabelEntry>,
        val labels: List<LocalLabelBucket>,
        val topics: List<LocalTopicBucket>,
        val inspected: Int,
        val authorized: Int,
        val unavailableCount: Int,
        val noLabelsCount: Int,
        val duplicateCount: Int
    ) : LocalLabelCatalogResult {
        override fun toString() =
            "LocalLabelCatalogResult.Loaded(inspected=$inspected, authorized=$authorized)"
    }
}

internal object LocalLabelJson {
    private val integerToken = Regex("^(0|[1-9][0-9]{0,2})$")

    /** The old writer emits a flat JSON object of at most six string -> int labels. */
    fun parse(raw: String): List<LocalLabelHit>? {
        if (raw.length > LOCAL_LABEL_MAX_JSON_BYTES ||
            raw.toByteArray(Charsets.UTF_8).size > LOCAL_LABEL_MAX_JSON_BYTES
        ) return null
        return try {
            JsonReader.of(Buffer().writeUtf8(raw)).use { json ->
                json.isLenient = false
                if (json.peek() != JsonReader.Token.BEGIN_OBJECT) return null
                json.beginObject()
                val seen = HashSet<String>()
                val hits = ArrayList<LocalLabelHit>()
                while (json.hasNext()) {
                    if (hits.size >= LOCAL_LABEL_MAX_HITS) return null
                    val key = json.nextName()
                    if (key.length !in 1..128 || !seen.add(key) ||
                        json.peek() != JsonReader.Token.NUMBER
                    ) return null
                    val token = json.nextString()
                    val score = token.toIntOrNull()
                    if (!integerToken.matches(token) || score == null || score !in 0..100) {
                        return null
                    }
                    if (LocalLabelMapper.canonicalDisplay(key) == null) return null
                    hits += LocalLabelHit(key, score)
                }
                json.endObject()
                if (json.peek() != JsonReader.Token.END_DOCUMENT) return null
                hits
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
    }
}

internal object LocalLabelMapper {
    private val spaces = Regex(" +")
    private val allowed = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} .’'&_-]{0,63}")

    private fun safeText(raw: String): String? {
        if (raw.length !in 1..128 || raw.any {
                Character.isISOControl(it) || Character.getType(it) == Character.FORMAT.toInt()
            }
        ) return null
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
            .replace(spaces, " ")
        return normalized.takeIf { allowed.matches(it) }
    }

    /** Exact use of the existing model dictionary; no substring/prompt classification. */
    internal fun canonicalDisplay(raw: String): String? {
        val name = safeText(raw) ?: return null
        val lower = name.lowercase(Locale.ROOT)
        val translated = labelName(lower)
        return safeText(if (translated == lower) name else translated)
    }

    /** Topic names are conservative display candidates, not photo-genre ground truth. */
    private val topicByLabel: Map<String, LocalPhotoTopic> = buildMap {
        for (name in listOf("人物", "人", "自拍", "儿童", "新娘", "新郎")) {
            put(name, LocalPhotoTopic.PERSON)
        }
        for (name in listOf("山地", "天空", "森林", "河流", "湖泊", "海滩", "日落", "瀑布", "峡谷", "沙漠")) {
            put(name, LocalPhotoTopic.SCENERY)
        }
        for (name in listOf("建筑", "桥梁", "城市天际线", "摩天楼", "大教堂", "城堡", "寺庙", "塔")) {
            put(name, LocalPhotoTopic.ARCHITECTURE)
        }
        for (name in listOf("动物", "鸟", "猫", "狗", "宠物", "蝴蝶", "马")) {
            put(name, LocalPhotoTopic.ANIMAL)
        }
        for (name in listOf("花", "植物", "植被", "树枝", "花瓣")) {
            put(name, LocalPhotoTopic.PLANT)
        }
        for (name in listOf("食物", "美食", "餐食", "热狗", "面包", "蛋糕", "咖啡", "水果", "寿司", "披萨")) {
            put(name, LocalPhotoTopic.FOOD)
        }
        for (name in listOf("运动", "骑行", "跑步", "游泳", "滑雪", "体操", "足球", "马拉松")) {
            put(name, LocalPhotoTopic.SPORT)
        }
    }

    fun labels(hits: List<LocalLabelHit>): List<NormalizedLocalLabel> {
        val byKey = LinkedHashMap<String, NormalizedLocalLabel>()
        for (hit in hits) {
            if (hit.score !in MIN_LABEL_SCORE..100) continue
            val display = canonicalDisplay(hit.rawKey) ?: continue
            val key = display.lowercase(Locale.ROOT)
            val previous = byKey[key]
            if (previous == null || hit.score > previous.confidence ||
                (hit.score == previous.confidence && display < previous.displayName)
            ) {
                byKey[key] = NormalizedLocalLabel(key, display, hit.score)
            }
        }
        return byKey.values.sortedWith(
            compareByDescending<NormalizedLocalLabel> { it.confidence }.thenBy { it.key }
        )
    }

    fun topics(labels: List<NormalizedLocalLabel>): List<LocalTopicCandidate> {
        val byTopic = mutableMapOf<LocalPhotoTopic, Int>()
        for (label in labels) {
            if (label.confidence !in MIN_TOPIC_SCORE..100) continue
            val topic = topicByLabel[label.key] ?: continue
            byTopic[topic] = maxOf(byTopic[topic] ?: 0, label.confidence)
        }
        return byTopic.map { LocalTopicCandidate(it.key, it.value) }.sortedWith(
            compareByDescending<LocalTopicCandidate> { it.confidence }.thenBy { it.topic.name }
        )
    }

    fun labelBuckets(entries: List<LocalPhotoLabelEntry>): List<LocalLabelBucket> =
        entries.groupBy { it.uriKey }.values.flatMap { samePhoto ->
            val labels = samePhoto.flatMap { it.labels }
                .filter { it.confidence in MIN_LABEL_SCORE..100 }
                .groupBy { it.key }
            labels.values.map { group ->
                group.maxWith(compareBy<NormalizedLocalLabel> { it.confidence }
                    .thenByDescending { it.displayName })
            }
        }.groupBy { it.key }.map { (key, labels) ->
            LocalLabelBucket(key, labels.maxWith(
                compareBy<NormalizedLocalLabel> { it.confidence }.thenByDescending { it.displayName }
            ).displayName, labels.size, labels.maxOf { it.confidence })
        }.sortedWith(
            compareByDescending<LocalLabelBucket> { it.count }
                .thenByDescending { it.maxConfidence }.thenBy { it.key }
        )

    fun topicBuckets(entries: List<LocalPhotoLabelEntry>): List<LocalTopicBucket> =
        entries.groupBy { it.uriKey }.values.flatMap { samePhoto ->
            samePhoto.flatMap { it.topics }
                .filter { it.confidence in MIN_TOPIC_SCORE..100 }
                .groupBy { it.topic }.values.map { values -> values.maxBy { it.confidence } }
        }.groupBy { it.topic }.map { (topic, values) ->
            LocalTopicBucket(topic, values.size, values.maxOf { it.confidence })
        }.sortedWith(
            compareByDescending<LocalTopicBucket> { it.count }
                .thenByDescending { it.maxConfidence }.thenBy { it.topic.name }
        )

}

internal object LocalLabelCatalogLoader {
    /** Synchronous bounded read. Cancellation is never translated to a private partial result. */
    fun load(
        source: LocalLabelSource,
        enabled: Boolean,
        store: ExistingLabelStore,
        access: LocalLabelUriAccess,
        checkActive: () -> Unit = {}
    ): LocalLabelCatalogResult {
        checkActive()
        if (!source.claim()) return LocalLabelCatalogResult.Unavailable
        if (!enabled) return LocalLabelCatalogResult.Disabled
        checkActive()
        val opened = try {
            store.open()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            return LocalLabelCatalogResult.Unavailable
        }
        val outcome = try {
            when (opened) {
                LabelStoreOpen.Missing -> {
                    checkActive()
                    LocalLabelCatalogResult.MissingIndex
                }
                LabelStoreOpen.Unavailable -> {
                    checkActive()
                    LocalLabelCatalogResult.Unavailable
                }
                is LabelStoreOpen.Opened -> opened.reader.use { reader ->
                    checkActive()
                    val keys = source.exactKeys ?: reader.candidateUriKeys(LOCAL_LABEL_MAX_DEVICE_KEYS)
                    val cap = if (source.exactKeys == null) {
                        LOCAL_LABEL_MAX_DEVICE_KEYS
                    } else LOCAL_LABEL_MAX_EXPLICIT_KEYS
                    val candidates = keys.take(cap)
                    checkActive()
                    var authorized = 0
                    var unavailable = 0
                    var noLabels = 0
                    var duplicate = 0
                    val seen = HashSet<String>()
                    val entries = ArrayList<LocalPhotoLabelEntry>()
                    for (key in candidates) {
                        checkActive()
                        if (!seen.add(key)) {
                            duplicate += 1
                            continue
                        }
                        val uri = LocalMediaLabelUri.parse(key)
                        if (uri == null) {
                            unavailable += 1
                            continue
                        }
                        val permitted = try {
                            access.permits(uri, source.proof)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            false
                        }
                        checkActive()
                        if (!permitted) {
                            unavailable += 1
                            continue
                        }
                        authorized += 1
                        val raw = try {
                            reader.tagsFor(uri.exact)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            unavailable += 1
                            continue
                        }
                        checkActive()
                        if (raw == null) {
                            noLabels += 1
                            continue
                        }
                        val hits = LocalLabelJson.parse(raw)
                        if (hits == null) {
                            unavailable += 1
                            continue
                        }
                        val labels = LocalLabelMapper.labels(hits)
                        if (labels.isEmpty()) {
                            noLabels += 1
                            continue
                        }
                        entries += LocalPhotoLabelEntry(uri.exact, labels, LocalLabelMapper.topics(labels))
                    }
                    // Recheck authorized labeled rows before exposing a local result. This
                    // is a bounded metadata recheck, not a byte read/identity proof for pixels.
                    val finalEntries = entries.filter { entry ->
                        checkActive()
                        val uri = LocalMediaLabelUri.parse(entry.uriKey)
                        val remainsPermitted = try {
                            uri != null && access.permits(uri, source.proof)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Exception) {
                            false
                        }
                        checkActive()
                        if (!remainsPermitted) {
                            unavailable += 1
                            authorized -= 1
                        }
                        remainsPermitted
                    }
                    checkActive()
                    val result = LocalLabelCatalogResult.Loaded(
                        entries = finalEntries,
                        labels = LocalLabelMapper.labelBuckets(finalEntries),
                        topics = LocalLabelMapper.topicBuckets(finalEntries),
                        inspected = candidates.size,
                        authorized = authorized,
                        unavailableCount = unavailable,
                        noLabelsCount = noLabels,
                        duplicateCount = duplicate
                    )
                    checkActive()
                    result
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            LocalLabelCatalogResult.Unavailable
        }
        checkActive()
        return outcome
    }
}
