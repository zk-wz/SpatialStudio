package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.zkwz.spatialstudio.runtime.api.WindowId

class WindowHostPureTest {
    @Test fun macReversesOnlyWheelEvents() {
        assertEquals(1f, MouseWheelMode.WINDOWS.factorFor(PointerAxisSource.WHEEL), 0f)
        assertEquals(-1f, MouseWheelMode.MAC.factorFor(PointerAxisSource.WHEEL), 0f)
        assertEquals(1f, MouseWheelMode.MAC.factorFor(PointerAxisSource.FINGER), 0f)
    }


    @Test
    fun environmentConfirmationUsesDisplayedAndDurableSelection() {
        val startup = WorkspaceEnvironmentState(ready = true, selectedId = "ArtGallery")
        assertFalse(startup.selectionCommitted(null))
        val passthrough = startup.copy(selectedId = null, error = "prepare")
        assertTrue(passthrough.selectionCommitted(null))
        assertFalse(passthrough.copy(pendingId = "ArtGallery").selectionCommitted(null))
        val loading = startup.copy(activeId = "BeachfrontCinema")
        assertFalse(loading.selectionCommitted("BeachfrontCinema"))
        assertTrue(loading.copy(selectedId = "BeachfrontCinema").selectionCommitted("BeachfrontCinema"))
    }

    @Test
    fun entryBackdropCanSettleOnlyAfterActivationHasNoOutstandingSelection() {
        // The presentation effect additionally waits for the matching activation acknowledgement.
        val saved = WorkspaceEnvironmentState(ready = true, selectedId = "ArtGallery")
        val downloading = saved.copy(pendingId = "ArtGallery", stage = "Downloading")
        assertFalse(downloading.settledEntryBackdrop)
        assertFalse(downloading.copy(error = "prepare").settledEntryBackdrop)
        assertFalse(saved.copy(stage = "Saving").settledEntryBackdrop)
        assertFalse(saved.copy(activeId = "ArtGallery").settledEntryBackdrop)
        assertFalse(WorkspaceEnvironmentState().settledEntryBackdrop)
        assertTrue(saved.copy(error = "load").settledEntryBackdrop)
        assertTrue(saved.copy(selectedId = null).settledEntryBackdrop)
    }

    @Test
    fun environmentProgressOnlyRepresentsActualNetworkTransfer() {
        val pending=WorkspaceEnvironmentState(pendingId="ArtGallery",stage="Downloading",bytes=0,total=100)
        assertEquals(0f,pending.downloadFraction)
        assertEquals(.42f,pending.copy(bytes=42).downloadFraction)
        assertNull(pending.copy(stage="Verifying").downloadFraction)
        assertNull(pending.copy(stage="Loading",bytes=100).downloadFraction)
        assertNull(pending.copy(pendingId=null,error="network",stage="Idle").downloadFraction)
    }

    @Test
    fun lateWindowIdentityDoesNotDropTitle() {
        val registry = WindowContainerRegistry()
        val id = WindowId("win-late-app-id")
        registry.onOpenRequested(id, WindowContentSource.LINUX, "linux-window", "window", "main",
            title = "Browser", presentationRevision = 4)

        registry.updateMetadata(id, "chromium-browser", null)

        val mapped = registry.windows.value.getValue(id)
        assertEquals("chromium-browser", mapped.appId)
        assertEquals("Browser", mapped.title)
        assertEquals(4, mapped.presentationRevision)
    }

    @Test
    fun presentationRetirementDoesNotCloseGuestOrRetireNewEndpoint() {
        val registry = WindowContainerRegistry()
        val id = WindowId("win-migration")
        var closes = 0
        registry.onClosed = { closes++ }
        registry.onOpenRequested(id, WindowContentSource.LINUX, "linux-window", "old", "main",
            presentationRevision = 0)
        assertTrue(registry.ownsEndpoint(id, 0, 0))
        assertNull(registry.retirePresentation(id, 0))
        assertEquals("old", registry.retirePresentation(id, 1)?.tag)
        assertEquals(0, closes)
        assertFalse(registry.ownsEndpoint(id, 0, 0))
        registry.onOpenRequested(id, WindowContentSource.LINUX, "linux-window", "new", "main",
            presentationRevision = 2)
        assertNull(registry.retirePresentation(id, 1))
        assertNull(registry.retirePresentation(id, 2))
        assertTrue(registry.ownsEndpoint(id, 0, 2))
        assertFalse(registry.ownsEndpoint(id, 0, 0))
        registry.beginRecovery(id, 0)
        assertFalse(registry.ownsEndpoint(id, 0, 2))
        assertTrue(registry.ownsEndpoint(id, 1, 2))
        registry.onContainerClosed(id)
        assertEquals(1, closes)
    }

