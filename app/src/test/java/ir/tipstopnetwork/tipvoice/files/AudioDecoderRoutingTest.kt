// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Which path a file takes: WAV is converted directly, everything else goes to MediaExtractor/MediaCodec. */
class AudioDecoderRoutingTest {
    private fun wav16k(samples: ShortArray): ByteArray {
        val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { samples.forEach { putShort(it) } }.array()
        val fmt = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(16000)
            putInt(32000); putShort(2); putShort(16)
        }.array()
        val dataHead = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply { put("data".toByteArray()); putInt(data.size) }.array()
        val body = "WAVE".toByteArray() + fmt + dataHead + data
        return ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).apply { put("RIFF".toByteArray()); putInt(body.size) }.array() + body
    }

    @Test fun compressedFileGoesToMediaCodecPathInsteadOfFailing() {
        // An m4a starts with an MP4 "ftyp" box, not RIFF. This used to end in "Could not open the file".
        val m4a = ByteArray(4096) { (it * 7).toByte() }.also { "\u0000\u0000\u0000\u0020ftypM4A ".toByteArray().copyInto(it) }
        var compressedCalls = 0
        val out = ByteArrayOutputStream()
        val written = AudioDecoder.decodeWith({ ByteArrayInputStream(m4a) }, { compressedCalls++; 123L }, out)
        assertEquals(123L, written)
        assertEquals(1, compressedCalls)
        assertEquals(0, out.size())
    }

    @Test fun shortAndEmptyNonWavFilesAlsoGoToMediaCodecPath() {
        for (bytes in listOf(ByteArray(0), ByteArray(5) { 1 }, "ID3".toByteArray() + ByteArray(100))) {
            var called = false
            AudioDecoder.decodeWith({ ByteArrayInputStream(bytes) }, { called = true; 0L }, ByteArrayOutputStream())
            assertTrue("size ${bytes.size}", called)
        }
    }

    @Test fun wavIsConvertedDirectlyAndSkipsMediaCodec() {
        val samples = ShortArray(1600) { (it % 100 * 100).toShort() }
        val out = ByteArrayOutputStream()
        val written = AudioDecoder.decodeWith({ ByteArrayInputStream(wav16k(samples)) }, { fail("WAV must not use MediaCodec"); 0L }, out)
        assertEquals(1600L, written)
        assertArrayEquals(Pcm.toLittleEndianBytes(samples), out.toByteArray())
    }

    @Test fun unreadableFileReportsAClearError() {
        try {
            AudioDecoder.decodeWith({ null }, { 0L }, ByteArrayOutputStream())
            fail("expected IOException")
        } catch (e: IOException) {
            assertTrue(e.message!!.contains("فایل") || e.message!!.contains("file"))
        }
    }
}
