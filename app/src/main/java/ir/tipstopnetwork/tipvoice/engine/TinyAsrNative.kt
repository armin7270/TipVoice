// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

/** JNI entry points of libtipvoice_asr.so (native/jni/tipvoice_asr.c), a thin layer over tinyasr's C API. */
object TinyAsrNative {
    /** Null when the native library loaded; otherwise why it did not. */
    val loadError: String? by lazy {
        try {
            System.loadLibrary("tipvoice_asr")
            null
        } catch (e: Throwable) {
            e.message ?: e.javaClass.simpleName
        }
    }

    val isAvailable: Boolean get() = loadError == null

    @JvmStatic external fun nativeVersion(): Int
    /** Loads a pack and the VAD from files. Throws IOException with the reason on failure. */
    @JvmStatic external fun nativeLoad(asrPath: String, vadPath: String, threads: Int): Long
    @JvmStatic external fun nativeFree(handle: Long)
    @JvmStatic external fun nativeLanguages(handle: Long): Array<String>
    /** Pins the calling thread to the big cores; returns how many (0: unknown). */
    @JvmStatic external fun nativePinBigCores(): Int
    /**
     * Returns "<language>\n[words]". tinyasr v10 recognizes in exactly one language:
     * [lang] is that one model code (never a list, never null).
     */
    @JvmStatic external fun nativeTranscribe(handle: Long, pcm: FloatArray, lang: String, beam: Int): String

    // Live (streaming) session for the on-screen preview while recording. Preview only: the inserted text still
    // comes from [nativeTranscribe] over the whole recording. These never throw; failure is 0 / null so the
    // preview can be dropped silently. A session is not thread-safe: drive it from one thread only, and free it
    // before freeing the models handle it was created from.

    /** Starts a session on a loaded pack in the one language [lang]; 0 when it could not start. */
    @JvmStatic external fun nativeSessionNew(handle: Long, lang: String, beam: Int, lowCpu: Boolean): Long
    /** Feeds mono 16 kHz float PCM in [-1, 1]; returns the JSON array of events, or null. See [LivePreview]. */
    @JvmStatic external fun nativeSessionPush(session: Long, pcm: FloatArray): String?
    /** Flushes the session; returns the final JSON array of events, or null. */
    @JvmStatic external fun nativeSessionFinish(session: Long): String?
    @JvmStatic external fun nativeSessionFree(session: Long)

    // tinylid spoken-language identification (0.1.38), same static library (tinylid.h).
    // Failures return 0 / null so detection can silently stay with the manual language.

    /** Loads tinylid.bin + the Silero VAD; 0 on failure. */
    @JvmStatic external fun nativeLidLoad(lidPath: String, vadPath: String): Long
    /**
     * Which of [candidates] ("fa,az") is spoken in mono 16 kHz float PCM.
     * Returns "<lang> <probability among candidates>", or null for no speech/unknown.
     */
    @JvmStatic external fun nativeLidDetect(handle: Long, pcm: FloatArray, candidates: String): String?
    @JvmStatic external fun nativeLidFree(handle: Long)
}
