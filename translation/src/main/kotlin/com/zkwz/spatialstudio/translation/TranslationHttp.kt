package com.zkwz.spatialstudio.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Fixed service callers only; content remains in bounded memory and is never logged. */
internal class TranslationHttp {
    private val workers = ThreadPoolExecutor(3, 3, 30, TimeUnit.SECONDS, ArrayBlockingQueue(12),
        { task -> Thread(task, "translation-io").apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy())
        .apply { allowCoreThreadTimeOut(true) }

    suspend fun text(url: String, body: String? = null, json: Boolean = false, token: String? = null): String =
        request(url, body, json, token, 1024 * 1024) { it.toString("UTF-8") }

    suspend fun bytes(url: String, body: String, maxBytes: Int): ByteArray =
        request(url, body, false, null, maxBytes) { it.toByteArray() }

    private suspend fun <T> request(url: String, body: String?, json: Boolean, token: String?,
        maxBytes: Int, finish: (ByteArrayOutputStream) -> T): T = try { withTimeout(35_000) {
        suspendCancellableCoroutine { continuation ->
            val connection = AtomicReference<HttpURLConnection?>()
            try {
                val task = workers.submit {
                    try {
                        if (!continuation.isActive) return@submit
                        val socket = URI(url).toURL().openConnection() as HttpURLConnection
                        connection.set(socket)
                        try {
                            if (!continuation.isActive) return@submit
                            socket.connectTimeout = 12_000; socket.readTimeout = 25_000
                            socket.instanceFollowRedirects = false
                            socket.setRequestProperty("User-Agent", "SpatialStudio/1.0")
                            socket.setRequestProperty("Accept", "*/*")
                            if (token != null) socket.setRequestProperty("Authorization", "Bearer $token")
                            if (body != null) {
                                socket.requestMethod = "POST"; socket.doOutput = true
                                socket.setRequestProperty("Content-Type", if (json) "application/json; charset=utf-8" else "application/x-www-form-urlencoded; charset=utf-8")
                                socket.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                            }
                            when (socket.responseCode) {
                                200 -> Unit
                                401, 403 -> throw TranslationException(TranslationFailure.AUTH)
                                429 -> throw TranslationException(TranslationFailure.RATE_LIMIT)
                                else -> throw TranslationException(TranslationFailure.SERVICE)
                            }
                            val result = socket.inputStream.use { input ->
                                val output = ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    if (!continuation.isActive) throw CancellationException()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    if (output.size() + count > maxBytes) throw TranslationException(TranslationFailure.SERVICE)
                                    output.write(buffer, 0, count)
                                }
                                finish(output)
                            }
                            if (continuation.isActive) continuation.resume(result)
                        } finally { connection.compareAndSet(socket, null); socket.disconnect() }
                    } catch (failure: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(when (failure) {
                            is TranslationException -> failure
                            is java.io.IOException -> TranslationException(TranslationFailure.NETWORK)
                            else -> TranslationException(TranslationFailure.SERVICE)
                        })
                    }
                }
                continuation.invokeOnCancellation { connection.getAndSet(null)?.disconnect(); task.cancel(true) }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                continuation.resumeWithException(TranslationException(TranslationFailure.SERVICE))
            }
        }
    } } catch (_: TimeoutCancellationException) { throw TranslationException(TranslationFailure.NETWORK) }
}
