package com.zkwz.spatialstudio.platform

import java.io.InputStream

/** SRT uses a loader as the kernel executable. Only the first NUL field is a program name. */
internal object PeerExecutable {
    fun basename(kernelExecutable: String, openCommand: () -> InputStream): String? {
        if (kernelExecutable != "libspatial_runtime.so") return kernelExecutable
        return openCommand().use { input ->
            val bytes = ArrayList<Byte>()
            repeat(4096) {
                val next = input.read()
                if (next == 0) return@use bytes.toByteArray().toString(Charsets.UTF_8)
                    .substringAfterLast('/').takeIf { it.isNotBlank() }
                if (next < 0) return@use null
                bytes.add(next.toByte())
            }
            null
        }
    }
}
