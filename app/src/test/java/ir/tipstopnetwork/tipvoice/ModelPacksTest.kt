package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.data.Languages
import ir.tipstopnetwork.tipvoice.engine.ModelPacks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelPacksTest {
    @Test fun catalogHasEveryPublishedPackOnce() {
        val ids = ModelPacks.all.map { it.id }
        assertEquals(ids.toSet().size, ids.size)
        assertEquals(
            setOf("en-ru-uk", "en-es-it-pt", "uz", "en-fa", "en-km", "ar", "id-ms", "fr-de", "zh", "tr-az", "hi-mr-ur", "pl-cs-sk"),
            ids.toSet()
        )
    }

    @Test fun downloadsArePinnedToOneCommitAndHashed() {
        assertTrue(ModelPacks.SOURCE_COMMIT.matches(Regex("[0-9a-f]{40}")))
        (ModelPacks.all.map { it.url to it.sha256 } + (ModelPacks.vad.url to ModelPacks.vad.sha256)).forEach { (url, sha) ->
            assertTrue(url, url.startsWith("https://raw.githubusercontent.com/dkaraush/tinyasr/${ModelPacks.SOURCE_COMMIT}/models/"))
            assertTrue(url.endsWith(".gz"))
            assertTrue(sha, sha.matches(Regex("[0-9a-f]{64}")))
        }
        assertEquals(ModelPacks.all.size + 1, (ModelPacks.all.map { it.sha256 } + ModelPacks.vad.sha256).toSet().size)
        ModelPacks.all.forEach { assertTrue(it.installedBytes > it.downloadBytes && it.downloadBytes > 20_000_000) }
    }

    @Test fun mirroredPacksTryDriveFirstThenGithub() {
        for (id in listOf("tr-az", "en-fa")) {
            val sources = ModelPacks.find(id)!!.sources
            assertEquals(listOf("drive", "github"), sources.map { it.id })
            assertTrue(sources[0].url.startsWith("https://drive.usercontent.google.com/download?id="))
            assertTrue(sources[1].url.startsWith("https://raw.githubusercontent.com/dkaraush/tinyasr/"))
        }
        assertEquals(listOf("drive", "github"), ModelPacks.vad.sources.map { it.id })
        // Packs without a mirror keep the single pinned GitHub source.
        assertEquals(listOf("github"), ModelPacks.find("ar")!!.sources.map { it.id })
    }

    @Test fun everyPackLanguageIsAnAppLanguage() {
        // Sole exception (0.1.21): tinyasr has no pure-az pack, so the tr-az
        // file still carries an internal tr model. Istanbul Turkish is not
        // an app language and no route may select it; only az is used.
        ModelPacks.languageCodes.filter { it != "tr" }
            .forEach { assertTrue(it, Languages.find(it) != null) }
        assertTrue(Languages.find("tr") == null)
        assertEquals(23, ModelPacks.languageCodes.size)
        assertEquals("uz-Latn", ModelPacks.find("uz")!!.modelCode("uz"))
        assertEquals("zh-Hans", ModelPacks.find("zh")!!.modelCode("zh"))
    }

    @Test fun planPicksFewestPacks() {
        assertEquals(listOf("en-fa" to setOf("en", "fa")), ModelPacks.plan(setOf("en", "fa")).map { it.first.id to it.second })
        assertEquals(listOf(ModelPacks.DEFAULT_ENGLISH_PACK), ModelPacks.plan(setOf("en")).map { it.first.id })
        assertEquals(listOf("en-es-it-pt"), ModelPacks.plan(setOf("es", "it")).map { it.first.id })
        val mixed = ModelPacks.plan(setOf("en", "ru", "fa"))
        assertEquals(setOf("en-ru-uk", "en-fa"), mixed.map { it.first.id }.toSet())
        assertEquals(setOf("en", "ru", "fa"), mixed.flatMap { it.second }.toSet())
        // English rides along with a pack that has it.
        assertEquals(listOf("ar" to setOf("ar"), "en-km" to setOf("en", "km")).toSet(),
            ModelPacks.plan(setOf("ar", "km", "en")).map { it.first.id to it.second }.toSet())
        assertTrue(ModelPacks.plan(setOf("ja")).isEmpty())
    }
}
