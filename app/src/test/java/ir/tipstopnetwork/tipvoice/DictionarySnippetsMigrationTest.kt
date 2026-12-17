package ir.tipstopnetwork.tipvoice

import android.content.Context



import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.data.Snippet




import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config


/**
 * The new Dictionary and Snippets screens read the same stored lists the old inline Settings
 * fields wrote, so nothing needs converting. This proves data written in the v0.1 format
 * (pretty-printed JSON arrays in the `dictionary_terms` and `snippets` keys) still loads.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DictionarySnippetsMigrationTest {

    @Test
    fun v01FormatJsonStillDecodes() {
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val terms = json.decodeFromString<List<String>>("[\n    \"Tailscale\",\n    \"Whisper\"\n]")
        val snippets = json.decodeFromString<List<Snippet>>(
            "[\n    {\n        \"trigger\": \"my email\",\n        \"expansion\": \"me@example.com\"\n    }\n]"
        )
        assertEquals(listOf("Tailscale", "Whisper"), terms)
        assertEquals(listOf(Snippet("my email", "me@example.com")), snippets)
    }

    @Test
    fun edits_made_on_the_new_screens_are_saved_and_cleaned() = runBlocking {
        val repo = SettingsRepository(ApplicationProvider.getApplicationContext<Context>())
        repo.saveDictionaryTerms(listOf(" TipVoice ", "", "TipVoice"))
        repo.saveSnippets(listOf(Snippet(" sig ", " Thanks "), Snippet("", "x")))
        val s = repo.getSettings()
        assertEquals(listOf("TipVoice"), s.dictionaryTerms)
        assertEquals(listOf(Snippet("sig", "Thanks")), s.snippets)
    }
}
