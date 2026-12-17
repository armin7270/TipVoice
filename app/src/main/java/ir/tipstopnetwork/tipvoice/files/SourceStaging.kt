// SPDX-License-Identifier: GPL-3.0-or-later
package ir.tipstopnetwork.tipvoice.files

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * A file shared to TipVoice (from a recorder or file app) comes with a read grant that only lasts while the sharing
 * activity is alive, and the transcription runs later in a service. Such files are copied into the app's own
 * storage first. Files chosen with the system picker keep a persistable grant and are read in place.
 */
object SourceStaging {
    /** Copies [input] into [dir] and returns the new file's `file:` URI string. */
    fun stage(dir: File, input: InputStream, extension: String): String {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("Could not create the storage folder")
        val ext = extension.filter { it.isLetterOrDigit() }.take(8).ifEmpty { "bin" }
        val file = File(dir, "${UUID.randomUUID()}.$ext")
        try {
            file.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
        } catch (e: IOException) {
            file.delete()
            throw e
        }
        return file.toURI().toString()
    }

    /** Deletes the staged copy behind [sourceUri]; does nothing for any other URI. */
    fun release(dir: File, sourceUri: String): Boolean {
        if (!sourceUri.startsWith("file:")) return false
        val file = runCatching { File(java.net.URI(sourceUri)) }.getOrNull() ?: return false
        if (file.parentFile?.canonicalPath != dir.canonicalPath) return false
        return file.delete()
    }
}
