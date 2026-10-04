package com.zkwz.spatialstudio.platform

import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test

class PeerExecutableTest {
    @Test fun prootReadsOnlyArgvZeroAndNeverTouchesArguments() {
        val first = "/usr/local/bin/my-editor\u0000".toByteArray()
        var read = 0
        val input = object : InputStream() {
            override fun read(): Int {
                check(read < first.size) { "accessed private argument" }
                return first[read++].toInt() and 255
            }
        }
        assertEquals("my-editor", PeerExecutable.basename("libspatial_proot_loader.so") { input })
        assertEquals(first.size, read)
    }

    @Test fun ordinaryExecutableDoesNotReadCommandAndMalformedLoaderIsUnknown() {
        assertEquals("my-editor", PeerExecutable.basename("my-editor") { error("must not read") })
        assertNull(PeerExecutable.basename("libspatial_proot_loader.so") { "no-nul".byteInputStream() })
        assertNull(PeerExecutable.basename("libspatial_proot_loader.so") { "a".repeat(4096).byteInputStream() })
    }
}
