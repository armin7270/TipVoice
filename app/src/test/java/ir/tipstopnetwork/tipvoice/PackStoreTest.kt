package ir.tipstopnetwork.tipvoice

import ir.tipstopnetwork.tipvoice.engine.DownloadSource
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
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream

class PackStoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val packBytes = ByteArray(300_000).also { kotlin.random.Random(42).nextBytes(it) } // incompressible: gz stays ~300 KB
    private val vadBytes = ByteArray(5_000) { (it % 13).toByte() }
    private val packGz = gzip(packBytes)
    private val vadGz = gzip(vadBytes)

    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /** Per-test override: return a response for a path, or null for the default routes. */
    private var handler: ((RecordedRequest) -> MockResponse?)? = null
    private val seenRanges = mutableListOf<String?>()

    private fun ranged(request: RecordedRequest, bytes: ByteArray): MockResponse {
        val range = request.getHeader("Range")
        seenRanges += range
        if (range == null) return MockResponse().setBody(Buffer().write(bytes))
        val from = range.removePrefix("bytes=").removeSuffix("-").toInt()
        if (from >= bytes.size) return MockResponse().setResponseCode(416)
        return MockResponse().setResponseCode(206)
            .setHeader("Content-Range", "bytes $from-${bytes.size - 1}/${bytes.size}")
            .setBody(Buffer().write(bytes.copyOfRange(from, bytes.size)))
    }

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                handler?.invoke(request)?.let { return it }
                return when (request.path) {
                    "/test.tzf.gz", "/a/test.tzf.gz", "/b/test.tzf.gz" -> ranged(request, packGz)
                    "/silero_vad.onnx.gz", "/a/silero_vad.onnx.gz", "/b/silero_vad.onnx.gz" -> ranged(request, vadGz)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
    }

    @After fun stop() = server.shutdown()

    private fun pack(sha: String = PackStore.sha256Hex(packGz)) =
        ModelPack("test", listOf(PackLanguage("en", "en")), packGz.size.toLong(), packBytes.size.toLong(), sha)

    private fun store(
        p: ModelPack,
        vadSha: String = PackStore.sha256Hex(vadGz),
        prefixes: List<String> = listOf(""),
        slowBytesPerSecond: Long = PackStore.SLOW_BYTES_PER_SECOND,
        slowGraceMs: Long = PackStore.SLOW_GRACE_MS,
    ) = PackStore(
        dir = tmp.newFolder("packs-${System.nanoTime()}"),
        catalog = listOf(p),
        vad = VadModel(vadGz.size.toLong(), vadBytes.size.toLong(), vadSha),
        sourcesFor = { file ->
            prefixes.mapIndexed { i, prefix ->
                DownloadSource("src$i", "منبع $i", "Source $i", server.url("$prefix/$file").toString())
            }
        },
        slowBytesPerSecond = slowBytesPerSecond,
        slowGraceMs = slowGraceMs,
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
        // VAD installed fine; only the corrupt pack was refused.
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

    @Test fun interruptedDownloadResumesFromPartialOnNextSource() = runBlocking {
        // First source drops after half the pack (declares full length, sends half);
        // the second must resume with a Range request, not restart.
        var dropped = false
        handler = { request ->
            if (request.path == "/a/test.tzf.gz" && !dropped) {
                dropped = true
                MockResponse().setHeader("Content-Length", packGz.size.toString())
                    .setBody(Buffer().write(packGz.copyOf(packGz.size / 2)))
            } else null
        }
        val p = pack()
        val s = store(p, prefixes = listOf("/a", "/b"))
        s.download(p)!!.join()
        assertEquals(PackStatus.Installed, s.statusOf(p.id))
        assertArrayEquals(packBytes, s.packFile(p).readBytes())
        assertTrue("expected a Range resume, saw $seenRanges", seenRanges.any { it == "bytes=${packGz.size / 2}-" })
    }

    @Test fun slowSourceIsAbandonedForFasterOne() = runBlocking {
        handler = { request ->
            if (request.path == "/a/test.tzf.gz") {
                MockResponse().setBody(Buffer().write(packGz))
                    .throttleBody(16 * 1024, 1, TimeUnit.SECONDS)
            } else null
        }
        val p = pack()
        // Anything under 1 MB/s counts as slow here, with no grace period.
        val s = store(p, prefixes = listOf("/a", "/b"), slowBytesPerSecond = 1_000_000, slowGraceMs = 0)
        s.download(p)!!.join()
        assertEquals(PackStatus.Installed, s.statusOf(p.id))
        assertArrayEquals(packBytes, s.packFile(p).readBytes())
    }

    @Test fun corruptSourceFallsBackToGoodSource() = runBlocking {
        val corrupt = packGz.copyOf().also { it[it.size / 2] = (it[it.size / 2] + 1).toByte() }
        handler = { request ->
            if (request.path == "/a/test.tzf.gz") MockResponse().setBody(Buffer().write(corrupt)) else null
        }
        val p = pack()
        val s = store(p, prefixes = listOf("/a", "/b"))
        s.download(p)!!.join()
        assertEquals(PackStatus.Installed, s.statusOf(p.id))
        assertArrayEquals(packBytes, s.packFile(p).readBytes())
    }

    @Test fun cancelKeepsPartialAndResumeFinishes() = runBlocking {
        handler = { request ->
            if (request.path == "/test.tzf.gz") {
                MockResponse().setBody(Buffer().write(packGz))
                    .throttleBody(32 * 1024, 1, TimeUnit.SECONDS)
            } else null
        }
        val p = pack()
        val s = store(p)
        val job = s.download(p)!!
        // Wait until some pack bytes are on disk, then cancel: status must be Paused, not gone.
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val st = s.statusOf(p.id)
            if (st is PackStatus.Downloading && st.doneBytes > vadGz.size + 10_000) break
            kotlinx.coroutines.delay(50)
        }
        s.cancel(p)
        job.join()
        val paused = s.statusOf(p.id)
        assertTrue("expected Paused, got $paused", paused is PackStatus.Paused && paused.doneBytes > 0)
        assertFalse(s.isInstalled(p))
        handler = null
        s.download(p)!!.join()
        assertEquals(PackStatus.Installed, s.statusOf(p.id))
        assertArrayEquals(packBytes, s.packFile(p).readBytes())
        assertTrue("expected a Range resume, saw $seenRanges", seenRanges.any { it != null })
    }

    @Test fun copyHashingMatchesKnownDigest() = runBlocking {
        val out = ByteArrayOutputStream()
        val sha = PackStore.copyHashing("abc".byteInputStream(), out)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", sha)
        assertEquals("abc", out.toString())
    }
}
