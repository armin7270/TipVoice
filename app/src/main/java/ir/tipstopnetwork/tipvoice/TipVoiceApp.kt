package ir.tipstopnetwork.tipvoice

import android.app.Application
import ir.tipstopnetwork.tipvoice.data.HistoryStore
import ir.tipstopnetwork.tipvoice.data.SettingsRepository
import ir.tipstopnetwork.tipvoice.engine.PackStore
import ir.tipstopnetwork.tipvoice.engine.TinyAsrTranscriber

class TipVoiceApp : Application() {
    val historyStore: HistoryStore by lazy { HistoryStore(java.io.File(filesDir, "history.json")) }

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(this)
    }

    /** Downloaded tinyasr language packs, in app-private storage. */
    val packStore: PackStore by lazy { PackStore(java.io.File(filesDir, "asr-packs")) }

    /** The on-device speech engine (tinyasr through JNI). */
    val onDeviceEngine: TinyAsrTranscriber by lazy { TinyAsrTranscriber(packStore) }

    /** File transcription jobs (Files tab), with their decoded audio, in app-private storage. */
    val fileJobStore: ir.tipstopnetwork.tipvoice.files.FileJobStore by lazy { ir.tipstopnetwork.tipvoice.files.FileJobStore(java.io.File(filesDir, "file-jobs")) }
}
