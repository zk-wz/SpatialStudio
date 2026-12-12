package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChineseInputControllerTest {
    private fun TestScope.finishControllerTest() {
        try {
            backgroundScope.cancel()
            runCurrent()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private val a = WindowId("win-ime-a")
    private fun reply(handled: Boolean = true) = JSONObject().put("v",1).put("handled",handled)
        .put("preedit", "").put("cursor",0).put("candidates",JSONArray()).put("commits",JSONArray())
        .put("index",-1).put("previous",false).put("next",false)
    @Test fun keysymsUseTheCompositorNamespace() {
        assertEquals('n'.code, ChineseKeymap.symbol(49,0))
        assertEquals('N'.code, ChineseKeymap.symbol(49,1))
        assertEquals(0xffbe, ChineseKeymap.symbol(59,0))
        assertEquals(0xff52, ChineseKeymap.symbol(103,0))
        assertEquals('!'.code, ChineseKeymap.symbol(2,1))
        assertEquals(5, ChineseKeymap.modifiers(setOf(42,29)))
        assertEquals(4, ChineseKeymap.modifiers(setOf(97)))
    }
    @Test fun delayedReplyCannotCommitOrRefocusAnotherWindow() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val blocked = CompletableDeferred<JSONObject>(); var writes=0;var forwards=0
            val input=ChineseInputController(backgroundScope,{ r -> if(r.getString("op")=="key") blocked.await() else reply() },
                {_,_,_,_->forwards++},{_,_,_->writes++},{writes++},{fail("unexpected failure")},dispatcher,{0})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100);input.setFullKeyboard(true);input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            assertTrue(input.filterKey(a,49,true,1));runCurrent()
            input.onFocus(a.raw,false);input.onFocus("win-ime-b",true);input.onEditor("win-ime-b",true)
            blocked.complete(reply(false).put("commits",JSONArray().put("中")));runCurrent()
            assertEquals(0,writes);assertEquals(0,forwards);assertEquals("",input.panel.value.windowId)
        } finally { finishControllerTest() }
    }
    @Test fun shortcutReleasesStayDirectWhenNewEditorEnablesIme() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val input = ChineseInputController(backgroundScope, { fail("shortcut routed to IME"); reply() },
                { _, _, _, _ -> fail("unexpected replay") }, { _, _, _ -> }, {}, {}, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true)
            assertFalse(input.filterKey(a, 29, true, 1))
            assertFalse(input.filterKey(a, 49, true, 2))
            input.onEditor(a.raw, true)
            input.repeatGuestKey(a, 49, 3)
            assertFalse(input.filterKey(a, 49, false, 4))
            assertFalse(input.filterKey(a, 29, false, 5))
            runCurrent()
        } finally { finishControllerTest() }
    }

    @Test fun guestCommitEndsCompositionWithoutSeparateEmptyPreedits() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val events = mutableListOf<String>()
            val input = ChineseInputController(backgroundScope, { request ->
                if (request.getInt("scan") == 49) reply().put("preedit", "n")
                else reply().put("commits", JSONArray().put("n"))
            }, { _, _, _, _ -> }, { text, _, _ -> events += "preedit $text" },
                { events += "commit $it" }, { fail("unexpected failure") }, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true); input.onEditor(a.raw, true)
            input.filterKey(a, 49, true, 1); input.filterKey(a, 28, true, 2); runCurrent()
            assertEquals(listOf("preedit n", "commit n"), events)
        } finally { finishControllerTest() }
    }

    @Test fun rawModifierIsReleasedOnceBeforeFocusChanges() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            val keys=mutableListOf<Pair<Int,Boolean>>()
            val input=ChineseInputController(backgroundScope,{reply(false)},{_,s,p,_->keys.add(s to p)},{_,_,_->},{},{},dispatcher,{2})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100);input.setFullKeyboard(true);input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            input.filterKey(a,29,true,1);runCurrent();assertEquals(listOf(29 to true),keys)
            input.onFocus(a.raw,false);assertEquals(listOf(29 to true,29 to false),keys)
            runCurrent();assertEquals(2,keys.size)
        } finally {finishControllerTest()}
    }
    @Test fun passwordAndNormalModeDoNotStartTheEngine() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            var calls=0
            val input=ChineseInputController(backgroundScope,{calls++;reply()},{_,_,_,_->},{_,_,_->},{},{},dispatcher,{0})
            input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            assertFalse(input.filterKey(a,49,true,1))
            input.setFullKeyboard(true);input.onEditor(a.raw,true,8)
            assertFalse(input.filterKey(a,49,true,1));runCurrent();assertEquals(0,calls)
        } finally {finishControllerTest()}
    }
    @Test fun englishChoiceBypassesTheEngineWhileBuiltinAlsoWorksWithoutFullKeyboard() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            var calls=0
            val input=ChineseInputController(backgroundScope,{calls++;reply()},{_,_,_,_->},{_,_,_->},{},{},dispatcher,{0})
            input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            input.configure(LinuxInputMethod.ENGLISH,InputMethodSettings.DEFAULT_BUILTIN,100);input.setFullKeyboard(true)
            assertFalse(input.filterKey(a,49,true,1));assertFalse(input.chineseEnabled.value);runCurrent();assertEquals(1,calls)
            input.setFullKeyboard(false);input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100)
            assertTrue(input.filterKey(a,49,true,2));runCurrent();assertEquals(2,calls)
        } finally {finishControllerTest()}
    }

    @Test fun languageToggleSurvivesAChangeOfEditingContext() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            val requests=mutableListOf<JSONObject>()
            val input=ChineseInputController(backgroundScope,{r->requests.add(r);reply().put("chinese",false)},
                {_,_,_,_->},{_,_,_->},{},{},dispatcher,{0})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100);input.setFullKeyboard(true);input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            input.filterKey(a,57,true,1);runCurrent();assertFalse(input.chineseEnabled.value)
            input.onEditor(a.raw,false);input.onEditor(a.raw,true)
            input.filterKey(a,30,true,2);runCurrent()
            assertFalse(requests.last { it.getString("op")=="key" }.getBoolean("chinese"))
        } finally {finishControllerTest()}
    }

    @Test fun asciiCommitUsesTheBuiltinFrontendAndUnconsumedTextIsCommittedOnce() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            val text=StringBuilder();var raw=0
            val input=ChineseInputController(backgroundScope,{reply(false)},{_,_,_,_->raw++},{_,_,_->},{text.append(it)},{},dispatcher,{0})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100);input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            assertTrue(input.filterCommit(a.raw,"abc"));runCurrent();assertEquals("abc",text.toString());assertEquals(0,raw)
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,150);assertEquals(150,input.scalePercent.value)
        } finally {finishControllerTest()}
    }

    @Test fun repeatedEditorConfigurationKeepsCompositionAndItsCandidateSelectionLive() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            val operations=mutableListOf<String>()
            val input=ChineseInputController(backgroundScope,{r ->
                operations.add(r.getString("op"))
                reply().put("preedit","ni").put("candidates",JSONArray().put(JSONObject().put("label","1").put("text","你")))
            },{_,_,_,_->},{_,_,_->},{},{fail("unexpected failure")},dispatcher,{0})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100)
            input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            input.filterKey(a,49,true,1);runCurrent()
            val composing=input.panel.value
            input.onEditor(a.raw,true);runCurrent()
            assertEquals(composing,input.panel.value)
            assertFalse(operations.contains("reset"))
            input.select(composing,0);runCurrent()
            assertEquals(listOf("key","select"),operations)
        } finally {finishControllerTest()}
    }

    @Test fun replacingTheEditorRejectsAnOldCandidateSelection() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            var selections=0
            val input=ChineseInputController(backgroundScope,{r->if(r.getString("op")=="select") selections++
                reply().put("preedit","ni").put("display", "").put("candidates",JSONArray().put(JSONObject().put("label","1").put("text","你")))},
                {_,_,_,_->},{_,_,_->},{},{},dispatcher,{0})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100);input.setFullKeyboard(true);input.onFocus(a.raw,true);input.onEditor(a.raw,true)
            input.filterKey(a,49,true,1);runCurrent();val old=input.panel.value;assertEquals(1,old.candidates.size);assertEquals("ni",old.preedit)
            input.onEditor(a.raw,false);input.onEditor(a.raw,true);input.select(old,0);runCurrent();assertEquals(0,selections)
        } finally {finishControllerTest()}
    }

    @Test fun systemChoiceStopsTheEngineAndRejectsQueuedAndDelayedComposition() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val blocked = CompletableDeferred<JSONObject>()
            val operations = mutableListOf<String>(); var commits = 0
            val input = ChineseInputController(backgroundScope, { request ->
                val op = request.getString("op"); operations.add(op)
                if (op == "key") blocked.await() else reply()
            }, { _, _, _, _ -> fail("stale key forwarded") }, { _, _, _ -> }, { commits++ },
                { fail("unexpected failure") }, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true); input.onEditor(a.raw, true)
            assertTrue(input.filterKey(a, 49, true, 1)); runCurrent()
            assertTrue(input.filterKey(a, 23, true, 2))
            input.configure(LinuxInputMethod.SYSTEM, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.setFullKeyboard(true)
            assertFalse(input.filterKey(a, 30, true, 3))
            assertFalse(input.filterCommit(a.raw, "test"))
            blocked.complete(reply().put("preedit", "ni").put("commits", JSONArray().put("你")))
            runCurrent()
            assertEquals(listOf("key", "reset", "stop"), operations)
            assertEquals(0, commits); assertEquals("", input.panel.value.windowId)
            assertFalse(input.chineseEnabled.value)
            input.onEditor(a.raw, false); input.onEditor(a.raw, true); runCurrent()
            assertEquals(listOf("key", "reset", "stop"), operations)
        } finally { finishControllerTest() }
    }

    @Test fun discoveryUnderSystemInputStopsItsTemporaryEngine() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val operations = mutableListOf<String>()
            val input = ChineseInputController(backgroundScope, { request ->
                val op = request.getString("op"); operations.add(op)
                if (op == "methods") JSONObject().put("methods", JSONArray().put(JSONObject()
                    .put("id", "fcitx5:rime").put("name", "Fcitx5 Rime").put("engine", "rime"))) else reply()
            }, { _, _, _, _ -> }, { _, _, _ -> }, {}, { fail("unexpected failure") }, dispatcher, { 0 })
            input.refreshMethods(); runCurrent()
            assertEquals(listOf("methods", "stop"), operations)
            assertTrue(input.availableMethods.value.any { it.id == "fcitx5:rime" })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.refreshMethods(); runCurrent()
            assertEquals(listOf("methods", "stop", "methods"), operations)
        } finally { finishControllerTest() }
    }

    @Test fun switchingToSystemClearsAnExistingPanelAndRejectsItsSelection() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val operations = mutableListOf<String>(); val preedits = mutableListOf<String>()
            val input = ChineseInputController(backgroundScope, { request ->
                operations.add(request.getString("op"))
                reply().put("preedit", "ni").put("candidates", JSONArray()
                    .put(JSONObject().put("label", "1").put("text", "你")))
            }, { _, _, _, _ -> }, { text, _, _ -> preedits.add(text) }, {}, {}, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true); input.onEditor(a.raw, true)
            input.filterKey(a, 49, true, 1); runCurrent()
            val previous = input.panel.value
            assertEquals(1, previous.candidates.size)
            input.configure(LinuxInputMethod.SYSTEM, InputMethodSettings.DEFAULT_BUILTIN, 100)
            assertEquals(ChineseCandidatePanel(), input.panel.value)
            assertEquals("", preedits.last())
            input.select(previous, 0); runCurrent()
            assertEquals(listOf("key", "reset", "stop"), operations)
            assertEquals(ChineseCandidatePanel(), input.panel.value)
        } finally { finishControllerTest() }
    }

    @Test fun queuedStopDoesNotInterruptANewerBuiltinChoice() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val operations = mutableListOf<String>()
            val input = ChineseInputController(backgroundScope, { request -> operations.add(request.getString("op")); reply() },
                { _, _, _, _ -> }, { _, _, _ -> }, {}, {}, dispatcher, { 0 })
            input.configure(LinuxInputMethod.SYSTEM, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true); input.onEditor(a.raw, true)
            assertTrue(input.filterKey(a, 49, true, 1)); runCurrent()
            assertEquals(listOf("key"), operations)
        } finally { finishControllerTest() }
    }
    private class Host(override val window: WindowId) : ChineseHostEditor {
        override val password=false
        var commits=0
        override fun key(scan: Int, pressed: Boolean, time: Long) = Unit
        override fun processed(scan: Int, pressed: Boolean, time: Long) = Unit
        override fun reset() = Unit
        override fun preedit(text: String, cursor: Int) = Unit
        override fun commit(text: String) {commits++}
    }

    @Test fun releasingHostEditorRestoresSameWindowGuestAndShiftWithoutRefocus() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val pendingHostReply = CompletableDeferred<JSONObject>()
            val keys = mutableListOf<Pair<Int, Boolean>>()
            val guestCommits = mutableListOf<String>()
            val input = ChineseInputController(backgroundScope, { request ->
                if (request.getString("op") != "key") reply() else {
                    val scan = request.getInt("scan")
                    val pressed = request.getBoolean("pressed")
                    keys += scan to pressed
                    when (scan) {
                        49 -> pendingHostReply.await()
                        42 -> reply().put("chinese", pressed)
                        else -> reply().put("commits", JSONArray().put("中"))
                    }
                }
            }, { _, _, _, _ -> fail("unexpected raw key") }, { _, _, _ -> },
                { guestCommits += it }, { fail("unexpected failure") }, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true)
            input.onEditor(a.raw, true)
            val host = Host(a)
            input.bindHost(host)
            assertFalse(input.filterKey(a, 49, true, 1))
            assertTrue(input.filterHostKey(host, 49, true, 1))
            runCurrent()

            input.releaseHost(host)
            pendingHostReply.complete(reply().put("commits", JSONArray().put("旧")))
            assertTrue(input.filterKey(a, 30, true, 2))
            assertTrue(input.filterKey(a, 42, true, 3))
            assertTrue(input.filterKey(a, 42, false, 4))
            runCurrent()
            assertFalse(input.chineseEnabled.value)
            assertEquals(listOf(49 to true, 30 to true, 42 to true, 42 to false), keys)
            assertEquals(listOf("中"), guestCommits)
            assertEquals(0, host.commits)
        } finally {
            finishControllerTest()
        }
    }

    @Test fun releaseUsesLatestGuestEditorAndFocusWhileHostOwnsEngine() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val input = ChineseInputController(backgroundScope, { reply() },
                { _, _, _, _ -> }, { _, _, _ -> }, {}, {}, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true)
            input.onEditor(a.raw, true)
            val first = Host(a)
            val current = Host(a)
            input.bindHost(first)
            input.bindHost(current)
            input.releaseHost(first)
            input.onEditor(a.raw, false)
            assertFalse(input.filterHostKey(first, 42, true, 1))
            assertTrue(input.filterHostKey(current, 42, true, 1))
            input.releaseHost(current)
            assertFalse(input.filterKey(a, 42, true, 2))

            input.bindHost(current)
            input.onEditor(a.raw, true, purpose = 8)
            input.releaseHost(current)
            assertFalse(input.filterKey(a, 42, true, 3))

            input.bindHost(current)
            input.onEditor(a.raw, true)
            input.onFocus(a.raw, false)
            assertTrue(input.filterHostKey(current, 42, true, 4))
            input.releaseHost(current)
            assertFalse(input.filterKey(a, 42, true, 5))
        } finally {
            finishControllerTest()
        }
    }

    @Test fun guestFocusTakesOverWhileAnotherHostWindowStaysOpen() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val input = ChineseInputController(backgroundScope, { reply() },
                { _, _, _, _ -> }, { _, _, _ -> }, {}, {}, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            val host = Host(WindowId("win-native-editor"))
            input.bindHost(host)
            input.onFocus(a.raw, true)
            input.onEditor(a.raw, true)
            assertFalse(input.filterHostKey(host, 42, true, 1))
            assertTrue(input.filterKey(a, 42, true, 2))
            input.releaseHost(host)
            assertTrue(input.filterKey(a, 42, false, 3))
        } finally {
            finishControllerTest()
        }
    }
    @Test fun hostPreparationCannotReplayIntoAnotherEditor() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            val ready=CompletableDeferred<Unit>();var preparations=0;var keys=0
            val input=ChineseInputController(backgroundScope,{request ->
                if(request.getString("op")=="key") {keys++;reply().put("commits",JSONArray().put("中"))}else reply()
            },{_,_,_,_->fail("guest key")},{_,_,_->fail("guest preedit")},{fail("guest commit")},
                {fail("unexpected failure")},dispatcher,{0},prepareHostInput={preparations++;ready.await()})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100)
            val old=Host(a);val next=Host(WindowId("win-ime-b"))
            input.bindHost(old);input.filterHostKey(old,49,true,1);runCurrent()
            assertEquals(1,preparations)
            input.bindHost(next);ready.complete(Unit);runCurrent()
            assertEquals(0,keys);assertEquals(0,old.commits);assertEquals(0,next.commits)
            input.filterHostKey(next,49,true,2);runCurrent()
            assertEquals(2,preparations);assertEquals(1,keys);assertEquals(1,next.commits)
        } finally {finishControllerTest()}
    }
    @Test fun stoppingRuntimeRetiresPendingHostInputUntilANewKey() = runTest {
        val dispatcher=StandardTestDispatcher(testScheduler);Dispatchers.setMain(dispatcher)
        try {
            val ready=CompletableDeferred<Unit>();var preparations=0;var keys=0
            val input=ChineseInputController(backgroundScope,{request ->
                if(request.getString("op")=="key")keys++
                reply()
            },{_,_,_,_->},{_,_,_->},{},{fail("unexpected failure")},dispatcher,{0},
                prepareHostInput={preparations++;ready.await()})
            input.configure(LinuxInputMethod.BUILTIN,InputMethodSettings.DEFAULT_BUILTIN,100)
            val host=Host(a)
            input.bindHost(host);input.filterHostKey(host,49,true,1);runCurrent()
            input.runtimeStopped();ready.complete(Unit);runCurrent()
            assertEquals(1,preparations);assertEquals(0,keys)
            input.filterHostKey(host,49,true,2);runCurrent()
            assertEquals(2,preparations);assertEquals(1,keys)
        } finally {finishControllerTest()}
    }


    @Test fun focusedEditorPreparesBeforeFirstKeyAndUnchangedReleaseKeepsPanel() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val operations = mutableListOf<String>()
            val preedits = mutableListOf<String>()
            val keys = mutableListOf<Pair<Int, Boolean>>()
            val input = ChineseInputController(backgroundScope, { request ->
                val op = request.getString("op"); operations += op
                when {
                    op == "prepare" -> JSONObject().put("v", 1).put("prepared", true)
                    request.optBoolean("pressed") -> reply(false).put("preedit", "n").put("cursor", 1)
                        .put("candidates", JSONArray().put(JSONObject().put("label", "1").put("text", "你")))
                    else -> JSONObject().put("v", 1).put("handled", false).put("sameUI", true).put("commits", JSONArray())
                }
            }, { _, scan, pressed, _ -> keys += scan to pressed },
                { text, _, _ -> preedits += text }, {}, { fail("unexpected failure") }, dispatcher, { 0 },
                canPrepareEditor = { true })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true); input.onEditor(a.raw, true); runCurrent()
            assertEquals(listOf("prepare"), operations)
            assertEquals(ChineseCandidatePanel(), input.panel.value)
            input.filterKey(a, 49, true, 1); runCurrent()
            val panel = input.panel.value
            input.filterKey(a, 49, false, 2); runCurrent()
            assertEquals(listOf("prepare", "key", "key"), operations)
            assertEquals(panel, input.panel.value)
            assertEquals(listOf("n"), preedits)
            assertEquals(listOf(49 to true, 49 to false), keys)
        } finally { finishControllerTest() }
    }


    @Test fun hostReceivesOneCompositionTransactionInsteadOfClearAndReinsert() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val edits = mutableListOf<Triple<List<String>, String, Int>>()
            val host = object : ChineseHostEditor {
                override val window = a
                override val password = false
                override fun key(scan: Int, pressed: Boolean, time: Long) = Unit
                override fun processed(scan: Int, pressed: Boolean, time: Long) = Unit
                override fun reset() = Unit
                override fun preedit(text: String, cursor: Int) = fail("separate preedit")
                override fun commit(text: String) = fail("separate commit")
                override fun composition(commits: List<String>, text: String, cursor: Int) {
                    edits += Triple(commits, text, cursor)
                }
            }
            val controller = ChineseInputController(backgroundScope, { request ->
                if (request.getInt("scan") == 49) reply().put("preedit", "n").put("cursor", 1)
                else reply().put("commits", JSONArray().put("你"))
            }, { _, _, _, _ -> }, { _, _, _ -> }, {}, { fail("unexpected failure") }, dispatcher, { 0 })
            controller.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            controller.bindHost(host)
            controller.filterHostKey(host, 49, true, 1); runCurrent()
            controller.filterHostKey(host, 57, true, 2); runCurrent()
            assertEquals(listOf(Triple(emptyList<String>(), "n", 1), Triple(listOf("你"), "", 0)), edits)
        } finally { finishControllerTest() }
    }


    @Test fun guestRepeatReachesFcitxButDoesNotDuplicateWaylandDown() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val engineEvents = mutableListOf<Boolean>()
            val guestEvents = mutableListOf<Pair<Int, Boolean>>()
            val input = ChineseInputController(backgroundScope, { request ->
                engineEvents += request.getBoolean("pressed")
                reply(false)
            }, { _, scan, pressed, _ -> guestEvents += scan to pressed },
                { _, _, _ -> }, {}, { fail("unexpected failure") }, dispatcher, { 0 })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.onFocus(a.raw, true); input.onEditor(a.raw, true)
            input.filterKey(a, 14, true, 0)
            repeat(2) { input.repeatGuestKey(a, 14, it + 1L) }
            input.filterKey(a, 14, false, 4); runCurrent()
            assertEquals(listOf(true, true, true, false), engineEvents)
            assertEquals(listOf(14 to true, 14 to false), guestEvents)
        } finally { finishControllerTest() }
    }

    @Test fun warmHostRetainsRawRepeatsWithoutColdPreparation() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler); Dispatchers.setMain(dispatcher)
        try {
            val nativeEvents = mutableListOf<Boolean>()
            var warm = 0
            var cold = 0
            val host = object : ChineseHostEditor {
                override val window = a
                override val password = false
                override fun key(scan: Int, pressed: Boolean, time: Long) { nativeEvents += pressed }
                override fun processed(scan: Int, pressed: Boolean, time: Long) = Unit
                override fun reset() = Unit
                override fun preedit(text: String, cursor: Int) = Unit
                override fun commit(text: String) = Unit
            }
            val input = ChineseInputController(backgroundScope, { reply(false) },
                { _, _, _, _ -> fail("guest key") }, { _, _, _ -> }, {}, { fail("unexpected failure") },
                dispatcher, { 0 }, prepareHostInput = { cold++ }, canPrepareEditor = { true },
                prepareRunningHostInput = { warm++; true })
            input.configure(LinuxInputMethod.BUILTIN, InputMethodSettings.DEFAULT_BUILTIN, 100)
            input.bindHost(host)
            input.filterHostKey(host, 14, true, 1)
            input.filterHostKey(host, 14, true, 2, repeat = true)
            input.filterHostKey(host, 14, true, 3, repeat = true)
            input.filterHostKey(host, 14, false, 4)
            runCurrent()
            assertEquals(listOf(true, true, true, false), nativeEvents)
            assertEquals(4, warm); assertEquals(0, cold)
        } finally { finishControllerTest() }
    }

}
