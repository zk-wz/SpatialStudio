package com.zkwz.spatialstudio.translation

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.view.MotionEvent
import android.view.inspector.WindowInspector
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsOwner
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.content.ManagementNavigator
import com.zkwz.spatialstudio.content.ManagementTab
import com.zkwz.spatialstudio.content.SettingsSection
import com.zkwz.spatialstudio.platform.SpatialApplication
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.lang.ref.WeakReference
import java.io.File

/** Only a canned non-real credential; preserve a user's existing credential and never print text. */
@RunWith(AndroidJUnit4::class)
class TranslationKeySettingsDeviceTest {
    @Test fun savedKeyIsMaskedInStandardFieldAndRestoredOnReentry() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as SpatialApplication
        val credentials = TranslationCredentials(context)
        val savedFile = File(context.noBackupFilesDir, "translation-deepseek.key")
        val original = savedFile.takeIf { it.isFile }?.readBytes()
        val fixture = "sk-spatialstudio-ui-fixture-9876"
        val before = app.graph.settings.preferences().translation
        try {
            assertTrue(app.graph.settings.saveTranslationEnabled(true).await())
            assertTrue(app.graph.settings.saveTranslationProvider(TranslationProvider.DEEPSEEK, true).await())
            if (original == null) credentials.save(fixture)
            app.translationService.keyConfiguration.load()
            val expected = app.translationService.keyConfiguration.state.value.preview
            assertTrue("masked saved preview", expected.contains("********"))
            instrumentation.startActivitySync(context.packageManager.getLaunchIntentForPackage(context.packageName)!!)
            val binding = app.graph.windowHost.javaClass.getDeclaredField("launcherActivity").apply { isAccessible = true }
            var activity: Activity? = null
            fun await(check: () -> Boolean) {
                val deadline = android.os.SystemClock.uptimeMillis() + 8000
                while (android.os.SystemClock.uptimeMillis() < deadline) {
                    var ready = false
                    instrumentation.runOnMainSync { ready = check() }
                    if (ready) return
                    Thread.sleep(50)
                }
                fail("translation key UI condition timed out")
            }
            await { activity = (binding.get(app.graph.windowHost) as? WeakReference<*>)?.get() as? Activity; activity != null }
            val root = activity!!.window.decorView
            fun views(view: View): Sequence<View> = sequence {
                yield(view)
                if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
            }
            var navigator: ManagementNavigator? = null
            await {
                navigator = views(root).mapNotNull { (it.getTag(R.id.debug_management_navigator) as? WeakReference<*>)?.get() as? ManagementNavigator }.firstOrNull()
                navigator != null
            }
            fun features() {
                instrumentation.runOnMainSync { navigator!!.select(ManagementTab.SETTINGS) }
                await {
                    @Suppress("UNCHECKED_CAST")
                    val choose = views(root).mapNotNull { it.getTag(R.id.debug_settings_section) as? ((SettingsSection) -> Unit) }.firstOrNull()
                    choose?.invoke(SettingsSection.FEATURES)
                    choose != null
                }
            }
            fun nodes(node: SemanticsNode): Sequence<SemanticsNode> = sequence {
                yield(node)
                node.children.forEach { yieldAll(nodes(it)) }
            }
            fun fieldShowsMask(): Boolean = views(root).mapNotNull { view ->
                view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }?.invoke(view) as? SemanticsOwner
            }.flatMap { nodes(it.rootSemanticsNode) }.filter {
                it.config.getOrNull(SemanticsProperties.TestTag) == "translation-deepseek-key"
            }.any { field -> nodes(field).any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == expected } }
            features()
            await(::fieldShowsMask)
            instrumentation.runOnMainSync { navigator!!.select(ManagementTab.HOME) }
            instrumentation.waitForIdleSync()
            features()
            await(::fieldShowsMask)
            assertTrue(app.graph.settings.saveTranslationProvider(TranslationProvider.DEEPSEEK, false).await())
            await { !fieldShowsMask() }
            assertTrue(app.graph.settings.saveTranslationProvider(TranslationProvider.DEEPSEEK, true).await())
            await(::fieldShowsMask)
            for (tag in listOf("translation-default-source", "translation-default-target")) {
                var popup: View? = null
                instrumentation.runOnMainSync {
                    val owner = views(root).mapNotNull { view ->
                        view.javaClass.methods.firstOrNull { it.name == "getSemanticsOwner" && it.parameterCount == 0 }?.invoke(view) as? SemanticsOwner
                    }.flatMap { nodes(it.unmergedRootSemanticsNode) }.single { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
                    assertTrue(owner.config[SemanticsActions.OnClick].action!!.invoke())
                }
                await {
                    popup = WindowInspector.getGlobalWindowViews().firstOrNull {
                        it.isAttachedToWindow && it.getTag(com.zkwz.spatialstudio.windowhost.R.id.file_popup_motion) != null
                    }
                    popup != null && popup!!.width > 0
                }
                instrumentation.runOnMainSync {
                    val now = android.os.SystemClock.uptimeMillis()
                    val event = MotionEvent.obtain(now, now, MotionEvent.ACTION_OUTSIDE, -2f, -2f, 0)
                    try { popup!!.dispatchTouchEvent(event) } finally { event.recycle() }
                }
                await { !popup!!.isAttachedToWindow }
            }
            if (original != null) assertArrayEquals(original, savedFile.readBytes())
        } finally {
            assertTrue(app.graph.settings.saveTranslationProvider(TranslationProvider.DEEPSEEK, TranslationProvider.DEEPSEEK in before.providers).await())
            assertTrue(app.graph.settings.saveTranslationEnabled(before.enabled).await())
            if (original == null && credentials.read() == fixture) credentials.save("")
            app.translationService.keyConfiguration.load()
        }
    }

    @Test fun keyConfigurationReloadDoesNotChangeExistingEncryptedStorage() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val credentials = TranslationCredentials(context)
        val savedFile = File(context.noBackupFilesDir, "translation-deepseek.key")
        val original = savedFile.takeIf { it.isFile }?.readBytes()
        val fixture = "sk-spatialstudio-preserved-fixture-1234"
        val app = context.applicationContext as SpatialApplication
        try {
            if (original == null) credentials.save(fixture)
            val configuration = app.translationService.keyConfiguration
            configuration.load()
            val preview = configuration.state.value.preview
            configuration.load()
            if (original != null) assertArrayEquals(original, savedFile.readBytes()) else assertEquals(fixture, credentials.read())
            assertEquals(preview, configuration.state.value.preview)
            assertNull(configuration.state.value.failure)
        } finally {
            if (original == null && credentials.read() == fixture) credentials.save("")
            app.translationService.keyConfiguration.load()
        }
    }
}
