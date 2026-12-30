package com.zkwz.spatialstudio.supervisor

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.ParcelFileDescriptor
import android.system.Os
import android.util.Base64
import com.zkwz.spatialstudio.NativeBridge
import com.zkwz.spatialstudio.platform.SpatialApplication
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One no-window check of the product socket broker; isolation gate evidence is reused. */
object ImageTransportGate {
    fun run(app: SpatialApplication, onlyPng: Boolean = false): JSONObject {
        app.startImageSocketBroker()
        val checks = JSONArray()
        fun test(name: String, body: () -> Boolean) {
            val result = runCatching(body)
            checks.put(JSONObject().put("name", name).put("ok", result.getOrDefault(false)).put("reason", result.exceptionOrNull()?.toString()?.take(200)))
        }
        fun request(bytes: ByteArray, kind: Int, size: Int = 20, attach: Boolean = true, sealed: Boolean = true): Pair<Int, ByteArray?> {
            val input = if (sealed) ParcelFileDescriptor.adoptFd(NativeBridge.nativeImageCreateInput(bytes)) else {
                val file = File(app.cacheDir, "image-transport-unsealed")
                check(!file.exists()); file.writeBytes(bytes)
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).also { check(file.delete()) }
            }
            input.use { encoded ->
                LocalSocket(LocalSocket.SOCKET_SEQPACKET).use { socket ->
                    socket.connect(LocalSocketAddress(File(app.filesDir, "linux/runtime/image-decode.sock").path, LocalSocketAddress.Namespace.FILESYSTEM))
                    socket.soTimeout = 12000
                    if (attach) socket.setFileDescriptorsForSend(arrayOf(encoded.fileDescriptor))
                    val header = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN).putInt(0x53494d47).putInt(1).putInt(kind).putInt(0).putInt(0).array()
                    socket.outputStream.write(header.copyOf(size))
                    socket.setFileDescriptorsForSend(null)
                    val response = ByteArray(25)
                    check(socket.inputStream.read(response) == 24)
                    val descriptors = socket.ancillaryFileDescriptors ?: emptyArray()
                    try {
                        val fields = ByteBuffer.wrap(response).order(ByteOrder.BIG_ENDIAN)
                        check(fields.int == 0x53494d47 && fields.int == 1)
                        val code = fields.int
                        val width = fields.int; val height = fields.int; val stride = fields.int
                        if (code != 0) { check(descriptors.isEmpty()); return code to null }
                        check(descriptors.size == 1)
                        ParcelFileDescriptor.dup(descriptors.single()).use { output ->
                            check(NativeBridge.nativeImageValidate(output.fd, width, height, stride) > 0)
                            val pixels = ByteArray(stride * height)
                            check(Os.pread(output.fileDescriptor, pixels, 0, pixels.size, 0) == pixels.size)
                            return code to pixels
                        }
                    } finally { descriptors.forEach { runCatching { Os.close(it) } } }
                }
            }
        }
        val png = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAIAAAABCAYAAAD0In+KAAAAD0lEQVR4nGP4z8DwHwgbABB5A359Y87XAAAAAElFTkSuQmCC", Base64.DEFAULT)
        val svg = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="2"><rect width="2" height="2" fill="red"/></svg>""".toByteArray()
        test("socket-png-pixels-sealed") { request(png, 1).second?.contentEquals(byteArrayOf(-1,0,0,-1,0,-1,0,-128)) == true }
        if (!onlyPng) {
        test("socket-svg-pixels-sealed") { request(svg, 2).second?.toList()?.chunked(4)?.all { it == listOf<Byte>(-1,0,0,-1) } == true }
        test("socket-missing-FD-rejected") { request(png, 1, attach = false).first != 0 }
        test("socket-unsealed-FD-rejected") { request(png, 1, sealed = false).first != 0 }
        test("socket-oversize-header-rejected") { request(png, 1, size = 21).first != 0 }
        test("socket-host-only-artwork-rejected") { request(png, 4).first == 1 && request(png, 5).first == 1 }
        test("socket-budget-and-content-distinct-on-repeat") {
            val large = """<svg xmlns="http://www.w3.org/2000/svg" width="8192" height="8192"/>""".toByteArray()
            val invalid = png.copyOf(25)
            (1..2).all { request(large, 2).first == 3 && request(invalid, 1).first == 2 }
        }
        fun include(inner: String): String {
            val data = Base64.encodeToString(inner.toByteArray(), Base64.NO_WRAP)
            return """<svg xmlns="http://www.w3.org/2000/svg" xmlns:xi="http://www.w3.org/2001/XInclude" width="2" height="1"><style>rect,use {fill:red !important} .success {fill:lime !important}</style><g opacity="0.5"><xi:include href="data:text/xml;base64,$data"/></g></svg>"""
        }
        test("socket-svg-XInclude-palette-pixels-sealed") {
            val inner = """<svg xmlns="http://www.w3.org/2000/svg" width="2" height="1"><defs><path id="shape" d="M0 0h1v1H0z"/></defs><use href="#shape" style="fill:blue"/><rect class="success" x="1" width="1" height="1"/></svg>"""
            request(include(inner).toByteArray(), 2).second?.contentEquals(byteArrayOf(-1,0,0,-128,0,-1,0,-128)) == true
        }
        test("socket-svg-XInclude-external-rejected") {
            val external = """<svg xmlns="http://www.w3.org/2000/svg" xmlns:i="http://www.w3.org/2001/XInclude" width="2" height="1"><i:include href="file:///private/input"/></svg>"""
            request(external.toByteArray(), 2).first != 0
        }
        test("socket-svg-XInclude-DTD-rejected") {
            request(include("""<!DOCTYPE svg [<!ENTITY x 'x'>]><svg>&x;</svg>""").toByteArray(), 2).first != 0
        }
        test("socket-svg-XInclude-depth-rejected") {
            var xml = "<svg/>"
            repeat(9) { xml = include(xml) }
            request(xml.toByteArray(), 2).first != 0
        }
        test("socket-svg-XInclude-malformed-rejected") { request(include("<svg>").toByteArray(), 2).first != 0 }
        test("socket-recovery-after-rejection") { request(png, 1).second?.size == 8 }
        }
        val failed = (0 until checks.length()).count { !checks.getJSONObject(it).getBoolean("ok") }
        return JSONObject().put("checks", checks).put("failed", failed).put("result", if (failed == 0) "ok" else "failed")
    }
}
