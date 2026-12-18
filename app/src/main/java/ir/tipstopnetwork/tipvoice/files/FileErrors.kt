// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import ir.tipstopnetwork.tipvoice.ui.t
import java.io.IOException

/** Clear bilingual errors for file transcription; never carries a file name, path or transcript text. */
object FileErrors {
    fun empty() = IOException(t("این فایل صوتی خالی است یا صدایی در آن پیدا نشد.", "This audio file is empty or has no sound."))
    fun tooShort() = IOException(t("این فایل خیلی کوتاه است؛ یک ویس یا فایل صوتی طولانی‌تر انتخاب کن.", "This file is too short; pick a longer voice note or recording."))
    fun unreadable() = IOException(t("TipVoice دیگر نمی‌تواند این فایل را بخواند. آن را دوباره از بخش فایل‌ها انتخاب کن.", "TipVoice can no longer read this file. Add it again from the Files tab."))
    fun missing() = IOException(t("این فایل دیگر سر جایش نیست. آن را دوباره از بخش فایل‌ها انتخاب کن.", "The file is no longer there. Add it again from the Files tab."))
    fun noAudioTrack() = IOException(t("در این فایل هیچ صدایی پیدا نشد.", "This file has no audio track."))
    fun unsupported(format: String? = null): IOException {
        val suffix = format?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return IOException(t(
            "فرمت این فایل روی این گوشی پشتیبانی نمی‌شود$suffix. فایل m4a، mp3، ogg، opus، wav، aac یا flac انتخاب کن.",
            "This file format is not supported on this phone$suffix. Pick an m4a, mp3, ogg, opus, wav, aac or flac file.",
        ))
    }
    fun corrupt() = IOException(t("این فایل صوتی خراب است یا کامل دانلود نشده؛ یک فایل سالم انتخاب کن.", "This audio file is damaged or incomplete; pick a healthy file."))
    fun storeFailed() = IOException(t("ذخیرهٔ صدای خوانده‌شده ممکن نشد؛ فضای خالی گوشی را بررسی کن.", "Could not store the decoded audio; check the phone's free space."))
    fun profileRemoved() = t("پروفایل این رونویسی حذف شده است؛ دوباره از بخش فایل‌ها شروع کن.", "The profile used for this job was removed. Start again from the Files tab.")
    fun engineUnavailable() = t("موتور روی گوشی در دسترس نیست؛ بستهٔ فارسی آفلاین را بررسی کن.", "The on-device engine is not available; check the offline Persian pack.")
    fun pieceFailed(index: Int, total: Int, detail: String) = t(
        "بخش ${index + 1} از $total ناموفق بود: $detail",
        "Piece ${index + 1} of $total: $detail",
    )

    /** Maps decoder/engine failures to a safe, clear message without leaking paths or raw codec text. */
    fun message(e: Throwable): String {
        val raw = e.message.orEmpty()
        return when {
            raw.isBlank() -> corrupt().message!!
            // Already-localised messages from this object pass through.
            raw.contains("فایل") || raw.contains("پروفایل") || raw.contains("موتور") ||
                raw.startsWith("This ") || raw.startsWith("TipVoice can") || raw.startsWith("The file") ||
                raw.startsWith("Could not store") -> raw
            raw.contains("no audio track", true) -> noAudioTrack().message!!
            raw.contains("could not be decoded", true) || raw.contains("unsupported", true) ||
                raw.contains("codec", true) || raw.contains("extractor", true) -> unsupported().message!!
            raw.contains("no longer read", true) -> unreadable().message!!
            raw.contains("no longer there", true) || raw.contains("not found", true) -> missing().message!!
            else -> corrupt().message!!
        }
    }

    /** Extension only (m4a/mp3/...), safe for diagnostics; never the file name or path. */
    fun formatOf(sourceName: String): String =
        sourceName.substringAfterLast('.', "").lowercase()
            .filter { it.isLetterOrDigit() }.take(8).ifBlank { "unknown" }
}
