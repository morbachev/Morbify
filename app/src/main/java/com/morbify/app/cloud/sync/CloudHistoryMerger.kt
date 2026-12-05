package com.morbify.app.cloud.sync

import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.export.PlaybackRecordJsonParser
import com.morbify.app.history.export.toMorbifyJsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

object CloudHistoryMerger {
    fun merge(remoteJson: String?, localRecords: List<PlaybackRecordEntity>): MergeResult {
        val remote = parseArray(remoteJson ?: "[]")
        val remoteObjects = mutableListOf<JSONObject>()
        val remoteById = linkedMapOf<String, JSONObject>()
        repeat(remote.length()) { index ->
            val item = remote.opt(index) as? JSONObject
                ?: throw CorruptCloudDataException("Cloud history contains a non-object item")
            remoteObjects += item
            val id = recordId(item) ?: throw CorruptCloudDataException("Cloud history record has no Morbify UUID")
            val previous = remoteById.putIfAbsent(id, item)
            if (previous != null) {
                if (canonical(previous) != canonical(item)) {
                    throw CorruptCloudDataException("Cloud history contains conflicting duplicate UUIDs")
                }
                throw CorruptCloudDataException("Cloud history contains a duplicate UUID")
            }
        }

        var changed = false
        val synchronized = linkedSetOf<String>()
        val conflicts = linkedSetOf<String>()
        localRecords.forEach { local ->
            val localJson = local.toMorbifyJsonObject()
            val existing = remoteById[local.recordId]
            when {
                existing == null -> {
                    remoteObjects += localJson
                    remoteById[local.recordId] = localJson
                    synchronized += local.recordId
                    changed = true
                }
                canonical(existing) == canonical(localJson) -> synchronized += local.recordId
                else -> conflicts += local.recordId
            }
        }

        val sorted = remoteObjects.sortedWith(
            compareBy<JSONObject>({ effectiveTimestamp(it) }, { recordId(it).orEmpty() }),
        )
        val result = JSONArray()
        sorted.forEach(result::put)
        return MergeResult(
            json = result.toString(2) + "\n",
            changed = changed,
            synchronizedRecordIds = synchronized,
            conflictingRecordIds = conflicts,
        )
    }

    fun parseForRestore(json: String): List<PlaybackRecordEntity> {
        val array = parseArray(json)
        val seen = mutableSetOf<String>()
        return buildList {
            repeat(array.length()) { index ->
                val item = array.opt(index) as? JSONObject
                    ?: throw CorruptCloudDataException("Cloud history contains a non-object item")
                val record = runCatching { PlaybackRecordJsonParser.parse(item) }
                    .getOrElse { throw CorruptCloudDataException("Cloud history record is invalid", it) }
                if (!seen.add(record.recordId)) {
                    throw CorruptCloudDataException("Cloud history contains a duplicate UUID")
                }
                add(record)
            }
        }
    }

    fun sameRecord(left: PlaybackRecordEntity, right: PlaybackRecordEntity): Boolean =
        canonical(left.toMorbifyJsonObject()) == canonical(right.toMorbifyJsonObject())

    private fun parseArray(json: String): JSONArray = try {
        JSONArray(json)
    } catch (exception: RuntimeException) {
        throw CorruptCloudDataException("Cloud history is not a valid JSON array", exception)
    }

    private fun recordId(value: JSONObject): String? = runCatching {
        value.getJSONObject("morbify").getString("record_id")
    }.getOrNull()

    private fun effectiveTimestamp(value: JSONObject): String {
        if (!value.isNull("ts")) {
            val ts = value.optString("ts")
            if (runCatching { Instant.parse(ts) }.isSuccess) return ts
        }
        return runCatching {
            value.getJSONObject("morbify").getString("last_observed_at")
        }.getOrDefault("9999-12-31T23:59:59Z")
    }

    private fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { key ->
            JSONObject.quote(key) + ":" + canonical(value.get(key))
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it)) }
        is String -> JSONObject.quote(value)
        is Number, is Boolean -> value.toString()
        else -> JSONObject.quote(value.toString())
    }
}
