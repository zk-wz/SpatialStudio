package com.zkwz.spatialstudio.supervisor

import org.json.JSONObject
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/** Separate from session-control v7: one bounded, versioned desktop activation per connection. */
object HostOpenProtocol {
    const val VERSION = 1
    const val MAX_FRAME = 8192
    data class Request(val requestId: String, val application: String, val file: String?)

    fun decode(bytes: ByteArray): Request {
        require(bytes.size in 1..MAX_FRAME)
        val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        val json = JSONObject(text)
        require(json.get("v") == VERSION)
        val id = json.getString("requestId")
        require(id.matches(Regex("[A-Za-z0-9._-]{1,96}")))
        val application = json.getString("application")
        require(application.matches(Regex("[A-Za-z0-9._-]{1,160}")))
        val file = if (json.isNull("file")) null else json.getString("file")
        require(file == null || (file.startsWith('/') && file.toByteArray(Charsets.UTF_8).size <= 4096 && '\u0000' !in file))
        return Request(id, application, file)
    }

    fun read(input: InputStream, afterRead: () -> Unit = {}): Request {
        fun exact(size: Int): ByteArray {
            val data = ByteArray(size)
            var offset = 0
            while (offset < size) {
                val count = input.read(data, offset, size - offset)
                afterRead()
                require(count > 0) { "incomplete host open frame" }
                offset += count
            }
            return data
        }
        val header = java.nio.ByteBuffer.wrap(exact(4)).int
        require(header in 1..MAX_FRAME)
        return decode(exact(header))
    }

    fun reply(output: OutputStream, requestId: String, windowId: String?) {
        val response = JSONObject().put("v", VERSION).put("requestId", requestId)
            .put("result", if (windowId != null) "accepted" else "rejected")
        windowId?.let { response.put("windowId", it) }
        val body = response.toString().toByteArray(Charsets.UTF_8)
        DataOutputStream(output).apply { writeInt(body.size); write(body); flush() }
    }
}
