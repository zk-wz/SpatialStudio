package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellPreviewAppearanceTest {
    @Test fun glassMaintainsTheThreeVisualRoles() {
        val style = ShellPreviewAppearance
        val landing = style.sample(.5f, .5f, ShellPreviewFace.LANDING)
        val resize = style.sample(.5f, .5f, ShellPreviewFace.RESIZE)
        val rim = .009f * style.rimWidthScale
        val edge = style.sample(rim, .5f, ShellPreviewFace.LANDING)
        val corner = style.sample(rim, rim, ShellPreviewFace.LANDING)
        assertTrue(landing.alpha in .08f.. .15f)
        assertTrue(resize.alpha in .25f.. .35f)
        assertTrue(style.gridAlpha in .10f.. .15f)
        assertEquals(style.rimAlpha, edge.alpha, .01f)
        assertEquals(style.cornerAlpha, corner.alpha, .01f)
        assertTrue(style.rimWidthScale < .3f)
        assertEquals(.00085, style.gridLineWidth, .00000001)
        assertTrue(style.sample(.015f, .5f, ShellPreviewFace.LANDING).alpha < .3f)
        assertTrue(landing.alpha < style.gridAlpha && style.gridAlpha < edge.alpha && edge.alpha < corner.alpha)
    }
    @Test fun managedResizeHasFillOnlyWhileTheLandingOwnsTheRim() {
        val style = ShellPreviewAppearance
        val managed = style.resizeFace(managed = true)
        val free = style.resizeFace(managed = false)
        assertEquals(ShellPreviewFace.MANAGED_RESIZE, managed)
        assertEquals(ShellPreviewFace.RESIZE, free)
        val edge = .009f * style.rimWidthScale
        // At every horizontal position the managed draft uses exactly the same gradient sample.
        assertEquals(style.sample(.5f, .5f, managed), style.sample(edge, .5f, managed))
        assertEquals(style.sample(.5f, edge, managed), style.sample(edge, edge, managed))
        assertTrue(style.sample(edge, .5f, free).alpha > .8f)
        assertTrue(style.sample(edge, .5f, ShellPreviewFace.LANDING).alpha > .8f)
    }
}
