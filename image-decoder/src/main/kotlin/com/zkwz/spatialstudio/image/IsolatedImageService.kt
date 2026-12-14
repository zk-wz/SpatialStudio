package com.zkwz.spatialstudio.image

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Parcelable
import android.os.Process

object ImageProtocol {
    const val VERSION = 1 // Guest socket framing remains v1.
    const val BINDER_VERSION = 2 // Structured status in the isolated decoder reply.
    const val MAGIC = 0x53494d47
    const val DESCRIPTOR = "com.zkwz.spatialstudio.image.v1"
    const val DECODE = IBinder.FIRST_CALL_TRANSACTION
    const val USAGE = DECODE + 0x100
}

abstract class IsolatedImageService : Service() {
    protected abstract fun decode(fd: Int, kind: Int, width: Int, height: Int): LongArray?

    override fun onCreate() {
        super.onCreate()
        check(Process.isIsolated()) { "decoder isolation unavailable" }
    }

    private val endpoint = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != ImageProtocol.DECODE && code != ImageProtocol.USAGE) return super.onTransact(code, data, reply, flags)
            check(Binder.getCallingUid() == applicationInfo.uid) { "decoder caller rejected" }
            data.enforceInterface(ImageProtocol.DESCRIPTOR)
            check(data.readInt() == ImageProtocol.BINDER_VERSION) { "decoder version rejected" }
            if (code == ImageProtocol.USAGE) {
                check(data.dataAvail() == 0) { "decoder trailing usage data" }
                val target = checkNotNull(reply)
                target.writeNoException()
                target.writeInt(ImageProtocol.BINDER_VERSION)
                target.writeInt(Process.myPid())
                target.writeLong(Process.getElapsedCpuTime())
                return true
            }
            val kind = data.readInt()
            val width = data.readInt()
            val height = data.readInt()
            val input = data.readTypedObject(ParcelFileDescriptor.CREATOR) ?: error("decoder input missing")
            input.use {
                check(data.dataAvail() == 0) { "decoder trailing data" }
                val result = decode(it.fd, kind, width, height)
                check(result != null && result.size == 5) { "decoder invalid result" }
                if (result[0] != 0L) {
                    check(result[0] in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
                    checkNotNull(reply).apply {
                        writeNoException()
                        writeInt(ImageProtocol.BINDER_VERSION)
                        writeInt(result[0].toInt())
                    }
                    return true
                }
                check(result[1] in 0..Int.MAX_VALUE.toLong()) { "decoder invalid output FD" }
                ParcelFileDescriptor.adoptFd(result[1].toInt()).use { output ->
                    val target = checkNotNull(reply)
                    target.writeNoException()
                    target.writeInt(ImageProtocol.BINDER_VERSION)
                    target.writeInt(0)
                    for (index in 2..4) target.writeInt(result[index].toInt())
                    target.writeTypedObject(output, Parcelable.PARCELABLE_WRITE_RETURN_VALUE)
                }
            }
            return true
        }
    }

    override fun onBind(intent: Intent): IBinder = endpoint
    override fun onDestroy() {
        super.onDestroy()
        Process.killProcess(Process.myPid())
    }
}
