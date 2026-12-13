package io.github.blackeagle1903.fingra.storage

import android.content.Context
import android.os.Environment
import io.github.blackeagle1903.fingra.R
import java.io.File

/**
 * Decides WHERE Fingra keeps its files.
 *
 * Design rule: the internal memory of the target tablet is almost full, so notes, settings,
 * caches and temporary files live on the SD card by default. Internal memory is used only if
 * the user explicitly chose it. The app never switches to internal memory silently.
 *
 * Only the chosen [Mode] (a few bytes) is kept in internal SharedPreferences, because it has to
 * be known before the storage location itself can be resolved.
 *
 * Any future code that needs temporary or cache files must use [Ready.cacheDir] instead of
 * Context.getCacheDir().
 */
class StorageManager(private val context: Context) {

    enum class Mode { SD_CARD, INTERNAL }

    sealed class State {
        class Ready(val root: File, val mode: Mode) : State() {
            val cacheDir: File get() = File(root, "cache")
        }

        class Unavailable(val reasonRes: Int) : State()
    }

    private val prefs = context.getSharedPreferences("fingra_boot", Context.MODE_PRIVATE)

    var mode: Mode
        get() = if (prefs.getString(KEY_MODE, null) == VALUE_INTERNAL) Mode.INTERNAL else Mode.SD_CARD
        set(value) {
            prefs.edit()
                .putString(KEY_MODE, if (value == Mode.INTERNAL) VALUE_INTERNAL else VALUE_SD)
                .apply()
        }

    fun resolve(): State {
        val root: File = when (mode) {
            Mode.SD_CARD -> findSdCardDir() ?: return State.Unavailable(R.string.reason_no_sd)
            Mode.INTERNAL -> context.filesDir
        }
        return try {
            File(root, "notes").mkdirs()
            File(root, "config").mkdirs()
            File(root, "cache").mkdirs()
            if (root.isDirectory && root.canWrite()) State.Ready(root, mode)
            else State.Unavailable(R.string.reason_not_writable)
        } catch (e: SecurityException) {
            State.Unavailable(R.string.reason_prepare_failed)
        }
    }

    /** App-specific folder on a removable volume (needs no permission), or null. */
    private fun findSdCardDir(): File? {
        val dirs = context.getExternalFilesDirs(null)?.filterNotNull() ?: return null
        for (dir in dirs) {
            if (isMounted(dir) && isRemovable(dir)) return dir
        }
        // Some vendors report the SD card as a non-removable secondary volume.
        if (dirs.size > 1 && isMounted(dirs[1])) return dirs[1]
        return null
    }

    private fun isMounted(dir: File): Boolean =
        try {
            Environment.getExternalStorageState(dir) == Environment.MEDIA_MOUNTED
        } catch (e: IllegalArgumentException) {
            false
        }

    private fun isRemovable(dir: File): Boolean =
        try {
            Environment.isExternalStorageRemovable(dir)
        } catch (e: IllegalArgumentException) {
            false
        }

    private companion object {
        const val KEY_MODE = "storage_mode"
        const val VALUE_SD = "sd"
        const val VALUE_INTERNAL = "internal"
    }
}
