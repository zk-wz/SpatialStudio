package com.zkwz.spatialstudio.pkgman

import java.net.SocketTimeoutException

/** Monotonic budget that can be shared across connections without renewing its origin. */
internal class PackageReadDeadline private constructor(
    private val started: Long,
    private val durationNanos: Long,
    private val nanoTime: () -> Long,
    private val setReadTimeout: (Int) -> Unit,
) {
    constructor(timeoutMs: Int, nanoTime: () -> Long = System::nanoTime,
        setReadTimeout: (Int) -> Unit = {}) : this(
        nanoTime(), timeoutMs.toLong() * 1_000_000, nanoTime, setReadTimeout,
    ) { require(timeoutMs > 0) }

    fun check() { remainingNanos() }
    fun isExpired(): Boolean = nanoTime() - started >= durationNanos
    fun remainingTimeoutMs(): Int = ((remainingNanos() + 999_999) / 1_000_000).toInt()

    /** Preserve the operation origin, while retaining the per-RPC ceiling. */
    fun forConnection(timeoutMs: Int, setReadTimeout: (Int) -> Unit): PackageReadDeadline {
        require(timeoutMs > 0)
        check()
        val elapsed = nanoTime() - started
        return PackageReadDeadline(started,
            minOf(durationNanos, elapsed + timeoutMs.toLong() * 1_000_000), nanoTime, setReadTimeout)
    }

    fun beforeBlockingRead() {
        // Round up; never set an infinite zero socket timeout.
        setReadTimeout(remainingTimeoutMs())
    }

    private fun remainingNanos(): Long {
        val remaining = durationNanos - (nanoTime() - started)
        if (remaining <= 0) throw SocketTimeoutException("package response deadline exceeded")
        return remaining
    }
}
