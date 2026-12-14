package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import java.util.Collections

/** Actor-confined ownership of registered requests and their fork acknowledgements.
 * This is not proof of exec success, descendants, or a Wayland connection's lifetime.
 */
internal class GuestProcessRegistry {
    private data class Request(
        val argv: List<String>, val retainOnWriteFailure: Boolean, var process: GuestProcess? = null,
    )
    private val requests = linkedMapOf<LaunchId, Request>()
    private val owners = mutableMapOf<Int, LaunchId>()

    enum class Update { APPLIED, DUPLICATE, UNKNOWN_LAUNCH, INVALID_PID, PID_CHANGED, PID_IN_USE }

    fun register(id: LaunchId, argv: List<String>, retainOnWriteFailure: Boolean = false) {
        check(id !in requests) { "launch already registered" }
        requests[id] = Request(Collections.unmodifiableList(ArrayList(argv)), retainOnWriteFailure)
    }

    /** A protected write may have reached the guest before the transport reported failure. */
    fun writeFailed(id: LaunchId) {
        if (requests[id]?.retainOnWriteFailure != true) remove(id)
    }

    fun started(id: LaunchId, pid: Int): Update {
        val request = requests[id] ?: return Update.UNKNOWN_LAUNCH
        if (pid <= 0) return Update.INVALID_PID
        request.process?.let { return if (it.guestPid == pid) Update.DUPLICATE else Update.PID_CHANGED }
        if (pid in owners) return Update.PID_IN_USE
        request.process = GuestProcess(id, pid, request.argv)
        owners[pid] = id
        return Update.APPLIED
    }

    fun exited(id: LaunchId, pid: Int): Update {
        val request = requests[id] ?: return Update.UNKNOWN_LAUNCH
        if (pid < 0) return Update.INVALID_PID
        val registeredPid = request.process?.guestPid
        if (registeredPid != null && registeredPid != pid) return Update.PID_CHANGED
        // pid=0 is the producer's pre-fork failure terminal. A known request can
        // also finish before any Started has been observed; never resurrect it.
        if (registeredPid == null && owners[pid]?.let { it != id } == true) return Update.PID_IN_USE
        remove(id)
        return Update.APPLIED
    }

    fun remove(id: LaunchId) {
        requests.remove(id)?.process?.let { owners.remove(it.guestPid) }
    }

    fun clear() { requests.clear(); owners.clear() }

    fun snapshot(): List<GuestProcess> = requests.values.mapNotNull { it.process }
}
