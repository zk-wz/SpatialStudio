package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ShellCanopyNoticeTest {
    private val first = ShellCanopyWorkspace.FIRST
    private val second = ShellCanopyWorkspace.SECOND
    private val third = ShellCanopyWorkspace.THIRD

    @Test fun committedSwitchShowsImmediatelyAndThenExpires() {
        val notice = ShellCanopySwitchNotice()
        assertNull(notice.update(first,0))
        assertNull(notice.update(first,10_000_000))
        assertEquals(ShellCanopyNoticeFrame(second,1f),notice.update(second,100_000_000))
        assertEquals(ShellCanopyNoticeFrame(second,1f),notice.update(second,500_000_000))
        assertEquals(1f,notice.update(second,1_100_000_000)!!.alpha,0f)
        val fading = notice.update(second,1_225_000_000)!!
        assertEquals(.5f,fading.alpha,.001f)
        assertNull(notice.update(second,1_350_000_000))
        assertNull(notice.update(second,4_000_000_000))
    }

    @Test fun quickSwitchesReplaceTheNoticeImmediatelyAndLeavingDiscardsIt() {
        val notice = ShellCanopySwitchNotice()
        assertNull(notice.update(first,0))
        assertEquals(ShellCanopyNoticeFrame(second,1f),notice.update(second,100))
        assertEquals(ShellCanopyNoticeFrame(third,1f),notice.update(third,200))
        assertEquals(ShellCanopyNoticeFrame(second,1f),notice.update(second,400))
        assertNull(notice.update(null,600))
        assertNull(notice.update(first,700))
    }
}
