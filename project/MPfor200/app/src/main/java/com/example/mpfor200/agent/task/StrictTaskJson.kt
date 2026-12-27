package com.example.mpfor200.agent.task

import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import okio.Buffer

internal class TaskJsonError(val code: String) : IllegalArgumentException(code)
internal fun taskJsonRequire(condition: Boolean, code: String = "schema_invalid") {
    if (!condition) throw TaskJsonError(code)
}
private data class NumberToken(val raw: String)

/** Strict token reader avoids optInt/optBoolean coercion, duplicate keys and unknown security fields. */
internal object StrictTaskJson {
    const val MAX_BYTES = 1024 * 1024
    fun parse(text: String): Map<String, Any?> {
        taskJsonRequire(text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES)
        val reader = JsonReader.of(Buffer().writeUtf8(text))
        val value = read(reader, 0)
        taskJsonRequire(reader.peek() == JsonReader.Token.END_DOCUMENT)
        return taskObject(value)
    }
    private fun read(r: JsonReader, depth: Int): Any? {
        taskJsonRequire(depth <= 24)
        return when (r.peek()) {
            JsonReader.Token.BEGIN_OBJECT -> {
                val values = linkedMapOf<String, Any?>()
                r.beginObject()
                while (r.hasNext()) {
                    val name = r.nextName()
                    taskJsonRequire(name !in values, "duplicate_field")
                    values[name] = read(r, depth + 1)
                }
                r.endObject()
                values
            }
            JsonReader.Token.BEGIN_ARRAY -> {
                val values = mutableListOf<Any?>()
                r.beginArray()
                while (r.hasNext()) values.add(read(r, depth + 1))
                r.endArray()
                values
            }
            JsonReader.Token.STRING -> r.nextString()
            JsonReader.Token.NUMBER -> NumberToken(r.nextString())
            JsonReader.Token.BOOLEAN -> r.nextBoolean()
            JsonReader.Token.NULL -> r.nextNull<Any>()
            else -> throw TaskJsonError("schema_invalid")
        }
    }
    fun encode(value: Map<String, Any?>): String {
        val buffer = Buffer()
        JsonWriter.of(buffer).use { w -> w.serializeNulls = true; w.jsonValue(value) }
        return buffer.readUtf8()
    }
}

@Suppress("UNCHECKED_CAST")
internal fun taskObject(value: Any?): Map<String, Any?> = value as? Map<String, Any?> ?: throw TaskJsonError("schema_invalid")
internal fun taskList(value: Any?): List<Any?> = value as? List<Any?> ?: throw TaskJsonError("schema_invalid")
internal fun taskString(value: Any?): String = value as? String ?: throw TaskJsonError("schema_invalid")
internal fun taskBool(value: Any?): Boolean = value as? Boolean ?: throw TaskJsonError("schema_invalid")
internal fun taskLong(value: Any?): Long {
    val raw = (value as? NumberToken)?.raw ?: throw TaskJsonError("schema_invalid")
    taskJsonRequire(raw.matches(Regex("-?(0|[1-9][0-9]*)")))
    return raw.toLongOrNull() ?: throw TaskJsonError("schema_invalid")
}
internal fun taskInt(value: Any?): Int {
    val n = taskLong(value)
    taskJsonRequire(n in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
    return n.toInt()
}
internal fun taskNumber(value: Any?): Double {
    val raw = (value as? NumberToken)?.raw ?: throw TaskJsonError("schema_invalid")
    return raw.toDoubleOrNull()?.takeIf { it.isFinite() } ?: throw TaskJsonError("schema_invalid")
}
internal fun Map<String, Any?>.taskKeys(required: Set<String>, optional: Set<String> = emptySet()) {
    taskJsonRequire(keys.containsAll(required) && keys.all { it in required || it in optional })
}
internal fun Map<String, Any?>.taskStrings(name: String): List<String> = taskList(get(name)).map(::taskString)
