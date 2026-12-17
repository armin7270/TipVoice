// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import kotlinx.serialization.Serializable

@Serializable
enum class JobStatus {
    QUEUED, DECODING, TRANSCRIBING, CLEANING, DONE, FAILED, CANCELLED,
    /** Was running when the app or phone stopped; Resume carries on from the last finished piece. */
    INTERRUPTED;

    val isActive: Boolean get() = this == QUEUED || this == DECODING || this == TRANSCRIBING || this == CLEANING
    val canResume: Boolean get() = this == FAILED || this == CANCELLED || this == INTERRUPTED
}

/** One piece of the recording and its text. Times are in 16 kHz samples (see [Span]). */
@Serializable
data class JobSegment(
    val start: Long,
    val end: Long,
    /** Null until transcribed. Empty means the piece had no words. */
    val text: String? = null,
    /** Set when TranscriptGuard removed a loop or a foreign-script word. */
    val guarded: Boolean = false,
    val cleaned: Boolean = false,
) {
    val span: Span get() = Span(start, end)
    val done: Boolean get() = text != null
}

/** A file transcription job; persisted as JSON, with its decoded audio in a .pcm file beside it. */
@Serializable
data class FileJob(
    val id: String,
    val title: String,
    val sourceName: String,
    val sourceUri: String,
    val createdAt: Long,
    val profileId: String,
    val profileName: String = "",
    val onDevice: Boolean = false,
    /** A single language code to lock to, or null for the profile's languages. */
    val language: String? = null,
    /** Languages the transcript guard allows (the profile's, or [language]). */
    val guardLanguages: List<String> = emptyList(),
    val cleanup: Boolean = false,
    val status: JobStatus = JobStatus.QUEUED,
    val decodeProgress: Float = 0f,
    val durationMs: Long = 0,
    val segments: List<JobSegment> = emptyList(),
    /** True once the audio was decoded and split, so a resume skips straight to transcription. */
    val prepared: Boolean = false,
    val error: String? = null,
    val updatedAt: Long = createdAt,
) {
    val doneSegments: Int get() = segments.count { it.done }
    val progress: Float get() = when {
        status == JobStatus.DONE -> 1f
        !prepared -> decodeProgress * 0.1f
        segments.isEmpty() -> 1f
        else -> 0.1f + 0.9f * doneSegments / segments.size
    }
    val paragraphs: List<Paragraph> get() = segments.filter { !it.text.isNullOrBlank() }
        .map { Paragraph(it.span.startMs, it.text!!.trim()) }
}

data class Paragraph(val startMs: Long, val text: String)
