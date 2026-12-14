package com.zkwz.spatialstudio.download

import java.io.IOException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

class ArtifactCacheBusy : IOException("resource cache in use")

/** Admission only; no lock is held during I/O. New consumers can wait for an automatic migration. */
class ArtifactCacheAccess {
    private val gate = ReentrantLock()
    private val released = gate.newCondition()
    private var users = 0
    private var maintenance = false

    fun beginUse(waitForMaintenance: Boolean = false) {
        gate.lockInterruptibly()
        try {
            while (maintenance) {
                if (!waitForMaintenance) throw ArtifactCacheBusy()
                released.await()
            }
            users++
        } finally { gate.unlock() }
    }
    fun endUse() = gate.withLock { check(users > 0); users--; Unit }

    fun <T> maintain(otherUse: () -> Boolean = { false }, block: () -> T): T {
        gate.withLock {
            if (maintenance || users != 0 || otherUse()) throw ArtifactCacheBusy()
            maintenance = true
        }
        try { return block() } finally { gate.withLock { maintenance = false; released.signalAll() } }
    }
}