    @Test
    fun compactAppCenterKeepsLogicalLayoutAndComparableCanonicalReadingWidth() {
        val app = WindowContainerSpecs.IMMERSIVE_APP_CENTER
        val env = WindowContainerSpecs.IMMERSIVE_MODEL_PLACEMENT
        val launcher = WindowContainerSpecs.LAUNCHER
        val scale = app.contentScale
        assertEquals(587, app.widthDp)
        assertEquals(400, app.heightDp)
        assertEquals(launcher.widthDp.toFloat(), app.widthDp / scale, 1f)
        assertEquals(launcher.heightDp.toFloat(), app.heightDp / scale, 1f)
        assertEquals(780f,
            WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_WIDTH_DP / scale, 1f)
        assertEquals(480f,
            WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_HEIGHT_DP / scale, 1f)
        val appAngularWidth = app.widthDp / scale * ModelWindowPlacement.poseScale(ModelWindowPlacement.DISTANCE_M) /
            ModelWindowPlacement.DISTANCE_M
        val envAngularWidth = env.widthDp * ModelWindowPlacement.poseScale(2.5f) / 2.5f
        // The two logical layouts are deliberately different widths, but use one distance curve.
        assertEquals(1f, appAngularWidth / envAngularWidth, .08f)
        assertEquals(1f, WindowContainerSpecs.immersiveContentScale(env.containerName), 0f)
        assertEquals(scale, WindowContainerSpecs.immersiveContentScale(app.containerName), 0f)
    }

    @Test
    fun hostLogicalDpUsesTheSameLayoutUnitAsUnscaledLinuxPixels() {
        val ppm = ModelWindowPlacement.pixelsPerMeter(com.pico.spatial.core.math.Vector3(.8192f,0f,0f),1024f)
        val desktop = ShellTilingLayout()
        val app = WindowContainerSpecs.IMMERSIVE_APP_CENTER
        val settings = WindowContainerSpecs.IMMERSIVE_SETTINGS
        val env = WindowContainerSpecs.IMMERSIVE_MODEL_PLACEMENT
        for (spec in listOf(app, settings, env)) {
            val density = 2f * spec.contentScale
            val hostPpm = ModelWindowPlacement.layoutPixelsPerMeter(ppm,density)
            assertEquals(480f/ppm, (480f*density)/hostPpm, .00001f)
            // Free and managed use the same physical size for equal logical content.
            val actual = WindowContainerSpecs.fullHostInitialPixels(spec,2f)
            assertEquals(actual.width/density/ppm, actual.width/hostPpm, .00001f)
            val scale = ModelWindowPlacement.poseScale(ModelWindowPlacement.DISTANCE_M)
            assertEquals(1f,scale,0f)
            assertEquals(ModelWindowChrome.WIDTH_M,ModelWindowChrome.WIDTH_M*scale,0f)
            val minimum = if(spec == app) expectedPx(WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_WIDTH_DP,
                WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_HEIGHT_DP,2f) else expectedPx(720,400,2f)
            val fact = desktopFact(WindowId(spec.containerName), actual.width, actual.height,
                minimum.width, minimum.height, 4096, 4096, hostPpm)
            assertTrue(desktop.widthRange(fact) != null)
            assertTrue(desktop.heightRange(fact) != null)
            val canopy=ShellCanopyLayout.member(fact.id,fact)
            assertEquals(kotlin.math.ceil((actual.width.toDouble()/hostPpm)/ShellDesktopDefaults.SNAP_STEP_M),canopy.width,0.0)
        }
        assertEquals(ppm,ModelWindowPlacement.layoutPixelsPerMeter(ppm,null),0f)
        val paper = WindowContainerSpecs.NOTE_PAPER
        val player = WidgetMenuTarget("disc", DeskWidgetKind.AUDIO_VISUALIZER)
        for (density in listOf(2f, 3f)) {
            val raster = noteWindowSizing(paper, density)
            assertEquals(WindowContainerSpecs.fullHostInitialPixels(paper, density), IntSize(raster.width, raster.height))
            assertEquals(maxOf(PICO_PLANAR_MIN_WIDTH, (280 * density).toInt()), raster.minWidth)
            assertEquals((280 * density).toInt(), raster.minHeight)
            assertFalse(raster.isFullyFixed)
            assertTrue(noteWindowSizing(WindowContainerSpecs.NOTE_EDITOR, density).isFullyFixed)
            assertTrue(noteWindowSizing(WindowContainerSpecs.NOTE_LIBRARY, density).isFullyFixed)
            assertTrue(noteWindowSizing(WindowContainerSpecs.WIDGET_TOOLS, density).isFullyFixed)
            // The attached player and its settings share one fixed card, not a magnified paper window.
            val card = noteWindowSizing(player.menuSpec(), density)
            assertTrue(card.isFullyFixed)
            assertEquals(420f, card.width / density, 0f)
            assertEquals(384f, card.height / density, 0f)
            assertEquals(1f, WindowContainerSpecs.fullHostBodyZoom(WindowContainerSpecs.FULL_HOST_BODY_SCALE, card), 0f)
        }
        assertFalse(WindowContentSource.HOST_IMAGE.dpLayout)
        assertFalse(WindowContentSource.HOST_TRANSLATION.dpLayout)
    }

