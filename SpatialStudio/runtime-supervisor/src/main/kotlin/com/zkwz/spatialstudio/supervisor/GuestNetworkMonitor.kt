package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One notification source per PRoot session. No addresses are exported by Android. */
internal class GuestNetworkMonitor(private val context: Context, private val runtime: File) {
    private val connectivity by lazy { context.getSystemService(ConnectivityManager::class.java)!! }
    private val signal = File(runtime, "network-change")
    private var callback: ConnectivityManager.NetworkCallback? = null

    @Synchronized
    fun prepare(): String {
        val library = File(runtime, "libspatial-address-monitor.so")
        if (callback == null) {
            val stage = File.createTempFile("network-", ".tmp", runtime)
            try {
                context.assets.open("guest-tools/address-monitor.so").use { input ->
                    stage.outputStream().use(input::copyTo)
                }
                Files.move(stage.toPath(), library.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                stage.delete()
            }
            signal.createNewFile()
            val listener = object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = changed()
                override fun onLost(network: Network) = changed()
                private fun changed() {
                    signal.setLastModified(System.currentTimeMillis())
                }
            }
            connectivity.registerDefaultNetworkCallback(listener)
            callback = listener
        }
        return "/run/spatialdesktop/" + library.name
    }

    @Synchronized
    fun stop() {
        callback?.let { connectivity.unregisterNetworkCallback(it) }
        callback = null
    }
}
