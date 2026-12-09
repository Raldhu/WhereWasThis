package com.example.wherewasthis.data

import org.json.JSONArray
import org.json.JSONObject

// Android ships org.json, so we parse by hand instead of adding a serialization plugin.

internal fun JSONObject.optNullableString(key: String): String? =
    if (isNull(key)) null else optString(key)

internal fun JSONObject.toMedia() = Media(
    id = getLong("id"),
    title = getString("title"),
    durationMs = if (isNull("duration_ms")) null else getLong("duration_ms"),
    status = getString("status"),
    error = optNullableString("error"),
    progress = if (!has("progress") || isNull("progress")) null else getDouble("progress").toFloat(),
)

internal fun JSONObject.toHit(): Hit {
    val start = getLong("start_ms")
    val text = getString("text")
    return Hit(
        chunkId = getLong("chunk_id"),
        mediaId = getLong("media_id"),
        title = getString("title"),
        startMs = start,
        endMs = getLong("end_ms"),
        text = text,
        score = getDouble("score"),
        matchMs = if (has("match_ms") && !isNull("match_ms")) getLong("match_ms") else start,
        snippet = optNullableString("snippet") ?: text,
    )
}

internal fun JSONObject.toSegment() = Segment(getLong("start_ms"), getLong("end_ms"), getString("text"))

internal inline fun <T> JSONArray.mapObjects(f: (JSONObject) -> T): List<T> =
    List(length()) { f(getJSONObject(it)) }
