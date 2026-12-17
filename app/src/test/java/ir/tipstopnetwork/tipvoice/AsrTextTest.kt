package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.audio.WavEncoder
import ir.tipstopnetwork.tipvoice.engine.AsrText
import org.junit.Assert.assertEquals
import org.junit.Test

class AsrTextTest {
    @Test fun joinsWordsWithSpacesExceptJoinedUnits() {
        assertEquals("Hello, world.", AsrText.join("""[{"text":"Hello,","start":0,"end":1},{"text":"world.","start":1,"end":2}]"""))
        assertEquals("你好世界", AsrText.join("""[{"text":"你"},{"text":"好","join":true},{"text":"世","join":true},{"text":"界","join":true}]"""))
        assertEquals("One.\n\nTwo", AsrText.join("""[{"text":"One."},{"text":"\n\n","join":true},{"text":"Two"}]"""))
        assertEquals("", AsrText.join("not json"))
    }

    @Test fun parsesLanguageLine() {
        assertEquals("fa" to "سلام دنیا", AsrText.parse("fa\n[{\"text\":\"سلام\"},{\"text\":\"دنیا\"}]"))
        assertEquals(null to "", AsrText.parse("en"))
    }

    @Test fun wavToFloatsReadsPcm16() {
        val wav = WavEncoder.encodePcm16ToWav(shortArrayOf(0, 16384, -32768))
        val f = AsrText.wavToFloats(wav)
        assertEquals(3, f.size)
        assertEquals(0f, f[0])
        assertEquals(0.5f, f[1])
        assertEquals(-1f, f[2])
    }
}
