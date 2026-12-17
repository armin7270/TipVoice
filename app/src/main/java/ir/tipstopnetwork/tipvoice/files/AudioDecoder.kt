// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteOrder

/**
 * Decodes an audio (or video-with-audio) file to 16 kHz mono 16-bit PCM, written raw to [out].
 * Plain 16-bit WAV is read directly; everything else (m4a/aac, mp3, ogg/opus, flac, amr, 3gp, webm, mp4) goes
 * through MediaExtractor and MediaCodec. Returns the number of 16 kHz samples written.
 */
object AudioDecoder {
    fun interface Progress { fun update(fraction: Float) }

    fun decode(context: Context, uri: Uri, out: OutputStream, cancelled: () -> Boolean = { false }, progress: Progress = Progress {}): Long =
        decodeWith(
            open = {
                try {
                    context.contentResolver.openInputStream(uri)
                } catch (e: SecurityException) {
                    throw IOException("TipVoice can no longer read this file. Add it again from the Files tab.", e)
                } catch (e: java.io.FileNotFoundException) {
                    throw IOException("The file is no longer there. Add it again from the Files tab.", e)
                }
            },
            compressed = { decodeWithMediaCodec(context, uri, out, cancelled, progress) },
            out = out, cancelled = cancelled, progress = progress,
        )

    /**
     * Reads the header of whatever [open] returns: a 16-bit PCM WAV is converted directly, anything else goes to
     * [compressed] (MediaExtractor + MediaCodec). Visible for tests.
     */
    internal fun decodeWith(
        open: () -> InputStream?, compressed: () -> Long, out: OutputStream,
        cancelled: () -> Boolean = { false }, progress: Progress = Progress {},
    ): Long {
        val stream = open() ?: throw IOException("Could not open the file")
        var wavSamples: Long? = null
        stream.use { input ->
            Pcm.readWavHeader(input)?.let { info -> wavSamples = decodeWavBody(input, info, out, cancelled, progress) }
        }
        // Not a plain WAV (m4a, mp3, ogg, ...): the stream was only sniffed, MediaExtractor opens the file itself.
        return wavSamples ?: compressed()
    }

    /** Converts the data chunk of a 16-bit PCM WAV (positioned after the header). Visible for tests. */
    fun decodeWavBody(input: InputStream, info: Pcm.WavInfo, out: OutputStream, cancelled: () -> Boolean = { false }, progress: Progress = Progress {}): Long {
        val resampler = Pcm.Resampler(info.rate)
        val frameBytes = 2 * info.channels
        val buf = ByteArray(frameBytes * 8192)
        var remaining = info.dataLength
        var written = 0L
        var carry = 0
        while (remaining > 0) {
            if (cancelled()) throw java.util.concurrent.CancellationException()
            val want = minOf(buf.size - carry.toLong(), remaining).toInt()
            val n = input.read(buf, carry, want)
            if (n < 0) break
            remaining -= n
            val have = carry + n
            val usable = have - have % frameBytes
            val samples = Pcm.downmix(Pcm.fromLittleEndianBytes(buf, usable), info.channels)
            val resampled = resampler.process(samples)
            out.write(Pcm.toLittleEndianBytes(resampled))
            written += resampled.size
            carry = have - usable
            if (carry > 0) System.arraycopy(buf, usable, buf, 0, carry)
            if (info.dataLength > 0) progress.update(1f - remaining.toFloat() / info.dataLength)
        }
        return written
    }

    private fun decodeWithMediaCodec(context: Context, uri: Uri, out: OutputStream, cancelled: () -> Boolean, progress: Progress): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IOException("This file has no audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L
            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()
                return drain(extractor, codec, format, durationUs, out, cancelled, progress)
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
        } catch (e: IOException) {
            throw e
        } catch (e: Exception) {
            if (e is java.util.concurrent.CancellationException) throw e
            throw IOException("This audio format could not be decoded on this phone (${e.message ?: e.javaClass.simpleName})", e)
        } finally {
            extractor.release()
        }
    }

    private fun drain(
        extractor: MediaExtractor, codec: MediaCodec, inputFormat: MediaFormat, durationUs: Long,
        out: OutputStream, cancelled: () -> Boolean, progress: Progress
    ): Long {
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var written = 0L
        var channels = inputFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)
        var rate = inputFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, Pcm.RATE)
        var floatPcm = false
        var resampler = Pcm.Resampler(rate)
        while (true) {
            if (cancelled()) throw java.util.concurrent.CancellationException()
            if (!inputDone) {
                val inIndex = codec.dequeueInputBuffer(10_000)
                if (inIndex >= 0) {
                    val buffer = codec.getInputBuffer(inIndex)!!
                    val size = extractor.readSampleData(buffer, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                        if (durationUs > 0) progress.update((extractor.sampleTime.toFloat() / durationUs).coerceIn(0f, 1f))
                        extractor.advance()
                    }
                }
            }
            val outIndex = codec.dequeueOutputBuffer(info, 10_000)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    val f = codec.outputFormat
                    channels = f.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channels)
                    rate = f.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, rate)
                    floatPcm = f.getIntegerOrDefault(MediaFormat.KEY_PCM_ENCODING, 2) == 4 // AudioFormat.ENCODING_PCM_FLOAT
                    resampler = Pcm.Resampler(rate)
                }
                outIndex >= 0 -> {
                    val buffer = codec.getOutputBuffer(outIndex)!!
                    buffer.position(info.offset); buffer.limit(info.offset + info.size)
                    val shorts = if (floatPcm) {
                        val fb = buffer.order(ByteOrder.nativeOrder()).asFloatBuffer()
                        ShortArray(fb.remaining()) { (fb.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
                    } else {
                        val sb = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
                        ShortArray(sb.remaining()).also { sb.get(it) }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    val mono = resampler.process(Pcm.downmix(shorts, channels))
                    out.write(Pcm.toLittleEndianBytes(mono))
                    written += mono.size
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
        }
        progress.update(1f)
        return written
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, def: Int) = if (containsKey(key)) getInteger(key) else def

    /** Writes decoded PCM to [file] atomically (temp file, then rename). */
    fun decodeToFile(context: Context, uri: Uri, file: File, cancelled: () -> Boolean = { false }, progress: Progress = Progress {}): Long {
        val tmp = File(file.path + ".tmp")
        try {
            val n = tmp.outputStream().buffered(256 * 1024).use { decode(context, uri, it, cancelled, progress) }
            if (!tmp.renameTo(file)) throw IOException("Could not store the decoded audio")
            return n
        } finally {
            tmp.delete()
        }
    }
}