    @Test
    fun fullNativeInitialResolutionIncreasesWithoutChangingSharedOrMinimumSpecs() {
        val app = WindowContainerSpecs.IMMERSIVE_APP_CENTER
        val env = WindowContainerSpecs.IMMERSIVE_MODEL_PLACEMENT
        val settings = WindowContainerSpecs.IMMERSIVE_SETTINGS
        assertEquals(IntSize(2520,1680),WindowContainerSpecs.fullHostInitialPixels(env,2f))
        assertEquals(IntSize(2520,1680),WindowContainerSpecs.fullHostInitialPixels(settings,2f))
        assertEquals(IntSize(1761,1200),WindowContainerSpecs.fullHostInitialPixels(app,2f))
        assertEquals(IntSize(1800,1200),WindowContainerSpecs.fullFileManagerInitialPixels(2f))
        assertEquals(IntSize(2880,1620),WindowContainerSpecs.fullHostInitialPixels(WindowContainerSpecs.MEDIA_PLAYER,2f))
        assertEquals(IntSize(1920,1080),expectedPx(WindowContainerSpecs.MEDIA_PLAYER.widthDp,
            WindowContainerSpecs.MEDIA_PLAYER.heightDp,2f))
        assertEquals(520,WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_WIDTH_DP)
        assertEquals(320,WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_HEIGHT_DP)
        assertEquals(1f,ModelWindowPlacement.poseScale(ModelWindowPlacement.DISTANCE_M),0f)
    }

    @Test
    fun enlargedNativeRasterPreservesTheOriginalLogicalViewportAndMagnifiesEveryDp() {
        val app=WindowContainerSpecs.IMMERSIVE_APP_CENTER
        val settings=WindowContainerSpecs.IMMERSIVE_SETTINGS
        val env=WindowContainerSpecs.IMMERSIVE_MODEL_PLACEMENT
        val player=WindowContainerSpecs.MEDIA_PLAYER
        val file=WindowContainerSpecs.FILE_MANAGER.copy(heightDp=400)
        val ppm=700f
        for(spec in listOf(app,settings,env,player,file)) {
            val oldPixels=expectedPx(spec.widthDp,spec.heightDp,2f)
            val newPixels=WindowContainerSpecs.fullHostInitialPixels(spec,2f)
            val minimum=when(spec) {
                app -> expectedPx(WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_WIDTH_DP,
                    WindowContainerSpecs.IMMERSIVE_APP_CENTER_MIN_HEIGHT_DP,2f)
                settings,env -> expectedPx(720,400,2f)
                else -> expectedPx(120,120,2f)
            }
            val zoom=WindowContainerSpecs.fullHostBodyZoom(WindowContainerSpecs.FULL_HOST_BODY_SCALE,
                LinuxWindowSizing(newPixels.width,newPixels.height,minimum.width,minimum.height))
            assertEquals(1.5f,zoom,0f)
            val baseDensity=2f*spec.contentScale
            val oldLogicalWidth=oldPixels.width/baseDensity
            val oldLogicalHeight=oldPixels.height/baseDensity
            // Rendering can be fitted to the available real raster; its dp layout still cannot reflow
            // merely because first-opening pixels were increased.
            for(fit in listOf(1f,.75f,.5f)) {
                val renderDensity=baseDensity*zoom*fit
                assertEquals(oldLogicalWidth,newPixels.width*fit/renderDensity,.001f)
                assertEquals(oldLogicalHeight,newPixels.height*fit/renderDensity,.001f)
                val geometry=ModelGeometry((newPixels.width*fit).toInt(),(newPixels.height*fit).toInt(),
                    2,newPixels.width/(ppm*baseDensity),newPixels.height/(ppm*baseDensity),
                    hostRenderScale=fit*spec.contentScale*zoom)
                assertEquals(zoom/ppm,geometry.widthM*renderDensity/(newPixels.width*fit),.00001f)
                assertEquals(fit*spec.contentScale*zoom,geometry.hostRenderScale,0f)
            }
        }
    }

    @Test
    fun hostResizeFitsOnlyTheRasterAndKeepsDensityIndependentOfPixelTruncation() {
        val small=ModelGeometry(1800,1200,10,1.2f)
        val large=ModelGeometry(3132,2461,11,2.088f)
        val fitted=large.hostBodyRaster(2560,1440,1.5f)
        assertEquals(IntSize(1832,1440),IntSize(fitted.widthPx,fitted.heightPx))
        assertEquals(1440f/2461f*1.5f,fitted.hostRenderScale,0f)
        assertEquals(large.widthM,fitted.widthM,0f)
        assertEquals(large.heightM,fitted.heightM,0f)
        assertEquals(large.revision,fitted.revision)
        val restored=small.hostBodyRaster(2560,1440,1.5f)
        assertEquals(IntSize(1800,1200),IntSize(restored.widthPx,restored.heightPx))
        assertEquals(1.5f,restored.hostRenderScale,0f)
    }

