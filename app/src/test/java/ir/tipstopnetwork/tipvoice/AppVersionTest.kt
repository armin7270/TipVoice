package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.version.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionTest {

    @Test
    fun tagOverridesFallbackAndComputesVersionCode() {
        val v = AppVersion.resolve("v0.2.1", fallbackName = "0.0.0", fallbackCode = 1)
        assertEquals("0.2.1", v.name)
        assertEquals(201, v.code)
        assertTrue(v.code > 1) // higher than the v0.2.0 APK
    }

    @Test
    fun branchNameOnAPrBuildDoesNotOverrideFallback() {
        val v = AppVersion.resolve("feat/release-version-source", "0.2.1", 201)
        assertEquals("0.2.1", v.name)
        assertEquals(201, v.code)
    }

    @Test
    fun footerUsesTheResolvedNameAndIsNotHardcodedToV01() {
        val text = AppVersion("0.2.1", 201).footerPrefix() +
            " — Pipeline design inspired by cjpais/Handy (MIT). No cloud SDKs, no analytics."
        assertEquals("TipVoice v0.2.1 — Pipeline design inspired by cjpais/Handy (MIT). No cloud SDKs, no analytics.", text)
        assertFalse(text.contains("v0.1"))
        assertFalse(AppVersion("0.2.0", 200).footerPrefix() == "TipVoice v0.1")
    }

    @Test
    fun laterPatchHasHigherCode() {
        val a = AppVersion.resolve("v0.2.0", "x", 0)
        val b = AppVersion.resolve("v0.2.1", "x", 0)
        assertEquals(200, a.code)
        assertEquals(201, b.code)
        assertTrue(b.code > a.code)
    }
}
