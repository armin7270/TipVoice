// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PcmDecoderTest {
    private fun sine(rate: Int, seconds: Double, hz: Double, amp: Double = 12000.0) =
        ShortArray((rate * seconds).toInt()) { (amp * sin(2 * PI * hz * it / rate)).toInt().toShort() }

    private fun zeroCrossings(s: ShortArray) = (1 until s.size).count { (s[it - 1] < 0) != (s[it] < 0) }

    /** A 16-bit PCM WAV with an extra chunk before data, like many recorders write. */
    private fun wav(samples: ShortArray, rate: Int, channels: Int): ByteArray {
        val data = Pcm.toLittleEndianBytes(samples)
        val list = "LIST".toByteArray() + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(5).array() + byteArrayOf(1, 2, 3, 4, 5, 0)
        val fmt = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(channels.toShort()); putInt(rate)
            putInt(rate * channels * 2); putShort((channels * 2).toShort()); putShort(16)
        }.array()
        val dataHead = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply { put("data".toByteArray()); putInt(data.size) }.array()
        val body = "WAVE".toByteArray() + fmt + list + dataHead + data
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply { put("RIFF".toByteArray()); putInt(body.size) }.array() + body
    }

    @Test fun downmixAveragesChannels() {
        val stereo = shortArrayOf(100, 300, -200, 200, 32767, 32767)
        assertEquals(listOf<Short>(200, 0, 32767), Pcm.downmix(stereo, 2).toList())
        assertEquals(stereo.toList(), Pcm.downmix(stereo, 1).toList())
    }

    @Test fun resamplerKeepsLengthAndPitch() {
        for (rate in listOf(8000, 22050, 44100, 48000)) {
            val src = sine(rate, 2.0, 440.0)
            val r = Pcm.Resampler(rate)
            // Feed in uneven chunks to exercise the carried state.
            val out = ArrayList<Short>()
            var i = 0; var n = 777
            while (i < src.size) { val end = minOf(src.size, i + n); out += r.process(src.copyOfRange(i, end)).toList(); i = end; n = n * 3 % 5000 + 100 }
            val res = out.toShortArray()
            assertTrue("rate $rate length ${res.size}", abs(res.size - 32000) <= 4)
            // 440 Hz for 2 s = 1760 zero crossings.
            assertTrue("rate $rate crossings ${zeroCrossings(res)}", abs(zeroCrossings(res) - 1760) <= 6)
        }
    }

    @Test fun sixteenKhzPassesThrough() {
        val src = sine(16000, 0.5, 300.0)
        assertEquals(src.toList(), Pcm.Resampler(16000).process(src).toList())
    }

    @Test fun wavHeaderSkipsUnknownChunks() {
        val bytes = wav(sine(44100, 0.1, 200.0), 44100, 1)
        val info = Pcm.readWavHeader(ByteArrayInputStream(bytes))
        assertNotNull(info)
        assertEquals(44100, info!!.rate); assertEquals(1, info.channels); assertEquals(8820L, info.dataLength)
    }

    @Test fun nonWavFallsThroughToMediaCodec() {
        assertNull(Pcm.readWavHeader(ByteArrayInputStream("ID3\u0004 not a wav file at all".toByteArray())))
        // 8-bit or float WAV is left to MediaCodec too.
        val b = wav(ShortArray(10), 8000, 1); b[34] = 8
        assertNull(Pcm.readWavHeader(ByteArrayInputStream(b)))
    }

    @Test fun decodesStereo44kWavTo16kMono() {
        val rate = 44100
        val left = sine(rate, 3.0, 500.0)
        val stereo = ShortArray(left.size * 2) { left[it / 2] }
        val input = ByteArrayInputStream(wav(stereo, rate, 2))
        val info = Pcm.readWavHeader(input)!!
        val out = ByteArrayOutputStream()
        var lastProgress = 0f
        val n = AudioDecoder.decodeWavBody(input, info, out, progress = { lastProgress = it })
        val pcm = Pcm.fromLittleEndianBytes(out.toByteArray())
        assertEquals(n, pcm.size.toLong())
        assertTrue("samples $n", abs(n - 48000) <= 4)
        assertTrue(abs(zeroCrossings(pcm) - 3000) <= 8)
        assertEquals(1f, lastProgress, 0.001f)
    }
}
