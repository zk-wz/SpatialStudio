package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowResizePolicyTest {
    @Test fun draggingEitherAxisChangesBothDimensions() {
        val bounds = LinuxWindowSizing(1600, 900).normalized()
        val policy = WindowResizePolicy(aspect = IntSize(1600, 900))
        assertEquals(IntSize(1904, 1071), policy.constrain(bounds, 2000, 900, drag = true))
        assertEquals(IntSize(2400, 1350), policy.constrain(bounds, 2400, 1800))
    }

    @Test fun roundedDesktopTargetIsPreservedOnCommit() {
        val bounds = LinuxWindowSizing(1000, 600).normalized()
        val policy = WindowResizePolicy(aspect = IntSize(1000, 599))
        val size = policy.constrain(bounds, 1501, 901)
        assertEquals(size, policy.constrain(bounds, size.width, size.height))
    }

    @Test fun narrowCropKeepsItsProportionAtTheMaximum() {
        val policy = WindowResizePolicy(aspect = IntSize(100, 2000))
        val window = policy.constrain(LinuxWindowSizing(100, 2000).normalized())
        assertEquals(180, window.width)
        assertEquals(3600, window.height)
    }

    @Test fun sharedFrameForSmallImageReservesOnlyTheNormalMargin() {
        val image = IntSize(50, 50)
        val policy = WindowResizePolicy(aspect = image, resolution = WindowRenderResolution.Fixed(image))
        val reference = policy.sharedReference(image, edge = 24)
        val frame = policy.sharedFrame(reference, edge = 24)
        val body = policy.sharedContentRect(frame, reference, edge = 24)
        assertEquals(IntSize(688, 688), frame)
        assertEquals(reference, IntSize(body.width, body.height))
        assertEquals(24, body.left)
        assertEquals(24, body.top)
    }

    @Test fun rasterSizeIsIndependentOfAspectLock() {
        val native = IntSize(1920, 1080)
        val enlarged = IntSize(3840, 2160)
        assertEquals(native, WindowRenderResolution.Fixed(native).pixelsFor(enlarged))
        assertEquals(enlarged, WindowRenderResolution.FollowWindow.pixelsFor(enlarged))
    }

    @Test fun sharedProjectionFillsTheBodyWhenTheFixedSurfaceHasPadding() {
        val available = IntRect(24, 24, 1952, 1138)
        val crop = IntRect(0, 0, 1928, 1114)
        val projection = projectSharedLinuxSurface(IntSize(2151, 1243), crop, available)
        assertEquals(available, projection.content)
        assertEquals(IntRect(24, 24, 2175, 1267), projection.backing)
        assertEquals(crop, projection.crop)
    }

    @Test fun sharedProjectionPreservesThePixelOriginForAnOffsetBody() {
        val available = IntRect(30, 20, 1930, 1090)
        val crop = IntRect(80, 50, 1030, 585)
        val projection = projectSharedLinuxSurface(IntSize(1200, 720), crop, available)
        assertEquals(available, projection.content)
        assertEquals(IntRect(-130, -80, 2270, 1360), projection.backing)
    }
}
