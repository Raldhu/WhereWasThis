package com.example.wherewasthis

import com.example.wherewasthis.data.AskEvent
import com.example.wherewasthis.data.SseParser
import com.example.wherewasthis.ui.common.formatMs
import com.example.wherewasthis.ui.player.Turn
import com.example.wherewasthis.ui.player.PlayerViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SseParserTest {
    private fun parse(raw: String): List<AskEvent> {
        val p = SseParser()
        return raw.lines().mapNotNull(p::feed)
    }

    @Test fun parsesFullAskStream() {
        val events = parse(
            """
            event: sources
            data: [{"chunk_id": 1, "media_id": 2, "title": "T", "start_ms": 5000, "end_ms": 9000, "text": "hi", "score": 0.9}]

            event: token
            data: "He said "

            event: token
            data: "hi [1]."

            event: done
            data: {"answer": "He said hi [1].", "cited": [1]}

            """.trimIndent() + "\n"
        )
        assertEquals(4, events.size)
        assertEquals(5000L, (events[0] as AskEvent.Sources).hits.single().startMs)
        assertEquals("He said ", (events[1] as AskEvent.Token).text)
        assertEquals(listOf(1), (events[3] as AskEvent.Done).cited)
    }

    @Test fun parsesStatusAndExactMatch() {
        val events = parse(
            "event: status\ndata: \"Reading\"\n\n" +
                "event: sources\ndata: [{\"chunk_id\": 1, \"media_id\": 2, \"title\": \"T\", \"start_ms\": 8000, " +
                "\"end_ms\": 50000, \"text\": \"long chunk\", \"score\": 0.3, \"match_ms\": 31000, \"snippet\": \"Babe Ruth\"}]\n\n"
        )
        assertEquals("Reading", (events[0] as AskEvent.Status).message)
        val hit = (events[1] as AskEvent.Sources).hits.single()
        assertEquals(31000L, hit.matchMs)
        assertEquals("Babe Ruth", hit.snippet)
    }

    @Test fun decodesEscapedTokens() {
        val events = parse("event: token\ndata: \"line\\n\\\"quoted\\\"\"\n\n")
        assertEquals("line\n\"quoted\"", (events.single() as AskEvent.Token).text)
    }

    @Test fun reducerAccumulatesTokens() {
        var s = Turn("q")
        s = PlayerViewModel.reduce(s, AskEvent.Token("a"))
        s = PlayerViewModel.reduce(s, AskEvent.Token("b"))
        assertEquals("ab", s.answer)
        s = PlayerViewModel.reduce(s, AskEvent.Error("boom"))
        assertTrue(!s.streaming && s.error == "boom")
    }

    @Test fun formatsTimestamps() {
        assertEquals("1:15", formatMs(75_000))
        assertEquals("1:02:05", formatMs(3_725_000))
    }
}
