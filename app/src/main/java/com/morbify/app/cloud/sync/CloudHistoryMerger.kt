package com.morbify.app.cloud.sync

import com.morbify.app.history.data.PlaybackRecordEntity
import com.morbify.app.history.export.PlaybackRecordJsonParser
import com.morbify.app.history.export.toMorbifyJsonObject
import org.json.JSONArray
import org.json.JSONObject

object CloudHistoryMerger {
    private val KNOWN_TOP_LEVEL_FIELDS = setOf(
        "ts", "platform", "ms_played", "conn_country", "ip_addr",
        "master_metadata_track_name", "master_metadata_album_artist_name",
        "master_metadata_album_album_name", "spotify_track_uri", "episode_name",
        "episode_show_name", "spotify_episode_uri", "audiobook_title", "audiobook_uri",
        "audiobook_chapter_uri", "audiobook_chapter_title", "reason_start", "reason_end",
        "shuffle", "skipped", "offline", "offline_timestamp", "incognito_mode", "morbify",
    )
    private val KNOWN_MORBIFY_FIELDS = setOf(
        "schema_version", "record_id", "artist_name", "started_at", "duration_ms",
        "pause_count", "paused_ms", "seek_count", "start_position_ms", "end_position_ms",
        "is_local_file", "playback_type", "airplane_mode_at_start", "recording_status",
        "last_observed_at", "boundary_reason",
    )

    fun merge(remoteJson: String?, localRecords: List<PlaybackRecordEntity>): MergeResult {
        val remote = parseDocuments(remoteJson ?: "[]")
        val remoteById = remote.associateByTo(linkedMapOf()) { it.record.recordId }
        var changed = false
        val added = linkedSetOf<String>()
        val matched = linkedSetOf<String>()
        val conflicts = linkedSetOf<String>()
        val conflictFields = linkedSetOf<String>()

        localRecords.forEach { local ->
            val localDocument = document(local.toMorbifyJsonObject())
            val existing = remoteById[local.recordId]
            when {
                existing == null -> {
                    remoteById[local.recordId] = localDocument
                    added += local.recordId
                    changed = true
                }
                sameDocument(existing, localDocument) -> matched += local.recordId
                else -> {
                    conflicts += local.recordId
                    conflictFields += differenceFields(existing, localDocument)
                }
            }
        }

        val sorted = remoteById.values.sortedWith(
            compareBy<ParsedCloudRecord>(
                { it.record.endedAtUtcMs ?: it.record.lastObservedAtUtcMs },
                { it.record.recordId },
            ),
        )
        val result = JSONArray()
        sorted.forEach { result.put(it.raw) }
        return MergeResult(
            json = result.toString(2) + "\n",
            changed = changed,
            addedRecordIds = added,
            matchedRecordIds = matched,
            conflictingRecordIds = conflicts,
            conflictFieldNames = conflictFields,
        )
    }

    fun parseForRestore(json: String): List<PlaybackRecordEntity> =
        parseDocumentsForRestore(json).map { it.record }

    internal fun parseDocumentsForRestore(json: String): List<ParsedCloudRecord> =
        parseDocuments(json)

    fun sameRecord(left: PlaybackRecordEntity, right: PlaybackRecordEntity): Boolean =
        PlaybackRecordJsonParser.sameRecord(left, right)

    internal fun sameRecord(remote: ParsedCloudRecord, local: PlaybackRecordEntity): Boolean =
        sameDocument(remote, document(local.toMorbifyJsonObject()))

    internal fun differenceFields(remote: ParsedCloudRecord, local: PlaybackRecordEntity): Set<String> =
        differenceFields(remote, document(local.toMorbifyJsonObject()))

    /** Compares complete month documents without relying on byte size or JSON key order. */
    fun sameDocument(leftJson: String, rightJson: String): Boolean {
        val left = parseDocuments(leftJson).associateBy { it.record.recordId }
        val right = parseDocuments(rightJson).associateBy { it.record.recordId }
        return left.keys == right.keys && left.all { (id, document) ->
            right[id]?.let { sameDocument(document, it) } == true
        }
    }

    private fun parseDocuments(json: String): List<ParsedCloudRecord> {
        val array = parseArray(json)
        val seen = linkedMapOf<String, ParsedCloudRecord>()
        repeat(array.length()) { index ->
            val item = array.opt(index) as? JSONObject
                ?: throw CorruptCloudDataException("Cloud history contains a non-object item")
            val parsed = document(item)
            val previous = seen.putIfAbsent(parsed.record.recordId, parsed)
            if (previous != null) {
                throw CorruptCloudDataException(
                    if (sameDocument(previous, parsed)) {
                        "Cloud history contains a duplicate UUID"
                    } else {
                        "Cloud history contains conflicting duplicate UUIDs"
                    },
                )
            }
        }
        return seen.values.toList()
    }

    private fun document(value: JSONObject): ParsedCloudRecord {
        val record = runCatching { PlaybackRecordJsonParser.parse(value) }
            .getOrElse { throw CorruptCloudDataException("Cloud history record is invalid", it) }
        return ParsedCloudRecord(
            raw = value,
            record = record,
            unknownFields = unknownFields(value),
        )
    }

    private fun sameDocument(left: ParsedCloudRecord, right: ParsedCloudRecord): Boolean =
        PlaybackRecordJsonParser.sameRecord(left.record, right.record) &&
            canonical(left.unknownFields) == canonical(right.unknownFields)

    private fun differenceFields(
        left: ParsedCloudRecord,
        right: ParsedCloudRecord,
    ): Set<String> = buildSet {
        addAll(PlaybackRecordJsonParser.differenceFields(left.record, right.record))
        val unknownNames = left.unknownFields.keys().asSequence().toSet() +
            right.unknownFields.keys().asSequence().toSet()
        unknownNames.forEach { name ->
            val leftValue = left.unknownFields.opt(name)
            val rightValue = right.unknownFields.opt(name)
            if (canonical(leftValue) != canonical(rightValue)) add(name)
        }
    }

    private fun unknownFields(value: JSONObject): JSONObject {
        val unknown = JSONObject()
        value.keys().asSequence()
            .filter { it !in KNOWN_TOP_LEVEL_FIELDS }
            .forEach { key -> unknown.put("top.$key", value.get(key)) }
        val extension = value.optJSONObject("morbify") ?: return unknown
        extension.keys().asSequence()
            .filter { it !in KNOWN_MORBIFY_FIELDS }
            .forEach { key -> unknown.put("morbify.$key", extension.get(key)) }
        return unknown
    }

    private fun parseArray(json: String): JSONArray = try {
        JSONArray(json)
    } catch (exception: RuntimeException) {
        throw CorruptCloudDataException("Cloud history is not a valid JSON array", exception)
    }

    private fun canonical(value: Any?): String = when (value) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> value.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { key ->
            JSONObject.quote(key) + ":" + canonical(value.get(key))
        }
        is JSONArray -> (0 until value.length()).joinToString(",", "[", "]") { canonical(value.get(it)) }
        is Number -> value.toString().toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: value.toString()
        is Boolean -> value.toString()
        is String -> JSONObject.quote(value)
        else -> JSONObject.quote(value.toString())
    }

}

internal data class ParsedCloudRecord(
    val raw: JSONObject,
    val record: PlaybackRecordEntity,
    val unknownFields: JSONObject,
)
