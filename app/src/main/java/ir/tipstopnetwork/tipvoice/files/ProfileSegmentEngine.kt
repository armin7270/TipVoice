// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import android.content.Context
import android.net.Uri
import ir.tipstopnetwork.tipvoice.data.AppSettings
import ir.tipstopnetwork.tipvoice.text.CleanupRules
import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.data.ProfileSecrets
import ir.tipstopnetwork.tipvoice.data.ServerProfile
import ir.tipstopnetwork.tipvoice.engine.OnDeviceTranscriber
import ir.tipstopnetwork.tipvoice.network.AuthHeaderProvider
import ir.tipstopnetwork.tipvoice.network.CleanupClient
import ir.tipstopnetwork.tipvoice.network.SttClient
import ir.tipstopnetwork.tipvoice.network.SttResult
import ir.tipstopnetwork.tipvoice.network.SttTranscribeRequest
import ir.tipstopnetwork.tipvoice.network.SttTranscriber
import ir.tipstopnetwork.tipvoice.text.DictionarySnippetProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Runs a piece through the job's profile: tinyasr on this phone, or the profile's own server. */
class ProfileSegmentEngine(
    private val settings: () -> AppSettings,
    private val secretsFor: (String) -> ProfileSecrets,
    private val onDevice: OnDeviceTranscriber?,
    private val sttClient: SttTranscriber = SttClient(),
) : SegmentEngine {
    override suspend fun transcribe(wav: ByteArray, job: FileJob): SttResult {
        val s = settings()
        val profile = s.profiles.firstOrNull { it.id == job.profileId }
            ?: return SttResult.Error("The profile used for this job was removed. Pick another one and try again.")
        if (profile.isOnDevice) {
            val engine = onDevice ?: return SttResult.Error("The on-device engine is not available.")
            val langs = job.language?.let { setOf(it) } ?: profile.languageCodes
            return engine.transcribe(wav, profile.packId, langs)
        }
        val auth = try {
            AuthHeaderProvider.buildAuthHeader(profile, secretsFor(profile.id))
        } catch (e: IllegalArgumentException) {
            return SttResult.Error(e.message ?: "Invalid authentication configuration.")
        }
        return sttClient.transcribe(
            SttTranscribeRequest(
                baseUrl = profile.baseUrl,
                audioWavBytes = wav,
                model = profile.sttModel,
                language = job.language ?: profile.languageHint,
                prompt = DictionarySnippetProcessor.buildSttPrompt(s.dictionaryTerms),
                authHeader = auth,
                trustUserCa = profile.trustUserCa,
            )
        )
    }
}

/** Paragraph cleanup through the profile's cleanup model (the same LLM settings dictation uses). */
class ProfileParagraphCleaner(
    private val settings: () -> AppSettings,
    private val secretsFor: (String) -> ProfileSecrets,
    private val client: CleanupClient = CleanupClient(),
) : ParagraphCleaner {
    override suspend fun clean(text: String, job: FileJob): String {
        val s = settings()
        val profile = s.profiles.firstOrNull { it.id == job.profileId } ?: return text
        if (!canClean(profile)) return text
        val option = Languages.optionFor(job.language?.let { setOf(it) } ?: profile.languageCodes)
        val language = CleanupRules.detectLanguage(text, option)
        val result = client.cleanup(
            rawText = text,
            llmBaseUrl = profile.llmUrl,
            model = profile.llmModel,
            systemPrompt = profile.llmPrompt + CleanupRules.addendum(s.cleanup, language),
            dictionaryTerms = s.dictionaryTerms,
            apiKey = secretsFor(profile.id).llmApiKey,
            trustUserCa = profile.trustUserCa,
        )
        return result.text
    }

    companion object {
        fun canClean(profile: ServerProfile) = profile.llmUrl.isNotBlank() && profile.llmModel.isNotBlank()
    }
}

class UriJobDecoder(private val context: Context) : JobDecoder {
    override suspend fun decode(job: FileJob, pcm: File, progress: (Float) -> Unit) = withContext(Dispatchers.IO) {
        val ctx = coroutineContext
        var last = -1
        AudioDecoder.decodeToFile(context, Uri.parse(job.sourceUri), pcm, cancelled = { !ctx[kotlinx.coroutines.Job]!!.isActive }) { f ->
            val pct = (f * 100).toInt()
            if (pct != last) { last = pct; progress(f) }
        }
        Unit
    }
}
