package com.zkwz.spatialstudio.content.onboarding

import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One-shot completion marker; the file is tiny and read once at startup. */
class OnboardingStore(private val file: File) {
    private val state = MutableStateFlow(readCompleted())
    val completed = state.asStateFlow()

    private val permissionsPending = MutableStateFlow(false)
    val showPermissions = permissionsPending.asStateFlow()

    fun finishPermissions() {
        permissionsPending.value = false
    }

    @Synchronized
    fun markCompleted(firstInstall: Boolean = false) {
        if (state.value) return
        write("1")
        permissionsPending.value = firstInstall
        state.value = true
    }

    /** Replay the tour without touching the runtime or installed apps. */
    @Synchronized
    fun reset() {
        write("0")
        finishPermissions()
        state.value = false
    }

    private fun readCompleted(): Boolean = try {
        file.isFile && file.readText().trim() == "1"
    } catch (_: Exception) {
        false
    }

    private fun write(value: String) {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        temporary.writeText(value)
        if (!temporary.renameTo(file)) {
            file.writeText(value)
            temporary.delete()
        }
    }
}
