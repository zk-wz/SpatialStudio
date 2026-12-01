package com.zkwz.spatialstudio.settings

import com.zkwz.spatialstudio.supervisor.GuestFontSize
import com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode
import com.zkwz.spatialstudio.windowhost.LinuxInputMethod
import com.zkwz.spatialstudio.windowhost.InputMethodSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.test.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SettingsRepositoryTest {
    @Test fun gazeCursorDefaultsOffWithoutOverwritingExplicitPreference() {
        assertFalse(AppPreferences().immersiveGazeCursorEnabled)
        assertFalse(SettingsCodec.decode(null).values.immersiveGazeCursorEnabled)
        assertFalse(SettingsCodec.decode("""{"schemaVersion":1}""").values.immersiveGazeCursorEnabled)
        assertFalse(SettingsCodec.decode("""{"schemaVersion":1,"shell.gazeCursorEnabled":false}""").values.immersiveGazeCursorEnabled)
        assertTrue(SettingsCodec.decode("""{"schemaVersion":1,"shell.gazeCursorEnabled":true}""").values.immersiveGazeCursorEnabled)
        assertFalse(com.zkwz.spatialstudio.windowhost.NavigationQuickState().gazeCursorEnabled)
    }

    @Test fun quickNavigationSelectionPersistsOrderAndDoesNotChangeSettings() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"shell.keyboardEntryVisible":true,"future":17}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val space = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.SPACE_MANAGEMENT
        val input = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.INPUT_SETTINGS
        val gaze = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.GAZE_CURSOR
        val pin = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.KEEP_OPEN
        assertEquals(listOf(space, input, pin), repo.preferences().navigationQuickActions)
        assertTrue(repo.setNavigationQuickAction(space, false).await())
        assertTrue(repo.setNavigationQuickAction(gaze, true).await())
        assertTrue(repo.setNavigationQuickAction(space, true).await())
        assertTrue(repo.setNavigationQuickAction(gaze, true).await())
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(listOf(input, pin, gaze, space), reopened.preferences().navigationQuickActions)
        assertTrue(reopened.preferences().immersiveKeyboardEntryVisible)
        for (action in listOf(input, pin, gaze, space)) assertTrue(reopened.setNavigationQuickAction(action, false).await())
        assertTrue(SettingsCodec.decode(storage.text).values.navigationQuickActions.isEmpty())
        assertEquals(17,JSONObject(storage.text!!).getInt("future"))
    }

    @Test fun formerPermanentPinMigratesOnceAndCanBeRemoved() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"shell.navigationQuickActions":["input-settings","display-controls"]}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val pin = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.KEEP_OPEN
        assertEquals(listOf("input-settings", "gaze-cursor", "keep-open"),
            repo.preferences().navigationQuickActions.map { it.wireValue })
        assertTrue(repo.setNavigationQuickAction(pin, false).await())
        assertEquals(listOf("input-settings", "gaze-cursor"),
            SettingsCodec.decode(storage.text).values.navigationQuickActions.map { it.wireValue })
    }

    @Test fun retiredDisplayAndGestureShortcutsMigrateWithoutRetainingWindowBarPreference() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"shell.navigationQuickActionsRevision":2,"shell.navigationQuickActions":["gesture-navigation","display-controls","input-settings","gaze-cursor"],"shell.freeChromeAlwaysVisible":true,"shell.gazeCursorEnabled":false,"future":17}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val gaze = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.GAZE_CURSOR
        val input = com.zkwz.spatialstudio.windowhost.NavigationQuickAction.INPUT_SETTINGS
        assertEquals(listOf(gaze, input), repo.preferences().navigationQuickActions)
        assertFalse(repo.preferences().immersiveGazeCursorEnabled)
        assertTrue(repo.saveImmersiveGazeCursorEnabled(true).await())
        val document = JSONObject(storage.text!!)
        assertFalse(document.has("shell.freeChromeAlwaysVisible"))
        assertEquals(17, document.getInt("future"))
        val reopened = SettingsCodec.decode(storage.text).values
        assertEquals(listOf(gaze, input), reopened.navigationQuickActions)
        assertTrue(reopened.immersiveGazeCursorEnabled)
    }

    @Test fun immersiveKeyboardEntryPersistsWithoutChangingSharedModeOrRequestingSystemIme() = runTest {
        val storage=MemoryStorage("""{"schemaVersion":1,"linux.keyboardMode":"full","linux.inputMethod":"english","future":17}""")
        var checks=0
        val repo=SettingsRepository(storage,this,StandardTestDispatcher(testScheduler),canRequestFullKeyboard={checks++;false})
        assertTrue(repo.preferences().immersiveKeyboardEntryVisible)
        assertTrue(repo.saveImmersiveKeyboardEntryVisible(false).await())
        val reopened=SettingsRepository(storage,this,StandardTestDispatcher(testScheduler))
        assertFalse(reopened.preferences().immersiveKeyboardEntryVisible)
        assertEquals(LinuxKeyboardMode.FULL,reopened.preferences().linuxKeyboardMode)
        assertEquals(LinuxInputMethod.ENGLISH,reopened.preferences().linuxInputMethod)
        assertEquals(17,JSONObject(storage.text!!).getInt("future"))
        assertTrue(reopened.saveImmersiveKeyboardEntryVisible(true).await())
        assertTrue(SettingsCodec.decode(storage.text).values.immersiveKeyboardEntryVisible)
        assertEquals(0,checks)
    }

    @Test fun immersiveKeyboardEntryInheritsLegacyVisibilityOnlyUntilExplicitlySaved() {
        for(mode in LinuxKeyboardMode.entries) {
            val legacy="""{"schemaVersion":1,"linux.keyboardMode":"${mode.wireValue}"}"""
            assertEquals(mode.showsShortcut,SettingsCodec.decode(legacy).values.immersiveKeyboardEntryVisible)
            val stored=JSONObject(legacy).put("shell.keyboardEntryVisible",!mode.showsShortcut)
            assertEquals(!mode.showsShortcut,SettingsCodec.decode(stored.toString()).values.immersiveKeyboardEntryVisible)
        }
    }

    @Test fun fileBrowserChoicesSurviveReopenAndPreserveUnknownFields() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"future":17}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.saveFileBrowserHidden(true).await())
        assertTrue(repo.editFileQuickAccess("/home/spatialdesktop/Documents", true).await())
        assertTrue(repo.editFileQuickAccess("/mnt/shared/Download", true).await())
        assertTrue(repo.editFileQuickAccess("/home/spatialdesktop/Documents", true).await())
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(reopened.preferences().fileBrowser.showHidden)
        assertEquals(listOf("/home/spatialdesktop/Documents", "/mnt/shared/Download"), reopened.preferences().fileBrowser.quickAccess)
        assertTrue(reopened.editFileQuickAccess("/home/spatialdesktop/Documents", false).await())
        assertEquals(listOf("/mnt/shared/Download"), reopened.preferences().fileBrowser.quickAccess)
        assertEquals(17, JSONObject(storage.text!!).getInt("future"))
        storage.failWrite = true
        assertFalse(reopened.saveFileBrowserHidden(false).await())
        assertTrue(reopened.preferences().fileBrowser.showHidden)
        assertFalse(reopened.editFileQuickAccess("../untrusted", true).await())
        assertFalse(reopened.editFileQuickAccess("/home/../untrusted", true).await())
    }

    @Test fun applicationScrollModesPersistIndependentlyAndHonorTheRememberSwitch() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"future":17}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.saveApplicationDragScrollMode("org.example.app", true).await())
        assertTrue(repo.saveWindowDragScrollDefaultEnabled(true).await())
        assertTrue(repo.saveWindowDragScrollRememberApplications(true).await())
        assertTrue(repo.saveApplicationDragScrollMode("org.example.app", false).await())
        assertTrue(repo.saveApplicationDragScrollMode("org.example.other", true).await())
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences()
        assertFalse(reopened.dragScroll.initialMode("org.example.app"))
        assertTrue(reopened.dragScroll.initialMode("org.example.other"))
        assertTrue(reopened.dragScroll.initialMode("org.example.fresh"))
        assertEquals(17, JSONObject(storage.text!!).getInt("future"))
        assertTrue(repo.saveWindowDragScrollRememberApplications(false).await())
        assertFalse(repo.saveApplicationDragScrollMode("org.example.other", false).await())
        assertTrue(repo.preferences().windowDragScrollApplicationModes.getValue("org.example.other"))
        assertTrue(repo.forgetApplicationDragScrollMode("org.example.other").await())
        assertFalse("org.example.other" in repo.preferences().windowDragScrollApplicationModes)
        assertTrue("org.example.app" in repo.preferences().windowDragScrollApplicationModes)
    }

    @Test fun rapidModeChangesCannotPersistAnOlderChoiceAndFailedWritesKeepPreviousRecords() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.saveWindowDragScrollRememberApplications(true).await())
        val first = repo.saveApplicationDragScrollMode("org.example.app", true)
        val last = repo.saveApplicationDragScrollMode("org.example.app", false)
        first.await(); last.await()
        assertFalse(repo.preferences().windowDragScrollApplicationModes.getValue("org.example.app"))
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.saveApplicationDragScrollMode("org.example.app", true).await())
        assertEquals(before, storage.text)
        assertFalse(repo.preferences().windowDragScrollApplicationModes.getValue("org.example.app"))
        assertFalse(repo.saveApplicationDragScrollMode("../file", true).await())
    }

    @Test fun dragScrollProvisionDefaultsOnAndModeDefaultsOffWithoutChangingOtherSettings() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"future":17}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val before = repo.preferences()
        assertTrue(before.windowDragScroll)
        assertFalse(before.windowDragScrollDefaultEnabled)
        assertFalse(before.windowDragScrollRememberApplications)
        assertEquals(0, storage.writes)
        assertTrue(repo.saveWindowDragScroll(true).await())
        assertEquals(before.copy(windowDragScroll = true), repo.preferences())
        assertEquals(17, JSONObject(storage.text!!).getInt("future"))
        assertTrue(SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences().windowDragScroll)
        assertTrue(repo.saveWindowDragScroll(false).await())
        repo.reload()
        assertFalse(repo.preferences().windowDragScroll)
        for (value in listOf("\"true\"", "1", "null", "[]")) {
            assertTrue(SettingsCodec.decode("""{"schemaVersion":1,"window.dragScroll":$value}""").values.windowDragScroll)
        }
    }

    @Test fun dragScrollWriteFailureAndOverlappingSavesDoNotPublishAnUnsavedValue() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        repo.preferences()
        val pending = repo.saveWindowDragScroll(true)
        assertFalse(repo.saveWindowDragScroll(false).await())
        assertTrue(pending.await())
        val saved = storage.text
        storage.failWrite = true
        assertFalse(repo.saveWindowDragScroll(false).await())
        assertTrue(repo.preferences().windowDragScroll)
        assertEquals(saved, storage.text)
        assertFalse(repo.dragScrollSaving.value)
    }

    @Test fun screenshotsDefaultOnAndClearedBindingsSurviveReload() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(com.zkwz.spatialstudio.windowhost.ScreenshotPreferences(), repo.preferences().screenshot)
        assertTrue(repo.saveScreenshotShortcut(com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction.CAPTURE, null).await())
        repo.reload()
        assertNull(repo.preferences().screenshot.capture)
        assertTrue(repo.saveScreenshotEnabled(false).await())
        assertTrue(repo.resetScreenshotShortcuts().await())
        repo.reload()
        assertEquals(com.zkwz.spatialstudio.windowhost.ScreenshotPreferences(enabled = false), repo.preferences().screenshot)
    }
    @Test fun shortcutConflictsAndWriteFailuresPreserveBindingsAndUnknownFields() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"future":17}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.saveScreenshotShortcut(com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction.CAPTURE, com.zkwz.spatialstudio.windowhost.KeyboardShortcut(133)).await())
        assertEquals(0, storage.writes)
        assertTrue(repo.saveScreenshotShortcut(com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction.CAPTURE, com.zkwz.spatialstudio.windowhost.KeyboardShortcut(29, 6)).await())
        assertEquals(17, JSONObject(storage.text!!).getInt("future"))
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.resetScreenshotShortcuts().await())
        assertEquals(before,storage.text)
        repo.reload()
        assertEquals(com.zkwz.spatialstudio.windowhost.KeyboardShortcut(29,6),repo.preferences().screenshot.capture)
    }

    @Test fun defaultLockIsSeparatePersistentAndDoesNotEnableProtection() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.preferences().windowHandProtectionDefaultLocked)
        assertTrue(repo.saveWindowHandProtectionDefaultLocked(true).await())
        assertFalse(repo.preferences().windowHandProtection)
        assertTrue(repo.preferences().windowHandProtectionDefaultLocked)
        assertTrue(repo.saveWindowHandProtection(true).await())
        assertTrue(repo.saveWindowHandProtection(false).await())
        repo.reload()
        assertTrue(repo.preferences().windowHandProtectionDefaultLocked)
        storage.failWrite = true
        assertFalse(repo.saveWindowHandProtectionDefaultLocked(false).await())
        assertTrue(repo.preferences().windowHandProtectionDefaultLocked)
    }

    @Test fun handProtectionIsOptInIndependentAndSurvivesReload() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.preferences().windowHandProtection)
        assertTrue(repo.saveWindowHandProtection(true).await())
        assertTrue(JSONObject(storage.text!!).getBoolean("window.handProtection"))
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.STANDARD).await())
        assertTrue(repo.preferences().windowHandProtection)
        repo.reload()
        assertTrue(repo.preferences().windowHandProtection)
        storage.failWrite = true
        val before = storage.text
        assertFalse(repo.saveWindowHandProtection(false).await())
        assertTrue(repo.preferences().windowHandProtection)
        assertEquals(before, storage.text)
        assertFalse(SettingsCodec.decode("""{"schemaVersion":1,"window.handProtection":"true"}""").values.windowHandProtection)
    }

    @Test fun successfulSettingsStayQuietAndOnlyActualFontChangesEmitTransientNotice() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        repo.preferences()
        var notices = 0
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { repo.fontSizeChanges.collect { notices++ } }
        assertTrue(repo.setLinuxFontSize(GuestFontSize.MEDIUM))
        assertEquals(0, notices)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        assertEquals(1, notices)
        assertNull(repo.snapshot.value.message)
        assertTrue(repo.saveLinuxTouchpadScrollPercent(110).await())
        assertTrue(repo.saveDisplayLanguage(DisplayLanguage.ENGLISH).await())
        assertEquals(1, notices)
        assertNull(repo.snapshot.value.message)
        storage.failWrite = true
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(1, notices)
        assertNotNull(repo.snapshot.value.message)
        storage.failWrite = false
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(2, notices)
        assertNull(repo.snapshot.value.message)
        repo.reload()
        assertEquals(2, notices)
        assertTrue(repo.fontSizeChanges.replayCache.isEmpty())
    }

    @Test fun standardKeyboardLoadsOnlySystemInputWithoutRewritingOldPreferences() = runTest {
        for (method in listOf("builtin", "english")) {
            val storage = MemoryStorage("""{"schemaVersion":1,"linux.keyboardMode":"standard","linux.inputMethod":"$method","linux.builtinInputMethod":"fcitx5:rime"}""")
            val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
            assertEquals(LinuxInputMethod.SYSTEM, repo.preferences().linuxInputMethod)
            assertEquals("fcitx5:rime", repo.preferences().linuxBuiltinInputMethod)
            assertEquals(0, storage.writes)
        }
        assertEquals(LinuxInputMethod.SYSTEM, SettingsCodec.decode("""{"schemaVersion":1,"linux.softKeyboardOnClick":true,"linux.inputMethod":"builtin"}""").values.linuxInputMethod)
    }

    @Test fun standardKeyboardSwitchIsAtomicAndOtherMethodsCannotBeSelected() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.BUILTIN, "fcitx5:rime").await())
        val writes = storage.writes
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.STANDARD).await())
        assertEquals(writes + 1, storage.writes)
        assertEquals("system", JSONObject(storage.text!!).getString("linux.inputMethod"))
        assertEquals(LinuxInputMethod.SYSTEM, repo.preferences().linuxInputMethod)
        assertEquals("fcitx5:rime", repo.preferences().linuxBuiltinInputMethod)
        val before = storage.text
        assertFalse(repo.saveLinuxInputMethod(LinuxInputMethod.BUILTIN).await())
        assertFalse(repo.saveLinuxInputMethod(LinuxInputMethod.ENGLISH).await())
        assertEquals(before, storage.text)
        assertEquals(writes + 1, storage.writes)
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.HIDDEN).await())
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.BUILTIN).await())
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.ENGLISH).await())
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.SYSTEM).await())
    }

    @Test fun failedStandardKeyboardSavePreservesThePreviousKeyboardAndInputMethod() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.BUILTIN).await())
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.STANDARD).await())
        assertEquals(before, storage.text)
        assertEquals(LinuxKeyboardMode.HIDDEN, repo.preferences().linuxKeyboardMode)
        assertEquals(LinuxInputMethod.BUILTIN, repo.preferences().linuxInputMethod)
    }

    @Test fun inputMethodDefaultsToSystemAndLegacyFullKeyboardUsesBuiltin() {
        assertEquals(LinuxInputMethod.SYSTEM, SettingsCodec.decode(null).values.linuxInputMethod)
        assertEquals(LinuxInputMethod.SYSTEM, SettingsCodec.decode("""{"schemaVersion":1}""").values.linuxInputMethod)
        assertEquals(LinuxInputMethod.BUILTIN, SettingsCodec.decode("""{"schemaVersion":1,"linux.keyboardMode":"full"}""").values.linuxInputMethod)
        assertEquals(LinuxInputMethod.BUILTIN, SettingsCodec.decode("""{"schemaVersion":1,"linux.keyboardMode":"full","linux.inputMethod":"system"}""").values.linuxInputMethod)
        assertEquals(LinuxInputMethod.ENGLISH, SettingsCodec.decode("""{"schemaVersion":1,"linux.keyboardMode":"full","linux.inputMethod":"english"}""").values.linuxInputMethod)
    }

    @Test fun fullKeyboardAndBuiltinSelectionAreOneAtomicWrite() = runTest {
        val storage=MemoryStorage();val repo=SettingsRepository(storage,this,StandardTestDispatcher(testScheduler),canRequestFullKeyboard={true})
        assertEquals(LinuxInputMethod.SYSTEM,repo.preferences().linuxInputMethod)
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.FULL).await())
        assertEquals(LinuxInputMethod.BUILTIN,repo.preferences().linuxInputMethod)
        assertEquals(1,storage.writes)
        val before=storage.text
        assertFalse(repo.saveLinuxInputMethod(LinuxInputMethod.SYSTEM).await());assertEquals(before,storage.text)
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.ENGLISH).await())
        assertEquals(LinuxInputMethod.ENGLISH,SettingsCodec.decode(storage.text).values.linuxInputMethod)
    }

    @Test fun builtinKeyboardPersistsWithoutRequiringThePicoPcProtocol() = runTest {
        var picoChecks=0
        val storage=MemoryStorage();val repo=SettingsRepository(storage,this,StandardTestDispatcher(testScheduler),canRequestFullKeyboard={picoChecks++;false})
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.BUILTIN).await())
        assertEquals(0,picoChecks)
        val saved=SettingsCodec.decode(storage.text).values
        assertEquals(LinuxKeyboardMode.BUILTIN,saved.linuxKeyboardMode)
        assertEquals(LinuxInputMethod.BUILTIN,saved.linuxInputMethod)
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.ENGLISH).await())
        val english=storage.text
        assertFalse(repo.saveLinuxInputMethod(LinuxInputMethod.SYSTEM).await())
        assertEquals(english,storage.text)
        val loaded=SettingsCodec.decode(english).values
        assertEquals(LinuxKeyboardMode.BUILTIN,loaded.linuxKeyboardMode)
        assertEquals(LinuxInputMethod.ENGLISH,loaded.linuxInputMethod)
    }

    @Test fun failedKeyboardCheckDoesNotSwitchTheInputMethod() = runTest {
        val storage=MemoryStorage();val repo=SettingsRepository(storage,this,StandardTestDispatcher(testScheduler),canRequestFullKeyboard={false})
        assertFalse(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.FULL).await())
        assertEquals(LinuxInputMethod.SYSTEM,repo.preferences().linuxInputMethod);assertEquals(0,storage.writes)
    }

    @Test fun builtinIdentitiesAndCandidateSizeRoundTripWithoutWritingInvalidValues() = runTest {
        val storage=MemoryStorage();val repo=SettingsRepository(storage,this,StandardTestDispatcher(testScheduler))
        assertTrue(repo.saveLinuxInputMethod(LinuxInputMethod.BUILTIN,"fcitx5:rime").await())
        assertTrue(repo.saveLinuxInputMethodScalePercent(140).await())
        val loaded=SettingsCodec.decode(storage.text).values
        assertEquals("fcitx5:rime",loaded.linuxBuiltinInputMethod);assertEquals(140,loaded.linuxInputMethodScalePercent)
        val before=storage.text
        assertFalse(repo.saveLinuxInputMethod(LinuxInputMethod.BUILTIN,"../outside").await())
        assertFalse(repo.saveLinuxInputMethodScalePercent(145).await());assertEquals(before,storage.text)
        storage.failWrite=true;assertFalse(repo.saveLinuxInputMethodScalePercent(180).await())
        assertEquals(140,repo.preferences().linuxInputMethodScalePercent)
        assertEquals(InputMethodSettings.DEFAULT_SCALE,SettingsCodec.decode("""{"schemaVersion":1,"linux.inputMethodScalePercent":999}""").values.linuxInputMethodScalePercent)
    }

    @Test fun fullKeyboardIsCheckedBeforeAnyPreferenceIsChanged() = runTest {
        val storage = MemoryStorage()
        val gate = CompletableDeferred<Boolean>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), canRequestFullKeyboard = { gate.await() })
        assertTrue(repo.saveLinuxSoftKeyboardOnClick(true).await())
        val before = storage.text
        val switching = repo.saveLinuxKeyboardMode(LinuxKeyboardMode.FULL)
        runCurrent()
        assertTrue(repo.keyboardSaving.value)
        assertEquals(LinuxKeyboardMode.STANDARD, repo.snapshot.value.values.linuxKeyboardMode)
        assertEquals(before, storage.text)
        assertFalse(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.HIDDEN).await())
        gate.complete(false)
        assertFalse(switching.await())
        assertEquals(before, storage.text)
        assertEquals(LinuxKeyboardMode.STANDARD, repo.snapshot.value.values.linuxKeyboardMode)
        assertTrue(repo.keyboardUnsupported.value)
        assertFalse(repo.keyboardSaving.value)
        repo.dismissKeyboardUnsupported()
        assertFalse(repo.keyboardUnsupported.value)
    }

    @Test fun fullKeyboardPersistsOnlyAfterSuccessfulCheckAndWrite() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"future":{"keep":true}}""")
        var checks = 0
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), canRequestFullKeyboard = { checks++; true })
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.FULL).await())
        assertEquals(1, checks)
        assertEquals(LinuxKeyboardMode.FULL, SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences().linuxKeyboardMode)
        assertTrue(JSONObject(storage.text!!).getJSONObject("future").getBoolean("keep"))
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.HIDDEN).await())
        storage.failWrite = true
        assertFalse(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.FULL).await())
        assertEquals(LinuxKeyboardMode.HIDDEN, repo.snapshot.value.values.linuxKeyboardMode)
        assertEquals(LinuxKeyboardMode.HIDDEN, SettingsCodec.decode(storage.text).values.linuxKeyboardMode)
        assertFalse(repo.keyboardUnsupported.value)
        assertEquals(2, checks)
    }

    @Test fun failedOrMissingProtocolCannotBeSelectedAndOrdinaryModesDoNotProbe() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), canRequestFullKeyboard = { error("unavailable") })
        assertFalse(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.FULL).await())
        assertEquals(0, storage.writes)
        assertTrue(repo.keyboardUnsupported.value)
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.STANDARD).await())
        assertFalse(repo.keyboardUnsupported.value)
        assertTrue(repo.saveLinuxKeyboardMode(LinuxKeyboardMode.HIDDEN).await())
    }

    @Test fun legacyKeyboardChoicesMigrateAndInvalidNewModeFailsClosed() {
        assertEquals(LinuxKeyboardMode.STANDARD, SettingsCodec.decode("""{"schemaVersion":1,"linux.softKeyboardOnClick":true}""").values.linuxKeyboardMode)
        for (value in listOf("null", "true", "26", "\"unknown\"")) {
            assertEquals(LinuxKeyboardMode.HIDDEN, SettingsCodec.decode("""{"schemaVersion":1,"linux.softKeyboardOnClick":true,"linux.keyboardMode":$value}""").values.linuxKeyboardMode)
        }
        assertEquals(LinuxKeyboardMode.FULL, SettingsCodec.decode("""{"schemaVersion":1,"linux.keyboardMode":"full"}""").values.linuxKeyboardMode)
    }

    @Test fun touchpadSpeedDefaultsAndRejectsInvalidStoredTypesAndRanges() {
        for (stored in listOf("null", "true", "\"70\"", "70.5", "0", "9", "75", "210", "999999999999")) {
            assertEquals(100, SettingsCodec.decode("""{"schemaVersion":1,"linux.touchpadScrollPercent":$stored}""").values.linuxTouchpadScrollPercent)
        }
        for (percent in listOf(10, 70, 100, 200)) {
            assertEquals(percent, SettingsCodec.decode("""{"schemaVersion":1,"linux.touchpadScrollPercent":$percent}""").values.linuxTouchpadScrollPercent)
        }
    }

    @Test fun touchpadSpeedSerializesWithOtherPreferencesAndSurvivesReopen() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"future":{"keep":true},"app.language":"en"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val save = repo.saveLinuxTouchpadScrollPercent(70)
        assertTrue(repo.touchpadSaving.value)
        assertFalse(repo.saveLinuxTouchpadScrollPercent(60).await())
        val keyboard = repo.saveLinuxSoftKeyboardOnClick(true)
        assertTrue(save.await()); assertTrue(keyboard.await())
        assertFalse(repo.touchpadSaving.value)
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences()
        assertEquals(70, reopened.linuxTouchpadScrollPercent)
        assertTrue(reopened.linuxSoftKeyboardOnClick)
        assertEquals(DisplayLanguage.ENGLISH, reopened.displayLanguage)
        assertTrue(JSONObject(storage.text!!).getJSONObject("future").getBoolean("keep"))
    }

    @Test fun failedOrInvalidTouchpadSaveDoesNotChangePublishedOrDurableValue() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.saveLinuxTouchpadScrollPercent(70).await())
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.saveLinuxTouchpadScrollPercent(60).await())
        assertEquals(70, repo.snapshot.value.values.linuxTouchpadScrollPercent)
        for (percent in listOf(0, 75, 210)) assertFalse(repo.saveLinuxTouchpadScrollPercent(percent).await())
        assertEquals(before, storage.text)
        assertFalse(repo.touchpadSaving.value)
        storage.failWrite = false
        assertTrue(repo.saveLinuxTouchpadScrollPercent(100).await())
        assertEquals(100, SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences().linuxTouchpadScrollPercent)
    }

    @Test fun keyboardPreferenceDefaultsSafelyAndPersistsWithOtherSettings() = runTest {
        for (stored in listOf("", ",\"linux.softKeyboardOnClick\":\"false\"", ",\"linux.softKeyboardOnClick\":0")) {
            assertFalse(SettingsCodec.decode("{\"schemaVersion\":1$stored}").values.linuxSoftKeyboardOnClick)
        }
        assertTrue(SettingsCodec.decode("""{"schemaVersion":1,"linux.softKeyboardOnClick":true}""").values.linuxSoftKeyboardOnClick)
        val storage = MemoryStorage("""{"schemaVersion":1,"future":{"keep":true},"app.language":"en"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val save = repo.saveLinuxSoftKeyboardOnClick(false)
        assertTrue(repo.keyboardSaving.value)
        assertFalse(repo.saveLinuxSoftKeyboardOnClick(true).await())
        assertTrue(save.await())
        assertFalse(repo.keyboardSaving.value)
        assertFalse(repo.preferences().linuxSoftKeyboardOnClick)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(reopened.preferences().linuxSoftKeyboardOnClick)
        assertEquals(DisplayLanguage.ENGLISH, reopened.preferences().displayLanguage)
        assertTrue(JSONObject(storage.text!!).getJSONObject("future").getBoolean("keep"))
        storage.failWrite = true
        assertFalse(repo.saveLinuxSoftKeyboardOnClick(true).await())
        assertFalse(repo.snapshot.value.values.linuxSoftKeyboardOnClick)
        assertFalse(SettingsCodec.decode(storage.text).values.linuxSoftKeyboardOnClick)
    }
    @Test fun legacy150PercentMediumBecomesLargeButNewMediumRemains125() {
        val old = """{"schemaVersion":1,"home.startPage":"INSTALLED","store.defaultCategory":"ALL","linux.fontSize":"MEDIUM"}"""
        assertEquals(GuestFontSize.LARGE, SettingsCodec.decode(old).values.linuxFontSize)
        val saved = SettingsCodec.encode(AppPreferences(linuxFontSize = GuestFontSize.MEDIUM), JSONObject(old))
        assertEquals(GuestFontSize.MEDIUM, SettingsCodec.decode(saved).values.linuxFontSize)
        assertEquals(2, JSONObject(saved).getInt("linux.uiScaleRevision"))
    }
    @Test fun restartWaitsForQueuedFontSaveAndRefusesFailedSave() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        runCurrent()
        val save = repo.saveLinuxFontSize(GuestFontSize.MEDIUM)
        assertTrue(repo.fontSaving.value)
        assertFalse(repo.saveLinuxFontSize(GuestFontSize.LARGE).await())
        val restartReady = backgroundScope.async { repo.awaitFontSave() }
        runCurrent()
        assertTrue(save.await())
        assertTrue(restartReady.await())
        assertEquals(125, repo.preferences().linuxFontSize.percent)
        storage.failWrite = true
        assertFalse(repo.saveLinuxFontSize(GuestFontSize.LARGE).await())
        assertFalse(repo.awaitFontSave())
        assertEquals(GuestFontSize.MEDIUM, repo.preferences().linuxFontSize)
    }
    @Test fun removedExtraLargeMapsToLargeWithoutOverwritingUntilSave() = runTest {
        val original = """{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","linux.fontSize":"EXTRA_LARGE","future":{"keep":true}}"""
        val storage = MemoryStorage(original)
        val issues = mutableListOf<String>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), issues::add)
        assertEquals(AppPreferences(GuestFontSize.LARGE), repo.preferences())
        assertNull(repo.snapshot.value.message)
        assertTrue(issues.isEmpty())
        assertEquals(original, storage.text)
        assertEquals(0, storage.writes)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        val saved = JSONObject(storage.text!!)
        assertEquals("LARGE", saved.getString("linux.fontSize"))
        assertFalse(saved.has("store.defaultCategory"))
        assertTrue(saved.getJSONObject("future").getBoolean("keep"))
        assertEquals(GuestFontSize.LARGE, SettingsRepository(storage, this, StandardTestDispatcher(testScheduler)).preferences().linuxFontSize)
    }
    @Test fun savedSettingsDefaultToMediumAndAllSizesSurviveReopen() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","future":true}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(GuestFontSize.MEDIUM, repo.preferences().linuxFontSize)
        assertNull(repo.snapshot.value.message)
        for (size in GuestFontSize.entries) {
            assertTrue(repo.setLinuxFontSize(size))
            val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
            assertEquals(AppPreferences(size), reopened.preferences())
            assertTrue(JSONObject(storage.text!!).getBoolean("future"))
        }
    }

    @Test fun invalidFontFallsBackIndependentlyAndWriteFailureDoesNotPublishSize() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","linux.fontSize":"UNKNOWN"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertEquals(AppPreferences(GuestFontSize.MEDIUM), repo.preferences())
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(before, storage.text)
        assertEquals(GuestFontSize.MEDIUM, repo.snapshot.value.values.linuxFontSize)
        storage.failWrite = false
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(GuestFontSize.LARGE, SettingsCodec.decode(storage.text).values.linuxFontSize)
    }

    @Test fun translationPreferencesRoundTripAndRejectScreenshotConflicts() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val selection = com.zkwz.spatialstudio.translation.TranslationAction.SELECTION
        val input = com.zkwz.spatialstudio.translation.TranslationAction.INPUT
        val google = com.zkwz.spatialstudio.translation.TranslationProvider.GOOGLE
        assertEquals(com.zkwz.spatialstudio.translation.TranslationPreferences(), repo.preferences().translation)
        assertFalse(repo.saveTranslationShortcut(input, com.zkwz.spatialstudio.windowhost.KeyboardShortcut(131)).await())
        assertFalse(repo.saveScreenshotShortcut(com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction.CAPTURE,
            com.zkwz.spatialstudio.windowhost.KeyboardShortcut(8, 4)).await())
        assertTrue(repo.saveTranslationShortcut(selection, null).await())
        assertTrue(repo.saveTranslationProvider(google, false).await())
        assertTrue(repo.saveTranslationEnabled(false).await())
        val decoded = SettingsCodec.decode(storage.text).values.translation
        assertNull(decoded.binding(selection))
        assertFalse(google in decoded.providers)
        assertFalse(decoded.enabled)
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.resetTranslationShortcuts().await())
        assertEquals(before, storage.text)
        assertNull(repo.preferences().translation.binding(selection))
        assertFalse(JSONObject(storage.text!!).keys().asSequence().any { it.contains("key", true) && it.startsWith("translation.") })
    }

    @Test fun translationDefaultLanguagesAreAtomicAndOldOrUnknownValuesUseChineseEnglish() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"translation.defaultSource":"unknown","future":7}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val auto = com.zkwz.spatialstudio.translation.TranslationLanguage.AUTO
        val japanese = com.zkwz.spatialstudio.translation.TranslationLanguage.JAPANESE
        val french = com.zkwz.spatialstudio.translation.TranslationLanguage.FRENCH
        assertEquals(auto, repo.preferences().translation.defaultSource)
        assertEquals(auto, repo.preferences().translation.defaultTarget)
        assertEquals(0, storage.writes)
        assertTrue(repo.saveTranslationDefaults(japanese, french).await())
        val loaded = SettingsCodec.decode(storage.text).values.translation
        assertEquals(japanese, loaded.defaultSource)
        assertEquals(french, loaded.defaultTarget)
        assertEquals(7, JSONObject(storage.text!!).getInt("future"))
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.saveTranslationDefaults(auto, auto).await())
        assertEquals(before, storage.text)
        assertEquals(french, repo.preferences().translation.defaultTarget)
    }

    @Test fun addingTranslationPreservesExistingScreenshotChordsWithoutWritingOnRead() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"screenshot.capture":"8:4"}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        val value = repo.preferences()
        assertEquals(com.zkwz.spatialstudio.windowhost.KeyboardShortcut(8,4), value.screenshot.capture)
        assertNull(value.translation.binding(com.zkwz.spatialstudio.translation.TranslationAction.SELECTION))
        assertEquals("9:4", value.translation.binding(com.zkwz.spatialstudio.translation.TranslationAction.INPUT))
        assertEquals(0, storage.writes)
    }

    private class MemoryStorage(var text: String? = null) : SettingsStorage {
        var failRead = false
        var failWrite = false
        var writes = 0
        override fun read(): String? { if (failRead) error("private contents"); return text }
        override fun write(contents: String) {
            if (failWrite) error("private contents")
            text = contents; writes++
        }
    }
    @Test fun absentSettingsUseDefaultsWithoutWritingOrTouchingOtherData() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.snapshot.value.ready)
        runCurrent()
        assertEquals(AppPreferences(), repo.snapshot.value.values)
        assertTrue(repo.snapshot.value.writable)
        assertNull(storage.text)
        assertEquals(0, storage.writes)
    }
    @Test fun unknownFieldsSurviveSizeSaveAndNavigationPreferencesAreNotWritten() = runTest {
        val storage = MemoryStorage("""{"schemaVersion":1,"home.startPage":"DISCOVER","store.defaultCategory":"OFFICE","future":{"keep":true}}""")
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        val saved = JSONObject(storage.text!!)
        assertTrue(saved.getJSONObject("future").getBoolean("keep"))
        assertFalse(saved.has("home.startPage"))
        assertFalse(saved.has("store.defaultCategory"))
    }
    @Test fun saveFailureKeepsOldPublishedAndDurableValuesAndCanRetry() = runTest {
        val storage = MemoryStorage()
        val issues = mutableListOf<String>()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler), issues::add)
        assertTrue(repo.setLinuxFontSize(GuestFontSize.SMALL))
        val before = storage.text
        storage.failWrite = true
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(before, storage.text)
        assertEquals(AppPreferences(GuestFontSize.SMALL), repo.snapshot.value.values)
        assertFalse(repo.snapshot.value.message!!.contains("private"))
        assertEquals(listOf("save_failed"), issues)
        storage.failWrite = false
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
        val reopened = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        runCurrent()
        assertEquals(AppPreferences(GuestFontSize.LARGE), reopened.snapshot.value.values)
    }
    @Test fun concurrentSavesAreSerializedAndPersistPublishedValue() = runTest {
        val storage = MemoryStorage()
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        repeat(40) { launch { repo.setLinuxFontSize(if (it % 2 == 0) GuestFontSize.SMALL else GuestFontSize.LARGE) } }
        advanceUntilIdle()
        assertEquals(40, storage.writes)
        assertEquals(repo.snapshot.value.values, SettingsCodec.decode(storage.text).values)
    }
    @Test fun futureSchemaIsPreservedReadOnly() = runTest {
        val original = """{"schemaVersion":2,"home.startPage":"DISCOVER","unknown":"private"}"""
        val storage = MemoryStorage(original)
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertFalse(repo.snapshot.value.writable)
        assertEquals(original, storage.text)
        assertEquals(0, storage.writes)
    }
    @Test fun readFailureDoesNotEnableOverwritingUnreadableFile() = runTest {
        val storage = MemoryStorage().apply { failRead = true }
        val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
        assertFalse(repo.setLinuxFontSize(GuestFontSize.LARGE))
        assertEquals(0, storage.writes)
        storage.failRead = false
        repo.reload()
        assertTrue(repo.setLinuxFontSize(GuestFontSize.LARGE))
    }
    @Test fun malformedAndOversizedDocumentsHaveBoundedFallbackWithoutImplicitWrite() = runTest {
        for (text in listOf("{broken", "{} trailing", "[{}]", "{".repeat(10000), "x".repeat(SettingsCodec.MAX_BYTES + 1))) {
            val storage = MemoryStorage(text)
            val repo = SettingsRepository(storage, this, StandardTestDispatcher(testScheduler))
            runCurrent()
            assertEquals(AppPreferences(), repo.snapshot.value.values)
            assertEquals(text, storage.text)
            assertEquals(0, storage.writes)
            assertTrue(repo.snapshot.value.ready)
        }
    }
}
