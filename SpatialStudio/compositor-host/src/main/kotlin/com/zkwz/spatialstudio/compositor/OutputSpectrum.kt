package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import java.util.concurrent.CopyOnWriteArrayList

/** The AudioTrack writer only copies bytes. Analysis and UI consumers cannot stall playback. */
internal class OutputSpectrum : GuestSpectrum {
    @Volatile private var current: Session? = null

    @Synchronized override fun subscribe(onFrame: (FloatArray) -> Unit): AutoCloseable {
        val session = current ?: Session().also { current = it; Thread(it, "guest-spectrum").start() }
        session.listeners.add(onFrame)
        return AutoCloseable { synchronized(this) {
            session.listeners.remove(onFrame)
            if (current === session && session.listeners.isEmpty()) { current = null; session.end() }
        } }
    }

    fun offer(pcm: ByteArray, count: Int) { current?.offer(pcm, count) }

    private class Session : Runnable {
        val listeners = CopyOnWriteArrayList<(FloatArray) -> Unit>()
        private val lock = Object()
        private var partial = ByteArray(PcmBands.BYTES)
        private var pending = ByteArray(PcmBands.BYTES)
        private var length = 0
        private var ready = false
        private var ended = false

        fun end() = synchronized(lock) { ended = true; lock.notify() }
        fun offer(pcm: ByteArray, count: Int) = synchronized(lock) {
            var start = 0
            while (start < count) {
                val n = minOf(count - start, partial.size - length)
                pcm.copyInto(partial, length, start, start + n); start += n; length += n
                if (length == partial.size) {
                    val swap = pending; pending = partial; partial = swap; length = 0; ready = true; lock.notify()
                }
            }
        }

        override fun run() {
            val analyzer = PcmBands()
            var work = ByteArray(PcmBands.BYTES)
            var audible = false
            while (true) {
                val frame = synchronized(lock) {
                    if (!ended && !ready) lock.wait(if (audible) 150L else 0L)
                    if (ended) return
                    if (ready) { val swap = work; work = pending; pending = swap; ready = false; true } else false
                }
                if (frame) analyzer.transform(work) else analyzer.levels.fill(0f)
                val active = analyzer.levels.any { it != 0f }
                if (active || audible) for (listener in listeners) listener(analyzer.levels)
                audible = active
            }
        }
    }
}
