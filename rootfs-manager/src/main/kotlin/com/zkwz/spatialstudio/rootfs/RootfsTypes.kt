package com.zkwz.spatialstudio.rootfs

import com.zkwz.spatialstudio.runtime.api.ErrorCode

/** Rootfs install lifecycle state (persisted in rootfs-state.json). */
enum class RootfsState { ABSENT, INSTALLING, READY, FAILED }

/** Extraction progress snapshot, pushed through a StateFlow for the UI. */
data class RootfsInstallProgress(
    val bytesWritten: Long,
    val totalBytes: Long,
    val fraction: Float,
    val currentEntry: String,
)

/** Single reactive source for the rootfs UI (replaces the progress-only flow). */
data class RootfsSnapshot(
    val state: RootfsState,
    val version: String,
    val progress: RootfsInstallProgress?,
    val lastError: String?,
)

/** Result of one native extraction pass. */
data class ExtractResult(
    val ok: Boolean,
    val errorCode: ErrorCode?,
    val canceled: Boolean,
    val wroteBytes: Long,
    val entryCount: Long,
    val problems: List<String>,
)

/**
 * Native extraction backend. Declared here so the module stays JVM-testable
 * with a fake; the real implementation lives in :app (JNI through NativeBridge,
 * the project's single System.loadLibrary site).
 */
fun interface RootfsExtractor {
    fun extract(
        assetFd: Int,
        assetStartOffset: Long,
        destDir: String,
        totalBytes: Long,
        listener: (RootfsInstallProgress) -> Unit,
        cancel: () -> Boolean,
    ): ExtractResult
}

/** Outcome of one install attempt. */
data class InstallOutcome(
    val ok: Boolean,
    val errorCode: ErrorCode?,
    val canceled: Boolean,
    val detail: String?,
)
