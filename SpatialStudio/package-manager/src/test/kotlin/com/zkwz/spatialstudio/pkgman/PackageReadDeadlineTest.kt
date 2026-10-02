package com.zkwz.spatialstudio.pkgman

import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.SocketTimeoutException
import org.junit.Assert.*
import org.junit.Test

class PackageReadDeadlineTest {
    @Test fun connectionBudgetsKeepOriginalDeadlineAndShortRpcCeiling() {
        var now = 0L
        val operation = PackageReadDeadline(10, { now }) {}
        now = 6_000_000
        val first = operation.forConnection(2) {}
        assertEquals(2, first.remainingTimeoutMs())
        now = 8_000_000
        assertThrows(SocketTimeoutException::class.java) { first.check() }
        val second = operation.forConnection(10) {}
        assertEquals(2, second.remainingTimeoutMs())
        now = 10_000_000
        assertThrows(SocketTimeoutException::class.java) { second.check() }
        assertThrows(SocketTimeoutException::class.java) { operation.forConnection(10) {} }
    }

    @Test fun remainingTimeoutShrinksAndNeverBecomesInfinite() {
        var now = 0L
        val timeouts = mutableListOf<Int>()
        val deadline = PackageReadDeadline(10, { now }, timeouts::add)
        deadline.beforeBlockingRead()
        now = 9_999_999
        deadline.beforeBlockingRead()
        assertEquals(listOf(10, 1), timeouts)
        now = 10_000_000
        assertThrows(SocketTimeoutException::class.java) { deadline.beforeBlockingRead() }
    }

    @Test fun dripFeedCannotRenewTheDeadline() {
        var now = 0L
        val timeouts = mutableListOf<Int>()
        val deadline = PackageReadDeadline(10, { now }, timeouts::add)
        val slow = object : InputStream() {
            override fun read(): Int { now += 3_000_000; return 'x'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                b[off] = read().toByte()
                return 1
            }
        }
        val reader = PackageResponseReader(slow, deadline = deadline)
        assertThrows(SocketTimeoutException::class.java) { reader.readLine() }
        assertEquals(listOf(10, 7, 4, 1), timeouts)
    }

    @Test fun bufferedEventsAndFinalLfCannotArriveAfterDeadline() {
        var now = 0L
        val deadline = PackageReadDeadline(10, { now }) {}
        val reader = PackageResponseReader(ByteArrayInputStream("event\nterminal\n".toByteArray()), deadline = deadline)
        assertEquals("event", reader.readLine())
        now = 10_000_000
        assertThrows(SocketTimeoutException::class.java) { reader.readLine() }
        val late = object : InputStream() {
            override fun read(): Int { now += 10_000_000; return '\n'.code }
            override fun read(b: ByteArray, off: Int, len: Int): Int { b[off] = read().toByte(); return 1 }
        }
        val lateDeadline = PackageReadDeadline(10, { now }) {}
        assertThrows(SocketTimeoutException::class.java) { PackageResponseReader(late, deadline = lateDeadline).readLine() }
    }

    @Test fun monotonicWrapAndResponseJustBeforeDeadlineWork() {
        var now = Long.MAX_VALUE - 5_000_000
        val deadline = PackageReadDeadline(10, { now }) {}
        now += 9_999_999
        deadline.check()
        assertEquals("ok", PackageResponseReader(ByteArrayInputStream("ok\n".toByteArray()), deadline = deadline).readLine())
        now++
        assertThrows(SocketTimeoutException::class.java) { deadline.check() }
    }
}
