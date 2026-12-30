package com.zkwz.spatialstudio

import java.util.function.BooleanSupplier

/**
 * The ONLY System.loadLibrary("spatial_native") call site in the project
 * (module boundary: see SpatialStudio/AGENTS.md and app/AGENTS.md).
 * JNI symbol names must match `com.zkwz.spatialstudio.NativeBridge`.
 */
object NativeBridge {
    init {
        System.loadLibrary("spatial_native")
    }

    external fun nativeVersion(): String
    external fun nativeChildProcessLimitingEnabled(): Boolean
    external fun nativeImageCreateInput(bytes: ByteArray): Int
    external fun nativeImageValidate(fd: Int, width: Int, height: Int, stride: Int): Int
    external fun nativeImageReadPixels(fd: Int, bitmap: android.graphics.Bitmap): Boolean
    external fun nativeImageReadArtwork(fd: Int): IntArray?
    external fun nativeImageDecode(fd: Int, kind: Int, width: Int, height: Int): LongArray?

    /**
     * Initializes the native tracing bridge (logcat INFO+ + rolling JSONL in
     * [logsDir]). Idempotent. [minLevel]: "debug" | "info"; release passes
     * "info" (logcat device fact: PICO drops DEBUG anyway).
     */
    external fun nativeInitLogging(logsDir: String, minLevel: String)

    /**
     * Streams a tar, tar.gz or tar.zst from the borrowed [fd] into [destPath].
     * The extraction thread polls [cancel] per entry/chunk and after callbacks,
     * independently of [listener] (every >=32 MiB or >=250 ms plus a final
     * tick after directory permissions are restored). Returns a JSON string:
     *   {"ok":true,"wroteBytes":N,"entryCount":N,"problems":[...]}
     *   {"ok":false,"canceled":true}
     *   {"ok":false,"errorCode":-4002,"detail":"..."}
     */
    external fun nativeExtractRootfs(
        fd: Int,
        startOffset: Long,
        destPath: String,
        expectedTotal: Long,
        listener: RootfsProgressListener,
        cancel: BooleanSupplier,
    ): String?

    /** Progress callback invoked by the native extraction thread. */
    interface RootfsProgressListener {
        fun onProgress(bytesWritten: Long, totalBytes: Long, currentEntry: String)
    }
}
