// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Sample-format helpers for turning decoded audio into the 16 kHz mono 16-bit PCM the engines take. */
object Pcm {
    const val RATE = 16_000

    /** Interleaved 16-bit samples with [channels] channels to mono by averaging. */
    fun downmix(interleaved: ShortArray, channels: Int): ShortArray {
        if (channels <= 1) return interleaved
        val frames = interleaved.size / channels
        return ShortArray(frames) { f ->
            var sum = 0
            for (c in 0 until channels) sum += interleaved[f * channels + c]
            (sum / channels).toShort()
        }
    }

    /**
     * Streaming linear resampler to [RATE]. Feed chunks in order; it keeps the fractional position and the last
     * sample between chunks, so chunk boundaries do not click.
     */
    class Resampler(private val fromRate: Int, private val toRate: Int = RATE) {
        private val step = fromRate.toDouble() / toRate
        private var pos = 0.0
        private var prev: Short = 0
        private var primed = false

        fun process(input: ShortArray): ShortArray {
            if (fromRate == toRate) return input
            if (input.isEmpty()) return input
            // Virtual stream: prev (index -1) followed by input.
            val out = ShortArray(((input.size + 1) / step).toInt() + 2)
            var n = 0
            if (!primed) { pos = 0.0; primed = true; prev = input[0] }
            while (true) {
                val i = Math.floor(pos).toInt() // index into input, -1 means prev
                if (i + 1 >= input.size) break
                val frac = pos - i
                val a = if (i < 0) prev.toInt() else input[i].toInt()
                val b = input[i + 1].toInt()
                out[n++] = (a + (b - a) * frac).toInt().toShort()
                pos += step
            }
            pos -= input.size
            prev = input[input.size - 1]
            return out.copyOf(n)
        }
    }

    fun toLittleEndianBytes(samples: ShortArray, offset: Int = 0, count: Int = samples.size - offset): ByteArray {
        val bb = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in offset until offset + count) bb.putShort(samples[i])
        return bb.array()
    }

    fun fromLittleEndianBytes(bytes: ByteArray, length: Int = bytes.size): ShortArray {
        val sb = ByteBuffer.wrap(bytes, 0, length - length % 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(sb.remaining()).also { sb.get(it) }
    }

    data class WavInfo(val rate: Int, val channels: Int, val bits: Int, val dataOffset: Long, val dataLength: Long)

    /** Reads a PCM WAV header (16-bit integer only). Returns null for anything else, which then goes to MediaCodec. */
    fun readWavHeader(input: InputStream): WavInfo? {
        val head = ByteArray(12)
        if (input.readNBytesCompat(head) < 12) return null
        if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") return null
        var offset = 12L
        var rate = 0; var channels = 0; var bits = 0; var format = 0
        val chunk = ByteArray(8)
        while (true) {
            if (input.readNBytesCompat(chunk) < 8) return null
            offset += 8
            val id = String(chunk, 0, 4, Charsets.US_ASCII)
            val len = ByteBuffer.wrap(chunk, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
            if (id == "fmt ") {
                val fmt = ByteArray(len.toInt())
                if (input.readNBytesCompat(fmt) < fmt.size) return null
                val b = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                format = b.short.toInt(); channels = b.short.toInt(); rate = b.int; b.int; b.short; bits = b.short.toInt()
                offset += len
                if (len % 2 == 1L) { input.skip(1); offset++ }
            } else if (id == "data") {
                if (format != 1 || bits != 16 || channels <= 0 || rate <= 0) return null
                return WavInfo(rate, channels, bits, offset, len)
            } else {
                input.skipFully(len + (len % 2)); offset += len + (len % 2)
            }
        }
    }

    private fun InputStream.readNBytesCompat(buf: ByteArray): Int {
        var total = 0
        while (total < buf.size) {
            val n = read(buf, total, buf.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun InputStream.skipFully(n: Long) {
        var left = n
        while (left > 0) {
            val s = skip(left)
            if (s <= 0) { if (read() < 0) return; left-- } else left -= s
        }
    }
}
