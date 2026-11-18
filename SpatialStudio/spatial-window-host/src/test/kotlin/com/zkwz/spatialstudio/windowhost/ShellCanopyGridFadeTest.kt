package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellCanopyGridFadeTest {
    @Test fun fadeReachesExactEndpointsWithinItsShortTimeBudget() {
        val fade=ShellCanopyGridFade()
        fade.target(true,1,false)
        assertEquals(0f,fade.sample(1),0f)
        assertEquals(.5f,fade.sample(1+ShellCanopyGridFade.SHOW_NS/2),.00001f)
        assertEquals(1f,fade.sample(1+ShellCanopyGridFade.SHOW_NS),0f)
        val release=1+ShellCanopyGridFade.SHOW_NS
        fade.target(false,release,false)
        assertEquals(.5f,fade.sample(release+ShellCanopyGridFade.HIDE_NS/2),.00001f)
        assertEquals(0f,fade.sample(release+ShellCanopyGridFade.HIDE_NS),0f)
    }
    @Test fun quickRegrabContinuesFromCurrentOpacityAndReducedMotionSettlesImmediately() {
        val fade=ShellCanopyGridFade()
        fade.target(true,1,false)
        fade.sample(1+ShellCanopyGridFade.SHOW_NS)
        val release=1+ShellCanopyGridFade.SHOW_NS
        fade.target(false,release,false)
        val regrab=release+ShellCanopyGridFade.HIDE_NS/2
        val before=fade.sample(regrab)
        fade.target(true,regrab,false)
        assertEquals(before,fade.sample(regrab),0f)
        assertTrue(fade.sample(regrab+20_000_000)>before)
        fade.target(false,regrab+20_000_000,true)
        assertEquals(0f,fade.value,0f)
        fade.target(true,regrab+20_000_000,true)
        assertEquals(1f,fade.value,0f)
        fade.clear()
        assertEquals(0f,fade.value,0f)
    }
}
