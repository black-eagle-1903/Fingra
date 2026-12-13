package io.github.blackeagle1903.fingra.storage

import io.github.blackeagle1903.fingra.model.Document
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Reads and writes the note file inside a storage root chosen by [StorageManager].
 *
 * Writes are crash-safe: data goes to a temporary file first, the previous version is kept as
 * ".bak", and only then is the new file moved into place. If the app is killed (or the SD card
 * is pulled) at any point, either the new or the previous version can still be loaded.
 */
class NoteStore(private val root: File) {

    private val file = File(root, "notes/default.fingra")
    private val backup = File(root, "notes/default.fingra.bak")
    private val temp = File(root, "notes/default.fingra.tmp")

    /** Loads the note, or returns null if none has been saved yet. */
    @Throws(IOException::class)
    fun load(): Document? {
        if (!file.exists() && !backup.exists()) return null
        if (file.exists()) {
            try {
                return DocumentCodec.decode(file.readBytes())
            } catch (e: IOException) {
                // Keep the damaged file for inspection, then fall back to the backup.
                file.renameTo(File(root, "notes/default.fingra.corrupt-" + System.currentTimeMillis()))
            }
        }
        if (backup.exists()) return DocumentCodec.decode(backup.readBytes())
        throw IOException("The saved note could not be read")
    }

    @Throws(IOException::class)
    fun write(bytes: ByteArray) {
        file.parentFile?.mkdirs()
        if (root.usableSpace < bytes.size.toLong() + MIN_FREE_BYTES) {
            throw IOException("Not enough free space")
        }
        FileOutputStream(temp).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (file.exists()) {
            backup.delete()
            if (!file.renameTo(backup)) throw IOException("Could not rotate the backup file")
        }
        if (!temp.renameTo(file)) {
            backup.renameTo(file) // restore the previous version
            throw IOException("Could not move the new note into place")
        }
    }

    private companion object {
        const val MIN_FREE_BYTES = 1L * 1024 * 1024
    }
}
