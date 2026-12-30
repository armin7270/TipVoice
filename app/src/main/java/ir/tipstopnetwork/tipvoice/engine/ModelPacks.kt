// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.engine

/** One language inside a pack: the app's ISO code and the code the tinyasr model file uses for it. */
data class PackLanguage(val code: String, val modelCode: String)

/**
 * A tinyasr model pack that TipVoice can download. Only the packs tinyasr publishes openly in its repository
 * (github.com/dkaraush/tinyasr, models/, GPL-3.0-or-later) are listed, pinned to one commit and checked by SHA-256.
 */
data class ModelPack(
    val id: String,
    val languages: List<PackLanguage>,
    /** Size of the download (gzip), in bytes. */
    val downloadBytes: Long,
    /** Size on the phone after unpacking, in bytes. */
    val installedBytes: Long,
    /** SHA-256 of the downloaded .gz file, lowercase hex. */
    val sha256: String,
) {
    val url: String get() = ModelPacks.urlFor("$id.tzf.gz")
    val sources: List<DownloadSource> get() = ModelPacks.sourcesFor("$id.tzf.gz")
    val codes: Set<String> get() = languages.map { it.code }.toSet()
    fun modelCode(code: String): String? = languages.firstOrNull { it.code == code }?.modelCode
}

/** The Silero VAD model tinyasr needs next to every pack (MIT, shipped in the tinyasr repository). */
data class VadModel(val downloadBytes: Long, val installedBytes: Long, val sha256: String) {
    val url: String get() = ModelPacks.urlFor("silero_vad.onnx.gz")
    val sources: List<DownloadSource> get() = ModelPacks.sourcesFor("silero_vad.onnx.gz")
}

/**
 * The tinylid spoken-language-identification model (Apache-2.0, shipped in the tinyasr
 * repository), used only for the opt-in automatic Persian/Azerbaijani choice (0.1.38).
 * Downloaded when the user turns that toggle on, SHA-256 checked like every pack.
 */
data class LidModel(val downloadBytes: Long, val installedBytes: Long, val sha256: String) {
    val url: String get() = ModelPacks.urlFor("tinylid.bin.gz")
    val sources: List<DownloadSource> get() = ModelPacks.sourcesFor("tinylid.bin.gz")
}

/** One place a model file can be downloaded from. Every source serves the identical pinned file. */
data class DownloadSource(val id: String, val labelFa: String, val labelEn: String, val url: String)

object ModelPacks {
    /** tinyasr commit the native library in native/tinyasr and these model files come from. Bump both together. */
    const val SOURCE_COMMIT = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
    /**
     * tinyasr_version() the vendored library reports. Version 10 recognizes in exactly
     * one language per session/file (no list, no guessing); tinylid picks it beforehand.
     * Every pack and the VAD are byte-identical to the previous pin (same git blob ids at
     * both commits, verified 2026-12-30), so their sizes/SHA-256/mirrors carry over.
     */
    const val LIBRARY_VERSION = 10

    fun urlFor(file: String) = "https://raw.githubusercontent.com/dkaraush/tinyasr/$SOURCE_COMMIT/models/$file"

    /**
     * Google Drive mirrors of the exact same pinned files (identical size and SHA-256, verified on
     * upload and on read-back), for networks where raw.githubusercontent.com is very slow (Iran).
     * The downloader tries the mirror first and falls back to GitHub, resuming either way; the
     * pinned SHA-256 decides what is accepted, never the source.
     */
    private val driveMirrors = mapOf(
        "tr-az.tzf.gz" to "1CuvuJcHfYNuI0pL6LhoZn5cu9FTWcjM-",
        "en-fa.tzf.gz" to "1rfvU-pfTCtkx-feVdRKJ72xeBhPWIYni",
        "silero_vad.onnx.gz" to "1uwU5uCKMd3mfajSJwgInYoT2OzqNenha",
        "tinylid.bin.gz" to "1u6Sv7sfCYlfo9K5Ap2h-5PuPTQ1PeaaQ",
    )

    fun sourcesFor(file: String): List<DownloadSource> {
        val github = DownloadSource("github", "GitHub", "GitHub", urlFor(file))
        val driveId = driveMirrors[file] ?: return listOf(github)
        val drive = DownloadSource(
            "drive", "Google Drive", "Google Drive",
            "https://drive.usercontent.google.com/download?id=$driveId&export=download&confirm=t",
        )
        return listOf(drive, github)
    }

    val vad = VadModel(1_936_861, 2_204_103, "4f4fd094f7d05a852d037c5c190c91fd2c0b87047f4f788da63ad7322e7fbc13")

    /** tinylid.bin.gz at SOURCE_COMMIT (downloaded and hashed 2026-12-30). */
    val lid = LidModel(3_878_012, 4_443_098, "3c5a84e8ef21c8245f07a9fe1f3ea2c0bf1366b2a2db7ecc26668d491ecf8e79")

    private fun l(code: String, model: String = code) = PackLanguage(code, model)

