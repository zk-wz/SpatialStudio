package com.zkwz.spatialstudio.translation

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import android.app.Activity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import java.lang.ref.WeakReference

/** No UI, network, or real key. Preserve any credential that was already configured. */
@RunWith(AndroidJUnit4::class)
class TranslationCredentialsDeviceTest {
    @Test fun launcherDoesNotOpenTranslationPanel() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as com.zkwz.spatialstudio.platform.SpatialApplication
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
        instrumentation.startActivitySync(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        val host = app.graph.windowHost
        val binding = host.javaClass.getDeclaredField("launcherActivity").apply { isAccessible = true }
        var owner: Activity? = null
        val deadline = android.os.SystemClock.uptimeMillis() + 8000
        while (owner == null && android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync { owner = (binding.get(host) as? WeakReference<*>)?.get() as? Activity }
            if (owner == null) Thread.sleep(50)
        }
        val activity = checkNotNull(owner)
        fun input(view: View): View? {
            if (view.tag == "translation-input") return view
            if (view is ViewGroup) for (i in 0 until view.childCount) input(view.getChildAt(i))?.let { return it }
            return null
        }
        fun key(code: Int, meta: Int = 0) = instrumentation.runOnMainSync {
            val now = android.os.SystemClock.uptimeMillis()
            for (edge in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP))
                activity.window.callback.dispatchKeyEvent(KeyEvent(now, now + edge, edge, code, 0, meta))
        }
        key(KeyEvent.KEYCODE_2, KeyEvent.META_ALT_ON)
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            assertFalse("management window must not own translation", WindowInspector.getGlobalWindowViews().any { input(it) != null })
        }
    }

    @Test fun keystoreEncryptionPersistsAcrossInstancesAndRemovesOnlyFixture() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val credentials = TranslationCredentials(context)
        assumeTrue("existing credential preserved", credentials.read() == null)
        val fixture = "spatialstudio-translation-device-fixture"
        try {
            credentials.save(fixture)
            val file = File(context.noBackupFilesDir, "translation-deepseek.key")
            assertTrue(file.isFile)
            assertFalse(file.readBytes().toString(Charsets.UTF_8).contains(fixture))
            assertEquals(fixture, TranslationCredentials(context).read())
        } finally {
            if (credentials.read() == fixture) credentials.save("")
        }
        assertNull(credentials.read())
    }
}
