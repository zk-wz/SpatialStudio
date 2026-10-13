package com.zkwz.spatialstudio.supervisor

import android.content.Intent
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.zkwz.spatialstudio.image.ImageProtocol
import com.zkwz.spatialstudio.platform.HostImageDecodeService
import org.json.JSONObject
import java.io.File

class DebugImageDecodeService : HostImageDecodeService() {
    @Volatile private var fault = 0
    override fun onBind(intent: Intent): IBinder {
        val decoder = super.onBind(intent)
        return object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == ImageProtocol.DECODE + 2) {
                    check(getCallingUid() == applicationInfo.uid)
                    data.enforceInterface(ImageProtocol.DESCRIPTOR)
                    val mode = data.readInt()
                    check(mode in 1..2 && data.dataAvail() == 0)
                    fault = mode
                    checkNotNull(reply).writeNoException(); reply.writeInt(Process.myPid())
                    return true
                }
                if (code == ImageProtocol.DECODE && fault != 0) {
                    check(getCallingUid() == applicationInfo.uid)
                    if (fault == 1) Process.killProcess(Process.myPid()) else Thread.sleep(15000)
                }
                if (code != ImageProtocol.DECODE + 1) return decoder.transact(code, data, reply, flags)
                check(getCallingUid() == applicationInfo.uid)
                data.enforceInterface(ImageProtocol.DESCRIPTOR)
                val path = data.readString() ?: error("probe fixture missing")
                val parentPid = data.readInt()
                val socketName = data.readString() ?: error("probe socket missing")
                check(data.dataAvail() == 0)
                fun errno(action: () -> Unit): Int = try { action(); 0 } catch (error: ErrnoException) { error.errno }
                val metadata = errno { Os.stat(path) }
                val content = errno { Os.close(Os.open(path, OsConstants.O_RDONLY, 0)) }
                val signal = errno { Os.kill(parentPid, 0) }
                val network = errno { Os.close(Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0)) }
                val unix = try {
                    LocalSocket().use { it.connect(LocalSocketAddress(socketName, LocalSocketAddress.Namespace.ABSTRACT)) }
                    0
                } catch (_: Exception) { 1 }
                val inherited = File("/proc/self/fd").listFiles()?.any { fd -> runCatching { Os.readlink(fd.path) == path }.getOrDefault(false) }
                check(inherited != null) { "probe FD inventory unavailable" }
                val limits = File("/proc/self/limits").inputStream().use { stream ->
                    val bytes = stream.readNBytes(8193)
                    check(bytes.size <= 8192) { "probe resource limits oversized" }
                    bytes.toString(Charsets.US_ASCII)
                }
                fun limit(name: String): Pair<Long, Long> {
                    val line = limits.lineSequence().first { it.startsWith(name) }.removePrefix(name).trim().split(Regex("\\s+"))
                    return (line[0].toLongOrNull() ?: -1L) to (line[1].toLongOrNull() ?: -1L)
                }
                val cpu = limit("Max cpu time")
                val memory = limit("Max address space")
                val body = JSONObject().put("isolated", Process.isIsolated()).put("metadataErrno", metadata)
                    .put("contentErrno", content).put("signalErrno", signal).put("networkErrno", network)
                    .put("unixDenied", unix != 0).put("privateFdInherited", inherited)
                    .put("cpuSoft", cpu.first).put("cpuHard", cpu.second)
                    .put("memorySoft", memory.first).put("memoryHard", memory.second)
                checkNotNull(reply).writeNoException()
                reply.writeString(body.toString())
                return true
            }
        }
    }
}