    @Test
    fun smallerContainerViewportFitsUsingOneBodyZoomAndTheOriginalMinimum() {
        val sizing=LinuxWindowSizing(1200,800,1040,640)
        val zoom=WindowContainerSpecs.fullHostBodyZoom(WindowContainerSpecs.FULL_HOST_BODY_SCALE,sizing)
        assertEquals(1200f/1040f,zoom,.00001f)
        assertTrue(sizing.width/zoom>=sizing.minWidth-.001f)
        assertTrue(sizing.height/zoom>=sizing.minHeight-.001f)
        assertEquals(1f,WindowContainerSpecs.fullHostBodyZoom(1f,sizing),0f)
        assertFalse(WindowContentSource.HOST_GESTURE_DEBUG.ordinaryHostUi)
        assertFalse(WindowContentSource.HOST_IMAGE.ordinaryHostUi)
        assertFalse(WindowContentSource.HOST_TRANSLATION.ordinaryHostUi)
    }

    @Test
    fun nativeManagementWindowsShareOrdinarySideControls() {
        val native=listOf(WindowContentSource.HOST_SETTINGS,WindowContentSource.HOST_MODEL_PLACEMENT,
            WindowContentSource.HOST_APP_CENTER,
            WindowContentSource.HOST_FILES,WindowContentSource.HOST_MEDIA)
        assertTrue(WindowContentSource.LINUX.hasSideControls)
        assertTrue(native.all { it.hasSideControls })
        assertFalse(WindowContentSource.HOST_TRANSLATION.hasSideControls)
        assertFalse(WindowContentSource.HOST_IMAGE.hasSideControls)
        assertFalse(WindowContentSource.HOST_WIDGET_MENU.hasSideControls)
    }

    @Test
    fun notePaperIsIndependentlyManagedWithoutSideControls() {
        val paper = WindowContentSource.HOST_NOTE_PAPER
        val editor = WindowContentSource.HOST_WIDGET_MENU
        assertTrue(paper.ordinaryHostUi)
        assertTrue(paper.independentlyManaged)
        assertFalse(paper.hasSideControls)
        assertFalse(editor.independentlyManaged)
        assertFalse(editor.hasSideControls)
    }

    @Test
    fun ordinaryChromeUsesDistanceOnlyAcrossFreeAndManagedPlacement() {
        for (distance in listOf(1.75f,2.5f,9f)) {
            val scale=ModelWindowPlacement.poseScale(distance)
            assertEquals(DesktopPreferences(distanceM=distance).presentationScale,scale,0f)
            // Reaching the same reading distance by dragging from any ordinary initial depth
            // must not preserve a density-dependent or initial-depth-dependent toolbar scale.
            for (start in listOf(1.75f,2.5f,9f)) {
                val motion=ModelDistanceScale(start,ModelWindowPlacement.poseScale(start))
                assertEquals(scale,motion.factor(distance),.00001f)
                assertEquals(ModelWindowChrome.WIDTH_M*scale,
                    ModelWindowChrome.WIDTH_M*motion.factor(distance),.00001f)
            }
        }
    }

    @Test
    fun expectedPxUsesSpatialDensity() {
        // Device spatial density 2.0 -> 960x540dp == 1920x1080px (G1 fact)
        val px = expectedPx(960, 540, 2.0f)
        assertEquals(1920, px.width)
        assertEquals(1080, px.height)
        // Global wm density 2.5 would give 2400x1350 — proves we must NOT use it
        val pxGlobal = expectedPx(960, 540, 2.5f)
        assertEquals(2400, pxGlobal.width)
        assertEquals(1350, pxGlobal.height)
    }

    @Test
    fun launcherSpecDefaults() {
        val s = WindowContainerSpecs.LAUNCHER
        assertEquals("launcher", s.containerName)
        assertEquals(880, s.widthDp)
        assertEquals(600, s.heightDp)
        assertTrue(s.materialBackground)
    }

    @Test
    fun linuxWindowSpecHasMaterialBackgroundOff() {
        val s = WindowContainerSpecs.LINUX_WINDOW
        assertEquals("linux-window", s.containerName)
        assertEquals(false, s.materialBackground)
    }

    @Test
    fun mediaPlayerSpecUsesDirectSurfaceGeometry() {
        val s = WindowContainerSpecs.MEDIA_PLAYER
        assertEquals("media-player", s.containerName)
        assertEquals(960, s.widthDp)
        assertEquals(540, s.heightDp)
        assertEquals(false, s.materialBackground)
        assertEquals(true, s.captionBarAutoHide)
    }

    @Test
    fun childWindowFrameIsOptionalAndUsesSpatialDensity() {
        assertEquals(24, ChildWindowFrameConfig().edgePx(2.0f))
        assertEquals(0, ChildWindowFrameConfig(0).edgePx(2.0f))
        assertEquals(30, ChildWindowFrameConfig(12).edgePx(2.5f))
    }

    @Test
    fun initialWindowBudgetIncludesFrameAndUsesSpatialDensity() {
        val content = initialLinuxWindowContentLimit(2.0f)
        assertEquals(IntSize(1712, 1152), content)
        val framed = LinuxWindowSizing(content.width, content.height).withTransparentEdge(24)
        assertEquals(1760, framed.container.width)
        assertEquals(1200, framed.container.height)
        assertEquals(IntSize(1760, 1200), initialLinuxWindowContentLimit(2.0f, ChildWindowFrameConfig(0)))
        assertEquals(IntSize(856, 576), initialLinuxWindowContentLimit(1.0f))
    }

