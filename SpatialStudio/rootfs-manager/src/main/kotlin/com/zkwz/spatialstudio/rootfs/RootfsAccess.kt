package com.zkwz.spatialstudio.rootfs

/** Process-local ownership for runtime use and maintenance of one RootfsManager. Never waits or queues. */
internal class RootfsAccess {
    private var users = 0
    private var exclusive = false

    @Synchronized
    fun tryUse(): AutoCloseable? {
        if (exclusive) return null
        users++
        return lease { users-- }
    }

    @Synchronized
    fun tryExclusive(): AutoCloseable? {
        if (exclusive || users != 0) return null
        exclusive = true
        return lease { exclusive = false }
    }

    private fun lease(release: () -> Unit): AutoCloseable {
        var closed = false
        return AutoCloseable {
            synchronized(this) {
                if (!closed) {
                    closed = true
                    release()
                }
            }
        }
    }
}
