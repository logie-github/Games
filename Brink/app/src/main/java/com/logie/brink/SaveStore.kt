package com.logie.brink

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * The one saved run: a file in the app's private storage, holding what [com.logie.brink.engine.Save] writes. There is
 * no second slot and no copy kept of an earlier state.
 */
class SaveStore(context: Context) {
    private val file = File(context.filesDir, NAME)
    private val temp = File(context.filesDir, "$NAME.tmp")

    /** The saved run as text; null when there is none or it cannot be read. */
    fun read(): String? = try { if (file.isFile) file.readText(Charsets.UTF_8) else null } catch (e: IOException) { null }

    /**
     * Puts [text] in place of whatever was saved. It is written to a file beside the save and forced to storage, and
     * that file then takes the save's name, so a write cut short leaves the old save whole. False when it failed.
     */
    fun write(text: String): Boolean = try {
        FileOutputStream(temp).use { out -> out.write(text.toByteArray(Charsets.UTF_8)); out.flush(); out.fd.sync() }
        temp.renameTo(file)
    } catch (e: IOException) { false }

    /** The run is over, or a new one replaces it: nothing is left to go on with. */
    fun clear() { file.delete(); temp.delete() }

    private companion object { const val NAME = "run.json" }
}
