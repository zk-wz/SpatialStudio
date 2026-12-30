package com.zkwz.spatialstudio.runtime.api

import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.CharacterCodingException

/**
 * Session-control wire messages (line-delimited JSON over the private Unix
 * socket). Contract single source: `protocol/control-schema/v1.md`
 * §会话控制协议 v7. Both native endpoints share `runtime-ipc::SessionCtl`.
 *
 * Every message carries `v` (protocol version). `decode` rejects messages
 * with a missing/non-int `v` as protocol errors. Standalone decoding keeps
 * stale values; the supervisor supplies its expected version on the socket.
 */
sealed class SessionCtlMessage {
    abstract val v: Int
    data class Hello(override val v: Int, val pid: Int, val version: String) : SessionCtlMessage()
    data class Ack(override val v: Int) : SessionCtlMessage()
    data class Launch(
        override val v: Int,
        val id: String,
        val argv: List<String>,
        val env: Map<String, String> = emptyMap(),
        val uid: Int? = null,
        val gid: Int? = null,
        val protectOnDisconnect: Boolean = false,
    ) : SessionCtlMessage()
    data class Started(override val v: Int, val id: String, val pid: Int) : SessionCtlMessage()
    data class Exit(override val v: Int, val id: String, val pid: Int, val exitCode: Int?, val signal: Int?, val treeExited: Boolean = false) : SessionCtlMessage()
    data class Kill(override val v: Int, val id: String) : SessionCtlMessage()
    data class Shutdown(override val v: Int) : SessionCtlMessage()
    data class Event(override val v: Int, val level: String, val event: String, val fields: Map<String, String> = emptyMap()) : SessionCtlMessage()
    data class Err(override val v: Int, val code: Int, val detail: String) : SessionCtlMessage()
}

object SessionCtlCodec {
    const val MAX_LINE_BYTES = 64 * 1024
    const val PROTOCOL_VERSION = IpcVersion.CURRENT

    sealed class FrameError(
        detail: String,
        val errorCode: ErrorCode = ErrorCode.GUEST_INIT_PROTOCOL_ERROR,
        cause: Throwable? = null,
    ) : IllegalArgumentException(detail, cause) {
        class Oversized : FrameError("line exceeds $MAX_LINE_BYTES bytes")
        class Invalid(detail: String = "invalid control message", cause: Throwable? = null) : FrameError(detail, cause = cause)
        class VersionMismatch(val actual: Int, val hello: Boolean) :
            FrameError("guest-init version mismatch v=$actual", ErrorCode.GUEST_INIT_VERSION_MISMATCH)
    }

    /** Serialize before registering the launch. The delimiter isn't part of the byte budget. */
    fun encodeFrame(msg: SessionCtlMessage): ByteArray {
        val line = encode(msg)
        if (line.length > MAX_LINE_BYTES) throw FrameError.Oversized()
        val frame = (line + '\n').toByteArray(Charsets.UTF_8)
        if (frame.size - 1 > MAX_LINE_BYTES) throw FrameError.Oversized()
        return frame
    }

    fun encode(msg: SessionCtlMessage): String = when (msg) {
        is SessionCtlMessage.Hello -> JSONObject()
            .put("type", "hello").put("v", msg.v)
            .put("pid", msg.pid).put("version", msg.version)
        is SessionCtlMessage.Ack -> JSONObject()
            .put("type", "ack").put("v", msg.v)
        is SessionCtlMessage.Launch -> JSONObject()
            .put("type", "launch").put("v", msg.v)
            .put("id", msg.id).put("argv", JSONArray(msg.argv)).put("env", JSONObject(msg.env))
            .put("protect_on_disconnect", msg.protectOnDisconnect)
            .apply {
                msg.uid?.let { put("uid", it) }
                msg.gid?.let { put("gid", it) }
            }
        is SessionCtlMessage.Started -> JSONObject()
            .put("type", "started").put("v", msg.v)
            .put("id", msg.id).put("pid", msg.pid)
        is SessionCtlMessage.Exit -> JSONObject()
            .put("type", "exit").put("v", msg.v)
            .put("id", msg.id).put("pid", msg.pid)
            .putOpt("exit_code", msg.exitCode).putOpt("signal", msg.signal).put("tree_exited", msg.treeExited)
        is SessionCtlMessage.Kill -> JSONObject()
            .put("type", "kill").put("v", msg.v)
            .put("id", msg.id)
        is SessionCtlMessage.Event -> JSONObject()
            .put("type", "event").put("v", msg.v)
            .put("level", msg.level).put("event", msg.event).put("fields", JSONObject(msg.fields))
        is SessionCtlMessage.Shutdown -> JSONObject()
            .put("type", "shutdown").put("v", msg.v)
        is SessionCtlMessage.Err -> JSONObject()
            .put("type", "err").put("v", msg.v)
            .put("code", msg.code).put("detail", msg.detail)
    }.toString()

