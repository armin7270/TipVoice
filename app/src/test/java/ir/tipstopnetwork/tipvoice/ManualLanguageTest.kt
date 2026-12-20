// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.DictationLanguageMode
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.ui.defaultJobLanguage
import org.junit.Assert.assertEquals
import org.junit.Test

class ManualLanguageTest {
    @Test fun onlyManualPersianAndAzerbaijaniModesExist() {
        assertEquals(
            listOf(DictationLanguageMode.PERSIAN, DictationLanguageMode.AZERBAIJANI),
            DictationLanguageMode.entries,
        )
        assertEquals(DictationLanguageMode.PERSIAN, DictationLanguageMode.fromStored("auto"))
        assertEquals(DictationLanguageMode.PERSIAN, DictationLanguageMode.fromStored(null)?.let { it }
            ?: DictationLanguageMode.PERSIAN)
    }

    @Test fun fileJobDefaultIsPersianNeverAuto() {
        val both = ServerProfile(
            id = "x", name = "x", authType = AuthType.NONE,
            languages = listOf("az", "fa"), enabled = true,
        )
        assertEquals("fa", defaultJobLanguage(both))
        val azOnly = both.copy(languages = listOf("az"))
        assertEquals("az", defaultJobLanguage(azOnly))
    }
}
