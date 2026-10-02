package com.zkwz.spatialstudio.pkgman

import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class PackageResponseReaderTest {
    @Test fun streamBudgetCountsLfAndUtf8AcrossRows() {
        val rows = "中\nx\n".toByteArray()
        val exact = PackageResponseReader(ByteArrayInputStream(rows), rows.size.toLong())
        assertEquals("中", exact.readLine())
        assertEquals("x", exact.readLine())
        assertThrows(IOException::class.java) { exact.readLine() }
        val short = PackageResponseReader(ByteArrayInputStream(rows), rows.size.toLong() - 1)
        assertEquals("中", short.readLine())
        assertThrows(IOException::class.java) { short.readLine() }
    }

    @Test fun continuousSmallRowsStopAtStreamBudget() {
        val input = object : java.io.InputStream() {
            private var index = 0
            override fun read(): Int = if (index++ % 2 == 0) 'x'.code else '\n'.code
        }
        val bounded = PackageResponseReader(input, 10)
        repeat(5) { assertEquals("x", bounded.readLine()) }
        assertThrows(IOException::class.java) { bounded.readLine() }
    }

    @Test fun exactByteLimitAccepted() {
        val row = "x".repeat(PackageResponseReader.MAX_PAYLOAD_BYTES)
        val reader = reader("$row\n".toByteArray())
        assertEquals(row, reader.readLine())
        assertNull(reader.readLine())
    }

    @Test fun excessByteRejected() {
        rejected(("x".repeat(PackageResponseReader.MAX_PAYLOAD_BYTES + 1) + "\n").toByteArray())
    }

    @Test fun limitCountsUtf8BytesInsteadOfCharacters() {
        rejected(("中".repeat(22000) + "\n").toByteArray())
    }

    @Test fun partialEofIsNotAResponse() {
        rejected("{\"ok\":true}".toByteArray())
    }

    @Test fun malformedUtf8IsRejected() {
        rejected(byteArrayOf(0xc3.toByte(), 0x28, 0x0a))
    }

    @Test fun bufferedRowsRemainSeparateAndUnicodeSurvives() {
        val reader = reader("中文\nsecond\n".toByteArray())
        assertEquals("中文", reader.readLine())
        assertEquals("second", reader.readLine())
        assertNull(reader.readLine())
    }

    private fun reader(bytes: ByteArray) = PackageResponseReader(ByteArrayInputStream(bytes))
    private fun rejected(bytes: ByteArray) {
        assertThrows(IOException::class.java) { reader(bytes).readLine() }
    }
}
