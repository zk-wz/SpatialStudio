package com.zkwz.spatialstudio.compositor

import com.zkwz.spatialstudio.runtime.api.GuestSpectrum
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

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

    /** AudioTrack has consumed [0, position). Leave the cursor there for the next FIFO read. */
    fun offer(pcm: ByteBuffer) { current?.offer(pcm) }

    private class Session : Runnable {
        val listeners = CopyOnWriteArrayList<(FloatArray) -> Unit>()
        // One permit per occupied slot, not per frame. A slow FFT only loses stale visuals.
        private val ready = Semaphore(0)
        private val pending = AtomicReference<ByteArray?>()
        private var partial = ByteArray(PcmBands.BYTES)
        private var spare = ByteArray(PcmBands.BYTES)
        private var length = 0
        @Volatile private var ended = false

        fun end() { ended = true; ready.release() }

        // Serialize only overlapping writers at session turnover. Neither FFT nor UI takes this lock.
        @Synchronized fun offer(pcm: ByteBuffer) {
            pcm.flip()
            while (pcm.hasRemaining()) {
                val n = minOf(pcm.remaining(), partial.size - length)
                pcm.get(partial, length, n)
                length += n
                if (length == partial.size) {
                    val replaced = pending.getAndSet(partial)
                    length = 0
                    if (replaced != null) {
                        partial = replaced
                    } else {
                        partial = spare
                        ready.release()
                    }
                }
            }
        }

        override fun run() {
            val analyzer = PcmBands()
            var work = ByteArray(PcmBands.BYTES)
            var audible = false
            while (true) {
                val frame = if (audible) ready.tryAcquire(150, TimeUnit.MILLISECONDS) else {
                    ready.acquire()
                    true
                }
                if (ended) return
                if (frame) {
                    // Publish the returned buffer before marking the slot empty. The next
                    // producer takes it before signalling us, so work is exclusively ours.
                    spare = work
                    work = pending.getAndSet(null)!!
                    analyzer.transform(work)
                } else analyzer.levels.fill(0f)
                val active = analyzer.levels.any { it != 0f }
                if (active || audible) for (listener in listeners) listener(analyzer.levels)
                audible = active
            }
        }
    }
}
