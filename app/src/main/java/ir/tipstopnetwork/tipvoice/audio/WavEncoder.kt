package ir.tipstopnetwork.tipvoice.audio

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

object WavEncoder {
    const val DEFAULT_SAMPLE_RATE = 16_000
    const val CHANNELS = 1
    const val BITS_PER_SAMPLE = 16

    fun encodePcm16ToWav(
        pcmSamples: ShortArray,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): ByteArray {
        val dataSize = pcmSamples.size * 2
        val byteRate = sampleRate * CHANNELS * (BITS_PER_SAMPLE / 8)
        val blockAlign = CHANNELS * (BITS_PER_SAMPLE / 8)
        val totalChunkSize = 36 + dataSize

        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)

        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalChunkSize)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))

        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(CHANNELS.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(blockAlign.toShort())
        header.putShort(BITS_PER_SAMPLE.toShort())

        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)

        out.write(header.array())

        val pcmBytes = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in pcmSamples) {
            pcmBytes.putShort(sample)
        }
        out.write(pcmBytes.array())
        return out.toByteArray()
    }

    fun createSilenceWav(
        durationMs: Int = 1_000,
        sampleRate: Int = DEFAULT_SAMPLE_RATE
    ): ByteArray {
        val sampleCount = ((sampleRate.toLong() * durationMs) / 1_000L).toInt().coerceAtLeast(1)
        return encodePcm16ToWav(ShortArray(sampleCount), sampleRate)
    }
}