    fun decode(line: String): SessionCtlMessage {
        // Every UTF-16 code unit takes at most three UTF-8 bytes.
        if (line.length > MAX_LINE_BYTES ||
            (line.length > MAX_LINE_BYTES / 3 && line.toByteArray(Charsets.UTF_8).size > MAX_LINE_BYTES)
        ) throw FrameError.Oversized()
        return decodePayload(line, expectedVersion = null)
    }

    /** Socket input already has byte offsets. Do not re-encode it or repair bad UTF-8. */
    fun decode(bytes: ByteArray, start: Int, end: Int, expectedVersion: Int? = null): SessionCtlMessage {
        if (end - start > MAX_LINE_BYTES) throw FrameError.Oversized()
        val line = try {
            bytes.decodeToString(start, end, throwOnInvalidSequence = true)
        } catch (error: CharacterCodingException) {
            throw FrameError.Invalid("invalid UTF-8", error)
        }
        return decodePayload(line, expectedVersion)
    }

    private fun decodePayload(line: String, expectedVersion: Int?): SessionCtlMessage = try {
        val o = JSONObject(line)
        // getInt coerces quoted numbers, rounds decimals and truncates large values.
        val v = o.opt("v") as? Int ?: throw FrameError.Invalid("missing or non-integer v")
        if (expectedVersion != null && v != expectedVersion) {
            throw FrameError.VersionMismatch(v, o.optString("type") == "hello")
        }
        decodeMessage(o, v)
    } catch (error: org.json.JSONException) {
        // Parser diagnostics can contain the payload. Never echo those to the peer.
        throw FrameError.Invalid(cause = error)
    }

    private fun decodeMessage(o: JSONObject, v: Int): SessionCtlMessage {
        return when (o.optString("type")) {
            "hello" -> SessionCtlMessage.Hello(v, o.getInt("pid"), o.optString("version"))
            "ack" -> SessionCtlMessage.Ack(v)
            "launch" -> {
                val argvArray = o.optJSONArray("argv") ?: throw FrameError.Invalid("launch missing argv")
                SessionCtlMessage.Launch(
                    v = v,
                    id = o.getString("id"),
                    argv = (0 until argvArray.length()).map { argvArray.getString(it) },
                    env = jsonObjectToMap(o.optJSONObject("env")),
                    uid = if (o.has("uid")) o.getInt("uid") else null,
                    gid = if (o.has("gid")) o.getInt("gid") else null,
                    protectOnDisconnect = requireBoolean(o, "protect_on_disconnect"),
                )
            }
            "started" -> SessionCtlMessage.Started(v, o.getString("id"), o.getInt("pid"))
            "exit" -> SessionCtlMessage.Exit(
                v = v,
                id = o.getString("id"),
                pid = o.getInt("pid"),
                exitCode = if (o.has("exit_code")) o.optInt("exit_code") else null,
                signal = if (o.has("signal")) o.optInt("signal") else null,
                treeExited = requireBoolean(o, "tree_exited"),
            )
            "kill" -> SessionCtlMessage.Kill(v, o.getString("id"))
            "event" -> SessionCtlMessage.Event(
                v = v,
                level = o.optString("level"),
                event = o.optString("event"),
                fields = jsonObjectToMap(o.optJSONObject("fields")),
            )
            "shutdown" -> SessionCtlMessage.Shutdown(v)
            "err" -> SessionCtlMessage.Err(v, o.getInt("code"), o.optString("detail"))
            else -> throw FrameError.Invalid("unknown message type")
        }
    }

    private fun requireBoolean(o: JSONObject, name: String): Boolean {
        if (!o.has(name)) return false
        return o.get(name) as? Boolean ?: throw FrameError.Invalid("$name must be boolean")
    }

    private fun jsonObjectToMap(o: org.json.JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        return o.keys().asSequence().associateWith { o.getString(it) }
    }
}
