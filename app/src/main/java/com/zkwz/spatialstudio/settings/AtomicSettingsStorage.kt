package com.zkwz.spatialstudio.settings

import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** Owned by the single SettingsRepository; AtomicFile itself does not serialize writers. */
class AtomicSettingsStorage(file: File) : SettingsStorage {
    private val atomic = AtomicFile(file)
    override fun read(): String? {
        val input = try { atomic.openRead() }
        catch (e: FileNotFoundException) {
            if (!atomic.baseFile.exists() && !File(atomic.baseFile.path + ".bak").exists()) return null
            throw e
        }
        return input.use {
            val bytes = it.readNBytes(SettingsCodec.MAX_BYTES + 1)
            if (bytes.size > SettingsCodec.MAX_BYTES) throw IOException("settings too large")
            bytes.toString(Charsets.UTF_8)
        }
    }

    override fun write(contents: String) {
        val output = atomic.startWrite()
        try {
            output.write(contents.toByteArray(Charsets.UTF_8))
            output.fd.sync()
            atomic.finishWrite(output)
        } catch (e: Exception) { atomic.failWrite(output); throw e }
        // AtomicFile reports some filesystem failures through platform logs; verify publication.
        if (read() != contents) throw IOException("settings publication failed")
    }
}
