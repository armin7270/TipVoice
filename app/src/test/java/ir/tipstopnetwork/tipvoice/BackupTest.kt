package ir.tipstopnetwork.tipvoice

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ir.tipstopnetwork.tipvoice.data.AuthType
import ir.tipstopnetwork.tipvoice.data.BackupCodec
import ir.tipstopnetwork.tipvoice.data.ImportParse
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.data.Snippet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupTest {
    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()
    private val repo get() = SettingsRepository(ctx) { it.getSharedPreferences("test_secrets", Context.MODE_PRIVATE) }

    /** DataStore is process-wide in unit tests, so leave no profile behind for other test classes. */
    @org.junit.After fun cleanUp() = runBlocking {
        val r = repo
        r.deleteProfile("p1")
        r.saveDictionaryTerms(emptyList()); r.saveSnippets(emptyList()); r.setSessionLimitSeconds(300)
    }

    private fun seed(r: SettingsRepository) = runBlocking {
        r.saveDictionaryTerms(listOf("TipVoice", "Whisper"))
        r.saveSnippets(listOf(Snippet("my email", "a@example.com")))
        r.saveProfile(
            ServerProfile(id = "p1", name = "Home", baseUrl = "https://stt.example.com", authType = AuthType.BEARER),
            ProfileSecrets(bearerToken = "SECRET-TOKEN", llmApiKey = "LLM-SECRET"),
        )
        r.setSessionLimitSeconds(120)
    }

    @Test fun exportWithoutSecretsContainsNoSecrets() = runBlocking {
        val r = repo; seed(r)
        val text = r.exportBackup(includeSecrets = false)
        assertFalse(text.contains("SECRET-TOKEN"))
        assertFalse(text.contains("LLM-SECRET"))
        assertFalse(text.contains("\"secrets\": {"))
        assertTrue(text.contains("stt.example.com"))
    }

    @Test fun exportWithSecretsIsExplicit() = runBlocking {
        val r = repo; seed(r)
        val text = r.exportBackup(includeSecrets = true)
        assertTrue(text.contains("SECRET-TOKEN"))
    }

    @Test fun roundTripRestoresEverything() = runBlocking {
        val r = repo; seed(r)
        val text = r.exportBackup(includeSecrets = true)
        r.saveDictionaryTerms(emptyList()); r.saveSnippets(emptyList()); r.setSessionLimitSeconds(500)
        r.deleteProfile("p1")
        val result = r.importBackup(text, restoreSecrets = true).getOrThrow()
        val s = r.getSettings()
        assertEquals(listOf("TipVoice", "Whisper"), s.dictionaryTerms)
        assertEquals(listOf(Snippet("my email", "a@example.com")), s.snippets)
        assertEquals(120, s.sessionLimitSeconds)
        assertEquals("SECRET-TOKEN", r.loadSecrets("p1").bearerToken)
        assertTrue(result.secretsRestored)
    }

    @Test fun importWithoutSecretsKeepsExistingKeys() = runBlocking {
        val r = repo; seed(r)
        val text = r.exportBackup(includeSecrets = false)
        r.importBackup(text, restoreSecrets = true).getOrThrow()
        assertEquals("SECRET-TOKEN", r.loadSecrets("p1").bearerToken)
    }

    @Test fun importMergesDictionaryAndSnippets() = runBlocking {
        val r = repo; seed(r)
        val text = r.exportBackup(false)
        r.saveDictionaryTerms(listOf("Extra"))
        r.saveSnippets(listOf(Snippet("my email", "old"), Snippet("sig", "Bye")))
        r.importBackup(text, false).getOrThrow()
        val s = r.getSettings()
        assertEquals(setOf("Extra", "TipVoice", "Whisper"), s.dictionaryTerms.toSet())
        assertEquals("a@example.com", s.snippets.first { it.trigger == "my email" }.expansion)
        assertTrue(s.snippets.any { it.trigger == "sig" })
    }

    @Test fun badFilesAreRefused() {
        assertTrue(BackupCodec.parse("hello") is ImportParse.Rejected)
        assertTrue(BackupCodec.parse("""{"app":"other"}""") is ImportParse.Rejected)
        assertTrue(BackupCodec.parse("""{"app":"tipvoice","formatVersion":99}""") is ImportParse.Rejected)
        assertTrue(BackupCodec.parse("x".repeat(3_000_000)) is ImportParse.Rejected)
        assertTrue(BackupCodec.parse("""{"app":"tipvoice","formatVersion":1}""") is ImportParse.Ok)
    }

    @Test fun importFailureReturnsMessage() = runBlocking {
        val res = repo.importBackup("nope", true)
        assertTrue(res.isFailure)
        assertEquals("This is not a TipVoice backup file.", res.exceptionOrNull()?.message)
    }
}
