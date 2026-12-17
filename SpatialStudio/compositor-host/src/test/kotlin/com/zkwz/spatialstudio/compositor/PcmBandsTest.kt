package com.zkwz.spatialstudio.compositor

import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class PcmBandsTest {
    private fun tone(bin: Int, opposite: Boolean): ByteArray {
        val pcm = ByteArray(PcmBands.BYTES)
        repeat(PcmBands.FRAMES) { i ->
            val v = (16000 * sin(2 * PI * bin * i / PcmBands.FRAMES)).toInt()
            for (ch in 0..1) {
                val sample = if (ch == 1 && opposite) -v else v
                pcm[4*i + 2*ch] = sample.toByte(); pcm[4*i + 2*ch + 1] = (sample shr 8).toByte()
            }
        }
        return pcm
    }

    @Test fun bassAndTrebleReachDifferentRingsEvenWithOppositePhaseChannels() {
        val analyzer = PcmBands()
        fun peak(): Int = analyzer.levels.indices.maxBy { analyzer.levels[it] }
        analyzer.transform(tone(4, false))
        val bass = peak(); val inPhase = analyzer.levels[bass]
        analyzer.transform(tone(4, true))
        assertEquals(inPhase, analyzer.levels[bass], .001f)
        assertTrue(inPhase > .8f && bass < 8)
        analyzer.transform(tone(256, true))
        assertTrue(peak() > bass + 15 && analyzer.levels[bass] < .01f)
        analyzer.transform(ByteArray(PcmBands.BYTES))
        assertTrue(analyzer.levels.all { it == 0f })
    }

    @Test fun partialReadsAndAnIdlePipeReturnTheSameMixedSpectrumThenSilence() {
        val source = OutputSpectrum()
        val frames = java.util.concurrent.LinkedBlockingQueue<FloatArray>()
        val lease = source.subscribe { frames.add(it.clone()) }
        try {
            val pcm = tone(48, true)
            val predicted = PcmBands().apply { transform(pcm) }.levels
            val piece = ByteBuffer.allocateDirect(719)
            for (start in pcm.indices step piece.capacity()) {
                val count = minOf(piece.capacity(), pcm.size - start)
                piece.clear()
                piece.put(pcm, start, count)
                source.offer(piece)
                assertEquals(count, piece.position())
            }
            assertArrayEquals(predicted, frames.poll(3, java.util.concurrent.TimeUnit.SECONDS), .0001f)
            assertArrayEquals(FloatArray(predicted.size), frames.poll(3, java.util.concurrent.TimeUnit.SECONDS), .0001f)
        } finally { lease.close() }
    }
}
