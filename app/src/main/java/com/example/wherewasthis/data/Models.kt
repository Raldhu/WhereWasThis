package com.example.wherewasthis.data

data class Media(
    val id: Long,
    val title: String,
    val durationMs: Long?,
    val status: String,
    val error: String?,
    val progress: Float? = null, // 0..1 while transcribing, else null
) {
    val isProcessing get() = status in setOf("queued", "transcribing", "indexing")
    val isReady get() = status == "ready"
}

/** A retrieved transcript chunk: where (media + time range) and what was said. */
data class Hit(
    val chunkId: Long,
    val mediaId: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val score: Double,
    /** Where the matching sentence starts (seek here), and that sentence (show this). */
    val matchMs: Long = startMs,
    val snippet: String = text,
)

data class Segment(val startMs: Long, val endMs: Long, val text: String)

/** Events streamed from POST /ask (Server-Sent Events). */
sealed interface AskEvent {
    data class Status(val message: String) : AskEvent
    data class Sources(val hits: List<Hit>) : AskEvent
    data class Token(val text: String) : AskEvent
    data class Done(val answer: String, val cited: List<Int>) : AskEvent
    data class Error(val message: String) : AskEvent
}