    @Test
    fun transparentEdgeAddsToPicoSizeWithoutChangingContentSize() {
        val framed = LinuxWindowSizing(1805, 1017).withTransparentEdge(24)

        assertEquals(1805, framed.content.width)
        assertEquals(1017, framed.content.height)
        assertEquals(1853, framed.container.width)
        assertEquals(1065, framed.container.height)
        assertEquals(24, framed.edgePx)
    }

    @Test
    fun transparentEdgeReservesSpaceAtPicoMaximum() {
        val framed = LinuxWindowSizing(5400, 3600).withTransparentEdge(24)

        assertEquals(5352, framed.content.width)
        assertEquals(3552, framed.content.height)
        assertEquals(PICO_PLANAR_MAX_WIDTH, framed.container.width)
        assertEquals(PICO_PLANAR_MAX_HEIGHT, framed.container.height)
        assertEquals(
            FramedContentSize(IntSize(3400, 829), IntSize(3448, 877), 24),
            framedContentSize(3400, 829, 24),
        )
    }

    @Test
    fun videoSurfaceFitPreservesAspectRatioInExtremeWindows() {
        assertEquals(IntSize(1474, 829), fitVideoSurface(3400, 829, 1920, 1080))
        assertEquals(IntSize(900, 506), fitVideoSurface(900, 1500, 1920, 1080))
        assertEquals(IntSize(608, 1080), fitVideoSurface(1920, 1080, 720, 1280))
    }

    @Test
    fun videoSurfaceFitUsesSafeDefaultsBeforeMetadataArrives() {
        assertEquals(IntSize(1280, 720), fitVideoSurface(1280, 720, 0, 0))
        assertEquals(IntSize.Zero, fitVideoSurface(0, 720, 1920, 1080))
        assertEquals(IntSize(1920, 1080), limitVideoCaptureSize(5400, 3038, 1920, 1080))
        assertEquals(IntSize(608, 1080), limitVideoCaptureSize(2025, 3600, 1920, 1080))
    }

    @Test
    fun videoDecoderBufferChangesOnlyWithValidMediaMetadata() {
        assertNull(nextVideoBufferSize(IntSize.Zero, 0, 0))
        assertEquals(IntSize(1920, 1080), nextVideoBufferSize(IntSize.Zero, 1920, 1080))
        assertNull(nextVideoBufferSize(IntSize(1920, 1080), 1920, 1080))
        assertEquals(IntSize(720, 1280), nextVideoBufferSize(IntSize(1920, 1080), 720, 1280))
    }

    @Test
    fun tagFormatMatchesProtocol() {
        assertEquals("wl-s-abc-win-def", containerTag("s-abc", "win-def"))
    }

    @Test
    fun bundleKeysAreStable() {
        assertEquals("window_id", BUNDLE_KEY_WINDOW_ID)
        assertEquals("parent_id", BUNDLE_KEY_PARENT_ID)
        assertEquals("media_path", BUNDLE_KEY_MEDIA_PATH)
        assertEquals("media_title", BUNDLE_KEY_MEDIA_TITLE)
        assertEquals("transparent_edge_px", BUNDLE_KEY_TRANSPARENT_EDGE_PX)
        assertEquals("content_corner_radius_px", BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX)
        assertEquals("pico_os_extra_data_bundle", EXTRA_DATA_BUNDLE_KEY)
    }

    @Test
    fun mediaWindowFrameRequiresTransparentOuterAndFourRoundedContentCorners() {
        val width = 100
        val height = 80
        val edge = 8
        val radius = 8
        val pixels = IntArray(width * height)
        for (y in edge until height - edge) {
            for (x in edge until width - edge) {
                pixels[y * width + x] = 0xff000000.toInt()
            }
        }
        val cornerOffset = (radius / 8).coerceAtLeast(1)
        listOf(
            edge + cornerOffset to edge + cornerOffset,
            width - 1 - edge - cornerOffset to edge + cornerOffset,
            edge + cornerOffset to height - 1 - edge - cornerOffset,
            width - 1 - edge - cornerOffset to height - 1 - edge - cornerOffset,
        ).forEach { (x, y) -> pixels[y * width + x] = 0 }

        val rounded = analyzeMediaWindowFrameAlpha(
            pixels,
            width,
            height,
            width,
            height,
            edge,
            radius,
        )
        assertTrue(rounded.pass)

        pixels[(edge + cornerOffset) * width + edge + cornerOffset] = 0xff000000.toInt()
        val squareTopLeft = analyzeMediaWindowFrameAlpha(
            pixels,
            width,
            height,
            width,
            height,
            edge,
            radius,
        )
        assertFalse(squareTopLeft.contentCornersTransparent)
        assertFalse(squareTopLeft.pass)
    }

