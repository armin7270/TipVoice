// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.text

/**
 * Chooses between the final whole-recording transcript and the cleaned live-preview text.
 *
 * The final pass is authoritative, with two guards so a good live transcript is never lost:
 * - an empty or much shorter final (a decode hiccup) falls back to the live text;
 * - a final that is exactly the live text minus a short tail (0.1.2 device log: liveChars=62,
 *   final chars=61 — the last word fragment was shaved off) keeps the live tail instead of
 *   silently dropping the end of the sentence.
 */
object FinalTextChoice {

    /** Longest live-only tail that may be kept over the final text. */
    const val MAX_KEPT_TAIL_CHARS = 24

    fun choose(finalText: String, liveCleaned: String): String {
        if (liveCleaned.isBlank()) return finalText
        if (finalText.isBlank() || finalText.length < liveCleaned.length / 2) return liveCleaned
        if (liveCleaned.length > finalText.length &&
            liveCleaned.length - finalText.length <= MAX_KEPT_TAIL_CHARS &&
            normalize(liveCleaned).startsWith(normalize(finalText))
        ) {
            return liveCleaned
        }
        return finalText
    }

    /** Comparison form: whitespace and edge punctuation removed, so "سلام." matches "سلام". */
    private fun normalize(text: String): String =
        text.filter { !it.isWhitespace() && it !in ".,!?؟،؛;:…\"'«»()[]{}<>-–—" }
}
