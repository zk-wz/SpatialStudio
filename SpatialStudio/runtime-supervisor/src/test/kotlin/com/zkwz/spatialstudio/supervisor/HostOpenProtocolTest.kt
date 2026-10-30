package com.zkwz.spatialstudio.supervisor

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class HostOpenProtocolTest {
    private fun request(path: String = "/home/spatialdesktop/中文 $; movie.mp4") = JSONObject()
        .put("v", 1).put("requestId", "open-test").put("application", "com.zkwz.spatialstudio.player").put("file", path)
    @Test fun `framing preserves filenames without treating them as commands`() {
        val body = request().toString().toByteArray()
        val frame = ByteBuffer.allocate(4 + body.size).putInt(body.size).put(body).array()
        val parsed = HostOpenProtocol.read(ByteArrayInputStream(frame))
        assertEquals("/home/spatialdesktop/中文 $; movie.mp4", parsed.file)
        val output = ByteArrayOutputStream()
        HostOpenProtocol.reply(output, parsed.requestId, "win-test")
        val response = ByteBuffer.wrap(output.toByteArray())
        val bytes = ByteArray(response.int); response.get(bytes)
        assertEquals("accepted", JSONObject(String(bytes)).getString("result"))
    }
    @Test fun `unsupported versions relative paths and malformed utf8 fail`() {
        for (value in listOf(request().put("v", 2), request("relative.mp4"), request("/a\u0000.mp4"), request().put("requestId", "bad id"))) {
            assertThrows(Exception::class.java) { HostOpenProtocol.decode(value.toString().toByteArray()) }
        }
        assertThrows(Exception::class.java) { HostOpenProtocol.decode(byteArrayOf(0xff.toByte())) }
    }
    @Test fun `oversized and incomplete frames fail before activation`() {
        for (data in listOf(ByteBuffer.allocate(4).putInt(8193).array(), ByteBuffer.allocate(4).putInt(-1).array(), byteArrayOf(0,0), byteArrayOf(0,0,0,10,1))) {
            assertThrows(Exception::class.java) { HostOpenProtocol.read(ByteArrayInputStream(data)) }
        }
    }
}