    @Test
    fun registryLifecycleTransitionsAndRemoval() {
        val registry = WindowContainerRegistry()
        val id = WindowId("win-t")

        registry.onOpenRequested(id, WindowContentSource.LINUX, "linux-window", "wl-s-x-win-t", "main", expectedPx(960, 540, 2.0f))
        assertEquals(WindowState.OPENING, registry.windows.value[id]?.state)
        assertEquals("wl-s-x-win-t", registry.windows.value[id]?.tag)

        registry.onContainerOpened(id)
        assertEquals(WindowState.OPEN, registry.windows.value[id]?.state)

        // idempotent
        registry.onContainerOpened(id)
        assertEquals(WindowState.OPEN, registry.windows.value[id]?.state)

        registry.onCloseRequested(id)
        assertEquals(WindowState.CLOSING, registry.windows.value[id]?.state)

        registry.onContainerClosed(id)
        assertNull(registry.windows.value[id])
    }

    @Test
    fun mediaSourceAndTitleSurviveLifecycleAndMetadataUpdates() {
        val registry = WindowContainerRegistry()
        val id = WindowId("media-test")
        registry.onOpenRequested(id, WindowContentSource.HOST_MEDIA, "media-player", "tag", "main", title = "演示")
        registry.onContainerOpened(id)
        registry.updateAppId(id, "same-as-linux")
        registry.updateTitle(id, "新标题")
        registry.updateVisibility(id, 0)
        registry.updateParent(id, "parent")
        registry.onCloseRequested(id)
        registry.onContainerOpened(id) // Late callback must not make closing content actionable again.
        val record = registry.windows.value.getValue(id)
        assertEquals(WindowContentSource.HOST_MEDIA, record.contentSource)
        assertEquals("新标题", record.title)
        assertEquals(WindowState.CLOSING, record.state)
        registry.onContainerClosed(id)
        assertNull(registry.windows.value[id])
    }

    @Test
    fun failedCloseRestoresOnlySurvivingWindowAndPreservesIdentity() {
        val registry = WindowContainerRegistry()
        val id = WindowId("close-failure")
        registry.onOpenRequested(id, WindowContentSource.HOST_MEDIA, "media-player", "tag", "main", title = "演示")
        registry.onContainerOpened(id)
        val before = registry.windows.value.getValue(id)
        registry.onCloseRequested(id)
        registry.onCloseFailed(id, WindowState.OPEN)
        assertEquals(before, registry.windows.value[id])
        registry.onCloseRequested(id)
        registry.onContainerClosed(id)
        registry.onCloseFailed(id, WindowState.OPEN)
        assertNull(registry.windows.value[id])
    }

