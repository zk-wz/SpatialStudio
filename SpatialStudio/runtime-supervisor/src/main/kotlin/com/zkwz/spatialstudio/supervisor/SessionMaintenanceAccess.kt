package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SessionMaintenanceSnapshot(
    val activeOperations: Int = 0,
    val packageProvisionRunning: Boolean = false,
    val pendingProvisionCommands: Int = 0,
    val stopping: Boolean = false,
)

/** Non-queuing admission. Remote writers outlive the coroutine waiting for their result. */
internal class SessionMaintenanceAccess {
    private var users = 0
    private var stopping = false
    private var packageProvision = false
    private val commands = mutableSetOf<LaunchId>()
    private val state = MutableStateFlow(SessionMaintenanceSnapshot())
    val snapshot = state.asStateFlow()

    private fun publish() {
        state.value = SessionMaintenanceSnapshot(users, packageProvision, commands.size, stopping)
    }

    @Synchronized fun tryUse(): AutoCloseable? {
        if (stopping) return null
        users++
        publish()
        return lease { users-- }
    }

    /** Package/keyring writers are single-flight, including commands left behind by timed-out waits. */
    @Synchronized fun tryPackageProvision(): AutoCloseable? {
        if (stopping || packageProvision || commands.isNotEmpty()) return null
        packageProvision = true
        users++
        publish()
        return lease { packageProvision = false; users-- }
    }

    @Synchronized fun protectCommand(id: LaunchId) {
        check(!stopping)
        commands.add(id)
        publish()
    }

    @Synchronized fun commandExited(id: LaunchId, treeExited: Boolean): Boolean {
        if (id in commands && !treeExited) return false
        commands.remove(id); publish()
        return true
    }

    @Synchronized fun hasProtectedCommands(): Boolean = commands.isNotEmpty()
    @Synchronized fun sessionExited() { commands.clear(); publish() }

    @Synchronized fun tryStop(): AutoCloseable? {
        if (stopping || users != 0 || commands.isNotEmpty()) return null
        stopping = true
        publish()
        return lease { stopping = false }
    }

    private fun lease(release: () -> Unit): AutoCloseable {
        var closed = false
        return AutoCloseable {
            synchronized(this) {
                if (!closed) { closed = true; release(); publish() }
            }
        }
    }
}
