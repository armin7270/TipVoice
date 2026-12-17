// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URI

class SourceStagingTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun stagesACopyThatCanBeReadAndReleased() {
        val dir = File(tmp.root, "sources")
        val bytes = ByteArray(200_000) { (it * 31).toByte() }
        val uri = SourceStaging.stage(dir, ByteArrayInputStream(bytes), "m4a")
        assertTrue(uri.startsWith("file:"))
        val file = File(URI(uri))
        assertTrue(file.name.endsWith(".m4a"))
        assertArrayEquals(bytes, file.readBytes())
        assertTrue(SourceStaging.release(dir, uri))
        assertFalse(file.exists())
    }

    @Test fun oddExtensionsAreSanitised() {
        val dir = File(tmp.root, "s")
        val name = File(URI(SourceStaging.stage(dir, ByteArrayInputStream(ByteArray(1)), "../../x/y"))).name
        assertTrue(name, name.endsWith(".xy"))
        assertTrue(File(URI(SourceStaging.stage(dir, ByteArrayInputStream(ByteArray(1)), ""))).name.endsWith(".bin"))
    }

    @Test fun releaseOnlyTouchesFilesInTheStagingFolder() {
        val dir = File(tmp.root, "sources").apply { mkdirs() }
        val outside = tmp.newFile("user-audio.m4a")
        assertFalse(SourceStaging.release(dir, outside.toURI().toString()))
        assertTrue(outside.exists())
        assertFalse(SourceStaging.release(dir, "content://media/external/audio/1"))
    }

    @Test fun deletingAJobRemovesItsStagedSource() {
        val store = FileJobStore(File(tmp.root, "jobs"))
        val uri = SourceStaging.stage(store.sourcesDir, ByteArrayInputStream(ByteArray(10)), "mp3")
        val job = store.create("a.mp3", uri, "p", "Phone", true, null, setOf("en"), false)
        assertTrue(File(URI(uri)).exists())
        store.delete(job.id)
        assertFalse(File(URI(uri)).exists())
        assertEquals(0, store.jobs.value.size)
    }
}