    val all: List<ModelPack> = listOf(
        ModelPack("en-ru-uk", listOf(l("en"), l("ru"), l("uk")), 33_400_935, 38_257_705,
            "5215d4e6c90b9c119f1267862d83833ba5b6ea9c28c5df4ebefe4265e26f2f53"),
        ModelPack("en-es-it-pt", listOf(l("en"), l("es"), l("it"), l("pt")), 32_201_841, 36_923_569,
            "7f2dcfcf16abd076769291aff538afa48ae08697c1ec69b90c7b9896f28b2e20"),
        ModelPack("fr-de", listOf(l("fr"), l("de")), 32_274_593, 37_013_290,
            "bad824503ae2250abab9004e36e863746e540209e01200a2294314e185a6b226"),
        ModelPack("pl-cs-sk", listOf(l("pl"), l("cs"), l("sk")), 31_813_790, 39_697_123,
            "571550b959e5214de3d8426db75cf108eda63bb532795200c32f0838fbb91849"),
        ModelPack("tr-az", listOf(l("tr"), l("az")), 31_313_514, 37_020_527,
            "84120b4649fa4d0d44888ef149d03cac9e4cdfd895d3dd17739f07cc63c85f67"),
        ModelPack("ar", listOf(l("ar")), 31_288_207, 47_732_701,
            "5fe1ead077de58c3ad899b9ca8f25bf64797872ca8f8a380d41a8ed927e8cbb4"),
        ModelPack("en-fa", listOf(l("en"), l("fa")), 30_111_631, 34_619_127,
            "026ec5da9f9eede7619f2c18e1fe2766a389dd6368f998572d2edc7cb9e36411"),
        ModelPack("hi-mr-ur", listOf(l("hi"), l("mr"), l("ur")), 31_845_599, 42_916_681,
            "5f537351717b1770462a9d5b5c073e02a8f861b7610afcf517f7b7127cff3840"),
        ModelPack("uz", listOf(l("uz", "uz-Latn"), l("en")), 34_192_850, 39_151_265,
            "525696fb30a35ca5adb5615faec55553f451b9c2aa5401b33fa15bec2ae833b6"),
        ModelPack("en-km", listOf(l("en"), l("km")), 30_127_841, 34_618_350,
            "3c967ecf85208ef859f8610084df306b844f01a82f072aeda1413f960774d590"),
        ModelPack("id-ms", listOf(l("id"), l("ms")), 31_307_751, 37_020_915,
            "6182c427226c7ac59e92690fb86cde8414eba8ecb41af1d048bfb19d0e552756"),
        ModelPack("zh", listOf(l("zh", "zh-Hans")), 37_248_441, 49_852_403,
            "5c381dab6ed388ac485c957835e3fe0d67edaebf00c98163b0666dabab478eea"),
    )

    /** Pack used for English alone: the one tinyasr benchmarks English on. */
    const val DEFAULT_ENGLISH_PACK = "en-ru-uk"

    fun find(id: String?): ModelPack? = all.firstOrNull { it.id == id }

    /** Every language some pack covers, in catalog order: what the phone engine offers. */
    val languageCodes: List<String> = all.flatMap { p -> p.languages.map { it.code } }.distinct()

    fun packsFor(code: String): List<ModelPack> = all.filter { code in it.codes }

    /**
     * Chooses the fewest packs that cover [codes] and says which languages each one serves.
     * English goes with whichever other language needs a pack that also has English; English alone uses
     * [DEFAULT_ENGLISH_PACK]. Codes no pack covers are left out.
     */
    fun plan(codes: Set<String>): List<Pair<ModelPack, Set<String>>> {
        var remaining = codes.filter { c -> all.any { c in it.codes } }.toSet()
        val result = mutableListOf<Pair<ModelPack, Set<String>>>()
        while (remaining.isNotEmpty()) {
            val best = all.maxWithOrNull(
                compareBy<ModelPack> { p -> p.codes.count { it in remaining } }
                    .thenBy { p -> if (p.id == DEFAULT_ENGLISH_PACK) 1 else 0 }
                    .thenBy { p -> -all.indexOf(p) }
            ) ?: break
            val served = best.codes.intersect(remaining)
            if (served.isEmpty()) break
            result += best to served
            remaining = remaining - served
        }
        // English rides along with a pack that has it, rather than costing a pack of its own.
        val englishOnly = result.firstOrNull { it.second == setOf("en") }
        if (englishOnly != null) {
            val host = result.firstOrNull { it !== englishOnly && "en" in it.first.codes }
            if (host != null) {
                result.remove(englishOnly)
                result[result.indexOf(host)] = host.first to (host.second + "en")
            }
        }
        return result
    }

    /**
     * The one model language code a recognition runs in (tinyasr v10 takes exactly one).
     * [requested] app codes are intersected with the pack; empty means the whole pack.
     * Several candidates: Persian first, then Azerbaijani (this app's defaults), then the
     * pack's own order with English last — deterministic, never a guess at decode time.
     * Callers with tinylid available detect among the candidates before falling back here.
     */
    fun singleModelCode(pack: ModelPack, requested: Set<String>): String {
        val candidates = pack.languages.filter { requested.isEmpty() || it.code in requested }
            .ifEmpty { pack.languages }
        if (candidates.size == 1) return candidates[0].modelCode
        for (preferred in listOf("fa", "az")) {
            candidates.firstOrNull { it.code == preferred }?.let { return it.modelCode }
        }
        return (candidates.firstOrNull { it.code != "en" } ?: candidates[0]).modelCode
    }

    /** Candidate model codes for tinylid when several languages are in play; empty when one. */
    fun candidateModelCodes(pack: ModelPack, requested: Set<String>): List<String> {
        val candidates = pack.languages.filter { requested.isEmpty() || it.code in requested }
        return if (candidates.size > 1) candidates.map { it.modelCode } else emptyList()
    }

    fun formatMb(bytes: Long): String = "%.0f MB".format(bytes / 1_000_000.0)

    fun formatSpeed(bytesPerSecond: Long): String = when {
        bytesPerSecond <= 0 -> ""
        bytesPerSecond < 1_000_000 -> "%.0f KB/s".format(bytesPerSecond / 1_000.0)
        else -> "%.1f MB/s".format(bytesPerSecond / 1_000_000.0)
    }
}
