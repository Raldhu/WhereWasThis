package com.example.wherewasthis.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Minimal Server-Sent Events parser. Feed it lines; it returns an [AskEvent] when a blank line
 * ends an event. Kept free of Android/OkHttp types so it is unit-testable on the JVM.
 */
class SseParser {
    private var event = "message"
    private val data = StringBuilder()

    fun feed(line: String): AskEvent? {
        when {
            line.isEmpty() -> return dispatch()
            line.startsWith(":") -> Unit // comment / keep-alive
            line.startsWith("event:") -> event = line.substringAfter(':').trim()
            line.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.substringAfter(':').removePrefix(" "))
            }
        }
        return null
    }

    private fun dispatch(): AskEvent? {
        val payload = data.toString()
        val type = event
        event = "message"
        data.setLength(0)
        if (payload.isEmpty()) return null
        return when (type) {
            "status" -> AskEvent.Status(JSONArray("[$payload]").getString(0))
            "sources" -> AskEvent.Sources(JSONArray(payload).mapObjects { it.toHit() })
            // token data is a JSON string literal, e.g. "\"Hello\"": wrap in an array to decode it
            "token" -> AskEvent.Token(JSONArray("[$payload]").getString(0))
            "done" -> JSONObject(payload).let { o ->
                val cited = o.getJSONArray("cited")
                AskEvent.Done(o.getString("answer"), List(cited.length()) { cited.getInt(it) })
            }
            "error" -> AskEvent.Error(JSONObject(payload).optString("message", "Unknown error"))
            else -> null
        }
    }
}
