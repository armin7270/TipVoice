package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.ModelPack
import ir.tipstopnetwork.tipvoice.engine.PackLanguage
import ir.tipstopnetwork.tipvoice.engine.PackStatus
import ir.tipstopnetwork.tipvoice.engine.PackStore
import ir.tipstopnetwork.tipvoice.engine.VadModel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class PackStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val packBytes = ByteArray(300_000) { (it % 251).toByte() }
    private val vadBytes = ByteArray(5_000) { (it % 13).toByte() }
    private val packGz = gzip(packBytes)
    private val vadGz = gzip(vadBytes)

    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/test.tzf.gz" -> MockResponse().setBody(Buffer().write(packGz))
                "/silero_vad.onnx.gz" -> MockResponse().setBody(Buffer().write(vadGz))
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun pack(sha: String = PackStore.sha256Hex(packGz)) =
        ModelPack("test", listOf(PackLanguage("en", "en")), packGz.size.toLong(), packBytes.size.toLong(), sha)

    private fun store(p: ModelPack, vadSha: String = PackStore.sha256Hex(vadGz)) = PackStore(
        dir = tmp.newFolder("packs"),
        catalog = listOf(p),
        vad = VadModel(vadGz.size.toLong(), vadBytes.size.toLong(), vadSha),
        urlFor = { server.url("/$it").toString() },
    )

    @Test fun verifiedDownloadIsUnpackedIntoPrivateDir() = runBlocking {
        val p = pack()
        val s = store(p)
        assertFalse(s.isInstalled(p))
        s.download(p)!!.join()
        assertEquals(PackStatus.Installed, s.statusOf(p.id))
        assertTrue(s.isInstalled(p))
        assertArrayEquals(packBytes, s.packFile(p).readBytes())
        assertArrayEquals(vadBytes, s.vadFile.readBytes())
        // Only the unpacked files and their checksum markers remain; no .part or .tmp.
        assertEquals(setOf("test.tzf", "test.tzf.sha256", "silero_vad.onnx", "silero_vad.onnx.sha256"),
            s.packFile(p).parentFile!!.list()!!.toSet())
    }

    @Test fun checksumMismatchLeavesNothingInstalled() = runBlocking {
        val p = pack(sha = "0".repeat(64))
        val s = store(p)
        s.download(p)!!.join()
        val status = s.statusOf(p.id)
        assertTrue(status is PackStatus.Failed && status.message.contains("checksum"))
        assertFalse(s.isInstalled(p))
        assertFalse(s.packFile(p).exists())
        assertTrue(s.packFile(p).parentFile!!.list()!!.none { it.endsWith(".part") || it.endsWith(".tmp") || it.startsWith("test") })
    }

    @Test fun deleteRemovesPackAndVad() = runBlocking {
        val p = pack()
        val s = store(p)
        s.download(p)!!.join()
        s.delete(p)
        assertFalse(s.isInstalled(p))
        assertFalse(s.packFile(p).exists())
        assertFalse(s.vadFile.exists())
        assertEquals(PackStatus.NotInstalled, s.statusOf(p.id))
    }

    @Test fun httpErrorFails() = runBlocking {
        val p = ModelPack("missing", listOf(PackLanguage("en", "en")), 1, 1, "0".repeat(64))
        val s = store(p)
        s.download(p)!!.join()
        assertTrue(s.statusOf("missing") is PackStatus.Failed)
    }

    @Test fun copyHashingMatchesKnownDigest() = runBlocking {
        val out = ByteArrayOutputStream()
        val sha = PackStore.copyHashing("abc".byteInputStream(), out)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha)
        assertEquals("abc", out.toString())
    }
}
