package io.github.blackeagle1903.fingra.storage

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.Properties

/**
 * User settings. Stored as a small properties file inside the storage root (SD card by default),
 * so nothing but the storage mode itself touches internal memory.
 */
class Settings {

    /** The toolbar sits on the right by default, which suits left-handed drawing. */
    var toolbarOnRight = true
    var penWidthDp = DEFAULT_PEN_WIDTH_DP
    var colorIndex = 0
    var gridEnabled = true
    var palmRejection = true

    fun load(file: File) {
        if (!file.exists()) return
        try {
            val p = Properties()
            FileInputStream(file).use { p.load(it) }
            toolbarOnRight = p.getProperty("toolbar_on_right", "true").toBoolean()
            penWidthDp = (p.getProperty("pen_width_dp")?.toFloatOrNull() ?: DEFAULT_PEN_WIDTH_DP)
                .coerceIn(MIN_PEN_WIDTH_DP, MAX_PEN_WIDTH_DP)
            colorIndex = (p.getProperty("color_index")?.toIntOrNull() ?: 0).coerceAtLeast(0)
            gridEnabled = p.getProperty("grid_enabled", "true").toBoolean()
            palmRejection = p.getProperty("palm_rejection", "true").toBoolean()
        } catch (e: IOException) {
            // Unreadable settings are not worth failing for: keep the defaults.
        } catch (e: IllegalArgumentException) {
            // Malformed escape sequence in the file: keep the defaults.
        }
    }

    @Throws(IOException::class)
    fun save(file: File) {
        val p = Properties()
        p.setProperty("toolbar_on_right", toolbarOnRight.toString())
        p.setProperty("pen_width_dp", penWidthDp.toString())
        p.setProperty("color_index", colorIndex.toString())
        p.setProperty("grid_enabled", gridEnabled.toString())
        p.setProperty("palm_rejection", palmRejection.toString())
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { p.store(it, "Fingra settings") }
    }

    companion object {
        const val MIN_PEN_WIDTH_DP = 0.5f
        const val MAX_PEN_WIDTH_DP = 20f
        const val DEFAULT_PEN_WIDTH_DP = 2f
    }
}
