package com.zkwz.spatialstudio.supervisor

import android.net.LocalSocket
import com.zkwz.spatialstudio.runtime.api.GuestTray
import com.zkwz.spatialstudio.runtime.api.GuestTrayItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException

private const val SHOW = 1
private const val QUIT = 2

/** Register the host when the session bus appears, before a tray-only application can hide its window. */
class GuestStatusNotifier(supervisor: RuntimeSupervisor, scope: CoroutineScope) : GuestTray {
    private val visible = MutableStateFlow<List<GuestTrayItem>>(emptyList())
    override val items = visible.asStateFlow()
    @Volatile private var active: TraySession? = null

    init {
        scope.launch(Dispatchers.IO) { supervisor.busObservers.observe(BusObserver.TRAY, ::exchange) }
    }

    override fun show(item: GuestTrayItem) { active?.request(item, quit = false) }
    override fun quit(item: GuestTrayItem) = active?.request(item, quit = true) == true

    private suspend fun exchange(socket: LocalSocket, input: DataInputStream, epoch: String) {
        val session = TraySession(epoch)
        active = session
        try {
            coroutineScope {
                val writer = launch { session.writeCommands(DataOutputStream(socket.outputStream.buffered())) }
                val reader = launch { while (true) visible.value = session.read(input) }
                try { reader.join() } finally {
                    writer.cancel(); reader.cancel()
                    // LocalSocket.read is blocking; wake it before joining the children.
                    runCatching { socket.shutdownInput() }; runCatching { socket.shutdownOutput() }
                }
            }
        } finally {
            active = null
            session.close()
            visible.value = emptyList()
        }
    }
}

internal class TraySession(private val epoch: String) {
    private val entries = linkedMapOf<Int, GuestTrayItem>()
    private val commands = Channel<Pair<Int, Int>>(Channel.BUFFERED)

    private fun DataInputStream.text(): String {
        val size = readInt()
        if (size !in 0..65536) throw IOException("Invalid tray field size")
        return String(ByteArray(size).also { readFully(it) }, Charsets.UTF_8)
    }

    fun read(input: DataInputStream): List<GuestTrayItem> {
        val event = input.readUnsignedByte()
        val token = input.readInt()
        val item = when (event) {
            1 -> {
                val pid = input.readInt(); val flags = input.readUnsignedByte()
                GuestTrayItem("$epoch:$token", pid, input.text(), input.text(), flags and SHOW != 0, flags and QUIT != 0)
            }
            2 -> null
            else -> throw IOException("Unknown tray event")
        }
        return synchronized(entries) {
            if (item == null) entries.remove(token) else entries[token] = item
            entries.values.toList()
        }
    }

    fun request(item: GuestTrayItem, quit: Boolean): Boolean {
        if ((quit && !item.canQuit) || (!quit && !item.canShow)) return false
        val token = synchronized(entries) { entries.entries.firstOrNull { it.value == item }?.key } ?: return false
        return commands.trySend((if (quit) QUIT else SHOW) to token).isSuccess
    }

    suspend fun writeCommands(output: DataOutputStream) {
        for ((action, token) in commands) {
            output.writeByte(action); output.writeInt(token); output.flush()
        }
    }

    fun close() { commands.close() }
}