    @Test
    fun androidKeyCodeAIsNotLinuxCtrl() {
        // KEYCODE_A=29 equals Linux KEY_LEFTCTRL — must map through the table.
        assertEquals(LinuxEvdev.KEY_A, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_A))
        assertEquals(LinuxEvdev.KEY_LEFTCTRL, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_CTRL_LEFT))
        assertEquals(30, LinuxKeycodes.resolve(30, LinuxKeycodes.KEYCODE_A))
        assertEquals(LinuxEvdev.KEY_A, LinuxKeycodes.resolve(0, LinuxKeycodes.KEYCODE_A))
        assertTrue(LinuxKeycodes.isSystemKey(LinuxKeycodes.KEYCODE_BACK))
        assertTrue(LinuxKeycodes.isModifier(LinuxEvdev.KEY_LEFTCTRL))
    }

    @Test
    fun navigationButtonsUseLinuxSideAndExtraInsteadOfLeftClick() {
        assertEquals(LinuxEvdev.BTN_LEFT, linuxPointerButton(AndroidPointerButtons.PRIMARY))
        assertEquals(LinuxEvdev.BTN_SIDE, linuxPointerButton(AndroidPointerButtons.BACK))
        assertEquals(LinuxEvdev.BTN_EXTRA, linuxPointerButton(AndroidPointerButtons.FORWARD))
        assertNull(linuxPointerButton(0x40))
    }

    @Test
    fun onlySynthesizedPointerBackKeyIsAnAlias() {
        assertTrue(isPointerBackKeyAlias(InputDevice.SOURCE_MOUSE, 0))
        assertTrue(isPointerBackKeyAlias(InputDevice.SOURCE_MOUSE_RELATIVE, 0))
        assertTrue(isPointerBackKeyAlias(InputDevice.SOURCE_TOUCHPAD, 0))
        assertFalse(isPointerBackKeyAlias(InputDevice.SOURCE_KEYBOARD, 0))
        assertFalse(isPointerBackKeyAlias(InputDevice.SOURCE_GAMEPAD, 0))
        assertFalse(isPointerBackKeyAlias(InputDevice.SOURCE_MOUSE, LinuxEvdev.KEY_BROWSER_BACK))
        assertEquals(158, LinuxEvdev.KEY_BROWSER_BACK)
    }

    @Test
    fun sameBackKeyCannotWalkAcrossContainerActivities() {
        val coordinator = BackInputCoordinator(correlationWindowMs = 1_000L)

        assertTrue(coordinator.claimKeyDelivery(eventTimeMs = 10_000L, observedAtMs = 20_000L))
        assertFalse(coordinator.claimKeyDelivery(eventTimeMs = 10_000L, observedAtMs = 25_000L))
        assertFalse(coordinator.claimPlatformDelivery(nowMs = 25_135L))
    }

    @Test
    fun newBackKeyIsAcceptedEvenInsidePlatformCorrelationWindow() {
        val coordinator = BackInputCoordinator(correlationWindowMs = 1_000L)

        assertTrue(coordinator.claimKeyDelivery(eventTimeMs = 10_000L, observedAtMs = 20_000L))
        assertTrue(coordinator.claimKeyDelivery(eventTimeMs = 10_050L, observedAtMs = 20_050L))
        assertFalse(coordinator.claimPlatformDelivery(nowMs = 20_120L))
        assertTrue(coordinator.claimPlatformDelivery(nowMs = 21_121L))
    }

    @Test
    fun androidScrollConvertsToWaylandPixels() {
        // Android +up → Wayland +down; fractional events must sum to the same detent.
        val down = androidScrollToWayland(-1f)
        assertEquals(8f, down)
        val up = androidScrollToWayland(1f)
        assertEquals(-8f, up)
        assertEquals(0f, androidScrollToWayland(0f))
    }

    @Test
    fun fractionalWheelEventsConserveTheDetentDistance() {
        val samples = listOf(0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f, 0.1f)
        assertEquals(androidScrollToWayland(1f), samples.sumOf { androidScrollToWayland(it).toDouble() }.toFloat(), 0.001f)
        assertEquals(-0.8f, androidScrollToWayland(0.1f), 0.001f)
        assertEquals(0.8f, androidScrollToWayland(-0.1f), 0.001f)
    }

    @Test
    fun touchpadPixelScrollKeepsContentDirectionAndOffsetInvertsFingerTravel() {
        val delta = decodePointerAxis(
            wheelVertical = 1f,
            wheelHorizontal = 0f,
            gestureVertical = 7.5f,
            gestureHorizontal = -2f,
        )!!
        assertEquals(7.5f, delta.vertical)
        assertEquals(-2f, delta.horizontal)
        assertEquals(PointerAxisSource.FINGER, delta.source)

        val picoOffset = decodePointerAxis(
            wheelVertical = 0f,
            wheelHorizontal = 0f,
            gestureVertical = 0f,
            gestureHorizontal = 0f,
            gestureOffsetVertical = -0.1f,
            gestureOffsetHorizontal = 0.25f,
        )!!
        assertEquals(108f, picoOffset.vertical, 0.01f)
        assertEquals(-480f, picoOffset.horizontal, 0.01f)
        assertEquals(PointerAxisSource.FINGER, picoOffset.source)

        val wheel = decodePointerAxis(-1f, 0f, 0f, 0f)!!
        assertEquals(8f, wheel.vertical)
        assertEquals(PointerAxisSource.WHEEL, wheel.source)
        assertNull(decodePointerAxis(0f, 0f, 0f, 0f))
    }

    @Test
    fun proportionalTouchpadAxisUsesCurrentWindowSize() {
        val delta = decodePointerAxis(
            wheelVertical = 0f,
            wheelHorizontal = 0f,
            gestureVertical = 0f,
            gestureHorizontal = 0f,
            gestureOffsetVertical = -0.1f,
            gestureOffsetHorizontal = 0.25f,
            bufferWidth = 1200f,
            bufferHeight = 900f,
        )!!
        assertEquals(90f, delta.vertical, 0.01f)
        assertEquals(-300f, delta.horizontal, 0.01f)
    }

    @Test
    fun selectionNavigationKeysMapToNativeEvdevCodes() {
        assertEquals(LinuxEvdev.KEY_LEFTSHIFT, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_SHIFT_LEFT))
        assertEquals(LinuxEvdev.KEY_LEFTCTRL, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_CTRL_LEFT))
        assertEquals(LinuxEvdev.KEY_LEFT, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_DPAD_LEFT))
        assertEquals(LinuxEvdev.KEY_RIGHT, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_DPAD_RIGHT))
        assertEquals(LinuxEvdev.KEY_UP, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_DPAD_UP))
        assertEquals(LinuxEvdev.KEY_DOWN, LinuxKeycodes.fromKeyCode(LinuxKeycodes.KEYCODE_DPAD_DOWN))
    }

    @Test
    fun bufferCoordsScaleViewTo1080p() {
        val (x, y) = toBufferCoords(480f, 270f, 960, 540)
        assertEquals(960f, x, 0.1f)
        assertEquals(540f, y, 0.1f)
    }

    @Test
    fun bufferCoordsFollowPerWindowSurfaceSize() {
        val (x, y) = toBufferCoords(400f, 300f, 800, 600, 1200, 900)
        assertEquals(600f, x, 0.1f)
        assertEquals(450f, y, 0.1f)
    }

    @Test
    fun childWindowFrameDerivesSmallerSymmetricContentRadius() {
        val frame = ChildWindowFrameConfig(transparentEdgeDp = 12)
        assertEquals(24, frame.edgePx(2f))
        assertEquals(16, frame.contentCornerRadiusPx(2f))
        assertEquals(0, ChildWindowFrameConfig(0).contentCornerRadiusPx(2f))
        assertEquals(0, ChildWindowFrameConfig(32).contentCornerRadiusPx(2f))
    }

    @Test
    fun windowSizingClampsInitialAndNormalizesUnspecifiedConstraints() {
        val sizing = LinuxWindowSizing(300, 5000).normalized()
        assertEquals(PICO_PLANAR_MIN_WIDTH, sizing.width)
        assertEquals(PICO_PLANAR_MAX_HEIGHT, sizing.height)
        assertEquals(PICO_PLANAR_MIN_WIDTH, sizing.minWidth)
        assertEquals(PICO_PLANAR_MAX_WIDTH, sizing.maxWidth)
    }

    @Test
    fun fixedWindowSizingKeepsEqualBounds() {
        val sizing = LinuxWindowSizing(800, 600, 800, 600, 800, 600).normalized()
        assertTrue(sizing.isFullyFixed)
        assertEquals(800, sizing.width)
        assertEquals(600, sizing.height)
        assertEquals(800, sizing.minWidth)
        assertEquals(800, sizing.maxWidth)
    }

    @Test
    fun fixedRootUsesFixedTemporaryBoundsForOversizedChild() {
        val sizing = LinuxWindowSizing(644, 360, 644, 360, 644, 360).normalized()
        val temporary = sizing.withTransientOverflow(738, 434)

        assertEquals(738, temporary.width)
        assertEquals(434, temporary.height)
        assertEquals(738, temporary.minWidth)
        assertEquals(738, temporary.maxWidth)
        assertEquals(434, temporary.minHeight)
        assertEquals(434, temporary.maxHeight)
    }

    @Test
    fun resizableRootOnlyExtendsOverflowingTransientAxis() {
        val sizing = LinuxWindowSizing(800, 600, 640, 360, 1000, 900).normalized()
        val temporary = sizing.withTransientOverflow(1200, 700)

        assertEquals(640, temporary.minWidth)
        assertEquals(1200, temporary.maxWidth)
        assertEquals(360, temporary.minHeight)
        assertEquals(900, temporary.maxHeight)
    }

    @Test
    fun fixedDecoratedWindowUsesVisibleGeometryAndPicoFloor() {
        val sizing = LinuxWindowSizing(
            width = 634,
            height = 249,
            minWidth = 634,
            minHeight = 249,
            maxWidth = 634,
            maxHeight = 249,
        ).normalized()

        assertEquals(PICO_PLANAR_MIN_WIDTH, sizing.width)
        assertEquals(PICO_PLANAR_MIN_HEIGHT, sizing.height)
        assertEquals(PICO_PLANAR_MIN_WIDTH, sizing.minWidth)
        assertEquals(PICO_PLANAR_MIN_HEIGHT, sizing.minHeight)
        assertEquals(sizing.minWidth, sizing.maxWidth)
        assertEquals(sizing.minHeight, sizing.maxHeight)
        assertTrue(sizing.isFullyFixed)
    }

    @Test
    fun unconstrainedWindowRemainsResizable() {
        val sizing = LinuxWindowSizing(900, 600, 122, 65, 0, 0).normalized()
        assertFalse(sizing.isFullyFixed)
        assertEquals(PICO_PLANAR_MAX_WIDTH, sizing.maxWidth)
        assertEquals(PICO_PLANAR_MAX_HEIGHT, sizing.maxHeight)
    }

    @Test
    fun mouseButtonSynchronizesFinalCoordinateBeforeWaylandGrabEnds() {
        val events = mutableListOf<String>()

        dispatchPointerButtonAt(
            motion = { events += "motion@151,307" },
            button = {
                events += "release"
                true
            },
            frame = { events += "frame" },
        )

        assertEquals(listOf("motion@151,307", "release", "frame"), events)
    }

    @Test
    fun filteredDuplicateButtonStillUpdatesPointerCoordinate() {
        val events = mutableListOf<String>()

        dispatchPointerButtonAt(
            motion = { events += "motion@151,307" },
            button = { false },
            frame = { events += "frame" },
        )

        assertEquals(listOf("motion@151,307"), events)
    }

    @Test
    fun pointerAxisSynchronizesHitTargetBeforeDedicatedScrollFrame() {
        val events = mutableListOf<String>()

        dispatchPointerAxisAt(
            motion = { events += "motion@848,385" },
            axis = { events += "axis@vertical" },
            frame = { events += "frame" },
        )

        assertEquals(listOf("motion@848,385", "frame", "axis@vertical", "frame"), events)
    }

    @Test
    fun imeCursorUsesUtf8ByteOffsets() {
        assertEquals(3, utf8ByteLength("中"))
        assertEquals(5, utf8ByteLength("a中b"))
        assertEquals(4, utf8ByteLength("😀"))
    }

    @Test
    fun registryIgnoresUnknownIds() {
        val registry = WindowContainerRegistry()
        val id = WindowId("win-nope")
        registry.onContainerOpened(id)
        registry.onCloseRequested(id)
        registry.onContainerClosed(id)
        assertTrue(registry.windows.value.isEmpty())
    }
}
