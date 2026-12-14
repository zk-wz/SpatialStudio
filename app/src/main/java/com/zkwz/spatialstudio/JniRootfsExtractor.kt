package com.zkwz.spatialstudio

import com.zkwz.spatialstudio.rootfs.ExtractResult
import com.zkwz.spatialstudio.rootfs.RootfsExtractor
import com.zkwz.spatialstudio.rootfs.RootfsInstallProgress
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real [RootfsExtractor] backed by NativeBridge JNI (the project's single
 * System.loadLibrary site stays in NativeBridge).
 */
class JniRootfsExtractor : RootfsExtractor {
    override fun extract(
        assetFd: Int,
        assetStartOffset: Long,
        destDir: String,
        totalBytes: Long,
        listener: (RootfsInstallProgress) -> Unit,
        cancel: () -> Boolean,
    ): ExtractResult {
        val cancelFlag = AtomicBoolean(false)
        val resultJson = try {
            NativeBridge.nativeExtractRootfs(
                fd = assetFd,
                startOffset = assetStartOffset,
                destPath = destDir,
                expectedTotal = totalBytes,
                listener = object : NativeBridge.RootfsProgressListener {
                    override fun onProgress(bytesWritten: Long, totalBytes: Long, currentEntry: String) {
                        if (cancel()) cancelFlag.set(true)
                        val total = if (totalBytes > 0) totalBytes else 1L
                        val fraction = (bytesWritten.toDouble() / total).toFloat().coerceIn(0f, 1f)
                        listener(RootfsInstallProgress(bytesWritten, totalBytes, fraction, currentEntry))
                    }
                },
                cancel = cancelFlag,
            )
        } catch (e: Throwable) {
            return ExtractResult(
                ok = false, errorCode = ErrorCode.ROOTFS_INSTALL_FAILED, canceled = false,
                wroteBytes = 0, entryCount = 0,
                problems = listOf("jni exception: ${e.javaClass.name}: ${e.message}"),
            )
        } ?: return ExtractResult(
            ok = false, errorCode = ErrorCode.ROOTFS_INSTALL_FAILED, canceled = false,
            wroteBytes = 0, entryCount = 0, problems = listOf("native call returned null"),
        )
        return parseResult(resultJson)
    }

    private fun parseResult(json: String): ExtractResult {
        val o = JSONObject(json)
        val problems = mutableListOf<String>()
        o.optString("detail").takeIf { it.isNotEmpty() }?.let { problems.add(it) }
        val arr = o.optJSONArray("problems")
        if (arr != null) {
            for (i in 0 until arr.length()) problems.add(arr.getString(i))
        }
        return ExtractResult(
            ok = o.optBoolean("ok", false),
            errorCode = o.optInt("errorCode", 0).takeIf { it != 0 }?.let { ErrorCode(-it) },
            canceled = o.optBoolean("canceled", false),
            wroteBytes = o.optLong("wroteBytes", 0),
            entryCount = o.optLong("entryCount", 0),
            problems = problems,
        )
    }
}
