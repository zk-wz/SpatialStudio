package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class ChineseCandidate(val label: String, val text: String)
internal data class ChineseCandidatePanel(
    val windowId: String = "", val epoch: Long = 0,
    val preedit: String = "", val candidates: List<ChineseCandidate> = emptyList(),
    val selected: Int = -1, val previous: Boolean = false, val next: Boolean = false,
)

/** The current Host editor uses the same serialized engine and epoch as Guest input. */
internal interface ChineseHostEditor {
    val window: WindowId
    val password: Boolean
    fun key(scan: Int, pressed: Boolean, time: Long)
    fun processed(scan: Int, pressed: Boolean, time: Long)
    fun reset()
    fun preedit(text: String, cursor: Int)
    fun commit(text: String)
    fun composition(commits: List<String>, text: String, cursor: Int) {
        commits.forEach(::commit)
        preedit(text, cursor)
    }
}

/** Main-thread input ownership, with serialized engine IO. Text and candidate data are never logged. */
class ChineseInputController(
    scope: CoroutineScope,
    private val exchange: suspend (JSONObject) -> JSONObject,
    private val forward: (WindowId, Int, Boolean, Long) -> Unit,
    private val preedit: (String, Int, Int) -> Unit,
    private val commit: (String) -> Unit,
    private val reportFailure: () -> Unit,
    private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = android.os.SystemClock::uptimeMillis,
    private val canDiscover: () -> Boolean = { true },
    private val prepareHostInput: suspend () -> Unit = {},
    private val canPrepareEditor: () -> Boolean = { false },
    private val prepareRunningHostInput: suspend () -> Boolean = { false },
) {
    private val state = MutableStateFlow(ChineseCandidatePanel())
    internal val panel = state.asStateFlow()
    private var full = false
    private var inputMethod = LinuxInputMethod.SYSTEM
    private var builtin = InputMethodSettings.DEFAULT_BUILTIN
    private var chinese = true
    private val languageState = MutableStateFlow(true)
    val chineseEnabled = languageState.asStateFlow()
    private val scaleState = MutableStateFlow(InputMethodSettings.DEFAULT_SCALE)
    val scalePercent = scaleState.asStateFlow()
    private val methodsState = MutableStateFlow(listOf(InputMethodSettings.pinyin))
    val availableMethods = methodsState.asStateFlow()
    private data class GuestEditor(val window: String, val password: Boolean)
    private var guestFocus: String? = null
    private var guestEditor: GuestEditor? = null
    private var epoch = 0L
    private var sessionUsed = false
    private var preparedEpoch: Long? = null
    private var deliveredPreedit = ""
    private var deliveredCursor = 0
    private var configured = false
    private var hostEditor: ChineseHostEditor? = null
    private val focused get() = hostEditor?.window?.raw ?: guestFocus
    // Survives editor reset until the physical release. Direct keys have no entry.
    private val guestKeyEpochs = mutableMapOf<Pair<WindowId, Int>, Long>()
    private val held = mutableSetOf<Int>()
    private val forwarded = mutableSetOf<Int>()
    private data class Work(val window: String, val epoch: Long, val request: JSONObject,
        val scan: Int = 0, val pressed: Boolean = false, val time: Long = 0, val text: String? = null,
        val queuedAt: Long = 0, val host: Boolean = false, val repeat: Boolean = false)
    private val queue = Channel<Work>(256)
    private val scopeForRefresh = scope
    private val flow=InputMethodFlow(scope) {
        val panel=state.value
        mapOf("epoch" to epoch.toString(),"method" to inputMethod.wireValue,
            "active" to active(focused.orEmpty()).toString(),"host" to (hostEditor!=null).toString(),
            "preeditLength" to panel.preedit.length.toString(),"candidateCount" to panel.candidates.size.toString())
    }
    internal fun observeHardwareFocus(focused: Boolean,window: WindowId?) {
        flow.record(if(focused)"focus_in" else "focus_out",window?.raw)
    }
    internal fun observeHardwareKey(action: Int,window: WindowId?) {
        flow.record(when(action) {0 -> "endpoint_down";1 -> "endpoint_up";else -> "endpoint_other"},window?.raw)
    }
    internal fun candidateFrameRequested(panel: ChineseCandidatePanel) {flow.record("frame_requests",panel.windowId)}


    init {
        scope.launch(ioDispatcher) {
            for (work in queue) {
                try {
                    val operation = work.request.getString("op")
                    // A running-session check cannot start Linux. Do it on IO before the single
                    // Main ownership check, avoiding the extra round trip for every warm Host key.
                    val warmHost = work.host && canPrepareEditor() && prepareRunningHostInput()
                    val target = withContext(Dispatchers.Main.immediate) {
                        val valid=when (operation) {
                            "stop" -> inputMethod != LinuxInputMethod.BUILTIN
                            "methods", "reset" -> true
                            "prepare" -> work.epoch == epoch && active(work.window) && canPrepareEditor()
                            else -> work.epoch == epoch && active(work.window)
                        }
                        if(!valid && work.scan>0)flow.record("stale",work.window)
                        if (valid && operation != "methods" && operation != "reset" && operation != "stop" && operation != "prepare" &&
                            (state.value.windowId != work.window || state.value.epoch != work.epoch)) {
                            work.request.put("fullUI", true)
                        }
                        if (valid) hostEditor != null && active(work.window) else null
                    }
                    if (target == null) continue
                    try {
                        if(target && operation != "prepare" && !warmHost) {
                            prepareHostInput()
                            if(!withContext(Dispatchers.Main.immediate) {work.epoch==epoch && active(work.window)})continue
                        }
                        val started = now()
                        val reply = exchange(work.request)
                        val received = now()
                        withContext(Dispatchers.Main.immediate) {
                            if (work.scan > 0) {
                                flow.recordLatency("queue", started - work.queuedAt)
                                flow.recordLatency("engine", received - started)
                            }
                            when (operation) {
                                "methods" -> applyMethods(reply)
                                "prepare" -> Unit // No editor text belongs to a preparation request.
                                else -> apply(work, reply)
                            }
                        }
                    } finally {
                        if (operation == "methods" && withContext(Dispatchers.Main.immediate) { inputMethod != LinuxInputMethod.BUILTIN }) {
                            exchange(JSONObject().put("v", 1).put("op", "stop"))
                        }
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) {
                    withContext(Dispatchers.Main.immediate) {
                        if (work.epoch == epoch && work.request.optString("op") !in setOf("methods", "prepare")) {
                            flow.record("failures",work.window)
                            state.value = ChineseCandidatePanel()
                            if (work.scan > 0) {raw(work);hostEditor?.processed(work.scan,work.pressed,work.time)}
                            reportFailure()
                        }
                    }
                }
            }
        }
    }

    fun setFullKeyboard(enabled: Boolean) {
        if (full != enabled) { reset(); full = enabled; prepareFocusedEditor() }
    }
    fun configure(method: LinuxInputMethod, id: String, scale: Int) {
        val changed = !configured || inputMethod != method || builtin != id
        if (changed) {
            reset(); inputMethod = method; builtin = id; chinese = method == LinuxInputMethod.BUILTIN; languageState.value = chinese
            configured = true
            prepareFocusedEditor()
            if (method != LinuxInputMethod.BUILTIN) scopeForRefresh.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                queue.send(Work("", epoch, JSONObject().put("v", 1).put("op", "stop")))
            }
        }
        if (InputMethodSettings.validScale(scale)) scaleState.value = scale
    }
    fun runtimeStopped() {reset()}
    fun refreshMethods() {
        if (!canDiscover()) return
        queue.trySend(Work("", epoch, JSONObject().put("v", 1).put("op", "methods")))
    }
    private fun applyMethods(result: JSONObject) {
        val entries = result.getJSONArray("methods")
        require(entries.length() <= 64)
        val discovered = (0 until entries.length()).map { i ->
            val item = entries.getJSONObject(i)
            BuiltinInputMethod(item.getString("id"), item.getString("name"), item.getString("engine")).also {
                require(InputMethodSettings.validId(it.id) && it.name.length <= 160 && it.id == "fcitx5:" + it.engine)
            }
        }
        methodsState.value = (listOf(InputMethodSettings.pinyin) + discovered).distinctBy { it.id }
    }
    fun onFocus(windowId: String, enabled: Boolean) {
        if (enabled) {
            if (focused != windowId) {
                reset()
                hostEditor = null
            }
            guestFocus = windowId
            prepareFocusedEditor()
        } else if (guestFocus == windowId) {
            if (hostEditor == null) reset()
            guestFocus = null
        }
    }
    fun onEditor(windowId: String, enabled: Boolean, purpose: Int = 0) {
        val next = if (enabled) GuestEditor(windowId, password = purpose == 8 || purpose == 9)
            else if (guestEditor?.window == windowId) null else return
        if (guestEditor == next) return
        // Wayland can change its editor while a Host field temporarily owns the engine.
        if (hostEditor == null) reset()
        guestEditor = next
        prepareFocusedEditor()
    }
    private fun active(window: String): Boolean {
        if (inputMethod != LinuxInputMethod.BUILTIN) return false
        val host = hostEditor
        if (host != null) return host.window.raw == window && !host.password
        val editor = guestEditor ?: return false
        return guestFocus == window && editor.window == window && !editor.password
    }

    internal fun bindHost(target: ChineseHostEditor) {
        if (hostEditor === target) return
        reset()
        hostEditor = target
        prepareFocusedEditor()
    }
    internal fun releaseHost(target: ChineseHostEditor) {
        if (hostEditor !== target) return
        reset()
        hostEditor = null
        prepareFocusedEditor()
    }

    private fun prepareFocusedEditor() {
        val window = focused ?: return
        if (!active(window) || !canPrepareEditor() || preparedEpoch == epoch) return
        if (queue.trySend(Work(window, epoch, base(window).put("op", "prepare"))).isSuccess) {
            preparedEpoch = epoch
            sessionUsed = true
        }
    }

    private fun deliverKey(window: WindowId, scan: Int, pressed: Boolean, time: Long) {
        val host = hostEditor
        if (host != null) host.key(scan, pressed, time) else forward(window, scan, pressed, time)
    }
    private fun deliverPreedit(text: String, begin: Int, end: Int) {
        val host = hostEditor
        if (host != null) host.preedit(text, begin) else preedit(text, begin, end)
    }
    private fun deliverCommit(text: String) {
        val host = hostEditor
        if (host != null) host.commit(text) else commit(text)
    }

    /** True takes responsibility for both delivery and paired releases, never blocks the UI thread. */
    fun filterKey(window: WindowId, scan: Int, pressed: Boolean, time: Long): Boolean {
        val key = window to scan
        if (!pressed) {
            val owner = guestKeyEpochs.remove(key) ?: return false
            // reset() already released any forwarded key from an earlier editor.
            if (owner == epoch) filterFocusedKey(window, scan, false, time)
            return true
        }
        val routed = hostEditor == null && filterFocusedKey(window, scan, true, time)
        if (routed) guestKeyEpochs[key] = epoch else guestKeyEpochs.remove(key)
        return routed
    }

    fun repeatGuestKey(window: WindowId, scan: Int, time: Long) {
        if (guestKeyEpochs[window to scan] == epoch) filterFocusedKey(window, scan, true, time)
    }

    internal fun filterHostKey(target: ChineseHostEditor, scan: Int, pressed: Boolean, time: Long, repeat: Boolean = false): Boolean {
        if (hostEditor !== target) return false
        return filterFocusedKey(target.window, scan, pressed, time, repeat)
    }

    private fun filterFocusedKey(window: WindowId, scan: Int, pressed: Boolean, time: Long, repeat: Boolean = false): Boolean {
        flow.record("received",window.raw)
        if (!active(window.raw)) {flow.record("inactive",window.raw);return false}
        sessionUsed = true
        val mask = ChineseKeymap.modifiers(held)
        val sym = ChineseKeymap.symbol(scan, mask)
        if (pressed) held.add(scan) else held.remove(scan)
        val request = base(window.raw).put("op", "key").put("scan", scan).put("sym", sym)
            .put("state", mask).put("pressed", pressed).put("time", time)
        if (!queue.trySend(Work(window.raw, epoch, request, scan, pressed, time, queuedAt = now(), host = hostEditor != null, repeat = repeat)).isSuccess) {
            reset(); reportFailure()
        } else flow.record("queued",window.raw)
        return true
    }

    fun filterCommit(window: String, text: String): Boolean {
        if (hostEditor != null) return false
        if (!active(window) || text.isEmpty() || text.any { it.code !in 32..126 && it != '\n' && it != '\t' } || text.length > 256) return false
        sessionUsed = true
        for (character in text) {
            val sym = when(character) { '\n' -> 0xff0d; '\t' -> 0xff09; else -> character.code }
            val scan = (1..127).firstOrNull { ChineseKeymap.symbol(it, 0) == sym || ChineseKeymap.symbol(it, 1) == sym } ?: return false
            for (pressed in listOf(true, false)) {
                val request = base(window).put("op","key").put("scan",scan).put("sym",sym).put("state",0)
                    .put("pressed",pressed).put("time",now())
                if (!queue.trySend(Work(window,epoch,request,text = if (pressed) character.toString() else null)).isSuccess) { reset();reportFailure();return true }
            }
        }
        return true
    }

    internal fun select(expected: ChineseCandidatePanel, index: Int) = action(expected, "select", index)
    internal fun page(expected: ChineseCandidatePanel, next: Boolean) = action(expected, if (next) "next" else "previous", 0)
    private fun action(expected: ChineseCandidatePanel, operation: String, index: Int) {
        if (expected.epoch != epoch || expected != state.value || !active(expected.windowId)) return
        if (operation == "select" && index !in expected.candidates.indices) return
        queue.trySend(Work(expected.windowId, epoch, base(expected.windowId).put("op", operation).put("index", index), host = hostEditor != null))
    }
    private fun base(window: String) = JSONObject().put("v", 1).put("window", window).put("epoch", epoch)
        .put("chinese", chinese).put("engine", builtin.removePrefix("fcitx5:"))
    private fun raw(work: Work) {
        if (work.pressed) {
            if (forwarded.add(work.scan) || hostEditor != null && work.repeat)
                deliverKey(WindowId(work.window), work.scan, true, work.time)
        } else if (forwarded.remove(work.scan)) deliverKey(WindowId(work.window), work.scan, false, work.time)
    }
    private fun apply(work: Work, reply: JSONObject) {
        if(work.scan>0)flow.record("replies",work.window)
        if (work.epoch != epoch || !active(work.window)) {
            if(work.scan>0)flow.record("stale",work.window)
            return
        }
        require(reply.getInt("v") == 1)
        if (reply.has("chinese")) { chinese = reply.getBoolean("chinese"); languageState.value = chinese }
        val commits = reply.getJSONArray("commits")
        require(commits.length() <= 16)
        val texts = (0 until commits.length()).map { commits.getString(it).also { text -> require(text.length <= 8192) } }
        if (reply.optBoolean("sameUI") && texts.isEmpty()) {
            // No preedit/candidate change; still deliver the original key and its paired release.
            flow.record("unchanged", work.window)
            finishKey(work, reply)
            return
        }
        val appPreedit = reply.getString("preedit")
        val display = reply.optString("display", appPreedit).ifEmpty { appPreedit }
        require(appPreedit.length <= 4096 && display.length <= 4096)
        val entries = reply.getJSONArray("candidates")
        require(entries.length() <= 32)
        val candidates = (0 until entries.length()).map { i ->
            val c = entries.getJSONObject(i)
            ChineseCandidate(c.getString("label"), c.getString("text")).also { require(it.label.length <= 32 && it.text.length <= 1024) }
        }
        val cursor = reply.getInt("cursor").coerceIn(0, appPreedit.toByteArray(Charsets.UTF_8).size)
        if (texts.isNotEmpty() || appPreedit != deliveredPreedit || cursor != deliveredCursor) {
            val host = hostEditor
            if (host != null) {
                // InputConnection.commitText replaces the active composing span itself.
                host.composition(texts, appPreedit, cursor)
            } else {
                // text-input-v3 done replaces the current preedit when applying a commit.
                // A separate empty preedit would end composition before the text arrives.
                texts.forEach(::deliverCommit)
                if (texts.isEmpty() || appPreedit.isNotEmpty()) deliverPreedit(appPreedit, cursor, cursor)
            }
            deliveredPreedit = appPreedit
            deliveredCursor = cursor
        }
        if(texts.isNotEmpty())flow.record("commit_requests",work.window,texts.size.toLong())
        state.value = ChineseCandidatePanel(work.window, epoch, display, candidates, reply.getInt("index"),
            reply.getBoolean("previous"), reply.getBoolean("next"))
        finishKey(work, reply)
    }
    private fun finishKey(work: Work, reply: JSONObject) {
        if(work.scan>0)flow.record("applied",work.window)
        if (work.scan > 0 && (!work.pressed || !reply.getBoolean("handled"))) raw(work)
        if (work.scan > 0) hostEditor?.processed(work.scan,work.pressed,work.time)
        if (work.text != null && !reply.getBoolean("handled")) deliverCommit(work.text)
    }
    private fun reset() {
        val old = focused
        flow.record("resets",old)
        if (deliveredPreedit.isNotEmpty() || state.value.preedit.isNotEmpty()) deliverPreedit("", 0, 0)
        deliveredPreedit = ""
        deliveredCursor = 0
        // Release raw keys before the compositor changes focus. Late replies cannot refocus the old window.
        if (old != null) forwarded.toList().asReversed().forEach { deliverKey(WindowId(old), it, false, now()) }
        hostEditor?.reset()
        forwarded.clear(); held.clear(); epoch++
        state.value = ChineseCandidatePanel()
        if (sessionUsed) queue.trySend(Work("", epoch, JSONObject().put("v", 1).put("op", "reset")))
        sessionUsed = false
        preparedEpoch = null
    }
}

/** Fcitx receives XKB keysyms, not Android keycodes or Windows VK. The seat layout is US. */
internal object ChineseKeymap {
    private val letters = mapOf(16 to 'q',17 to 'w',18 to 'e',19 to 'r',20 to 't',21 to 'y',22 to 'u',23 to 'i',24 to 'o',25 to 'p',
        30 to 'a',31 to 's',32 to 'd',33 to 'f',34 to 'g',35 to 'h',36 to 'j',37 to 'k',38 to 'l',
        44 to 'z',45 to 'x',46 to 'c',47 to 'v',48 to 'b',49 to 'n',50 to 'm')
    fun modifiers(held: Set<Int>): Int = (if (42 in held || 54 in held) 1 else 0) or
        (if (29 in held || 97 in held) 4 else 0) or (if (56 in held || 100 in held) 8 else 0) or
        (if (125 in held || 126 in held) 64 else 0)
    fun symbol(scan: Int, mask: Int): Int {
        val shift = mask and 1 != 0
        letters[scan]?.let { return (if (shift) it.uppercaseChar() else it).code }
        if (scan in 2..11) return (if (shift) "!@#$%^&*()" else "1234567890")[scan - 2].code
        val pair = when (scan) {12 -> "-_";13 -> "=+";26 -> "[{";27 -> "]}";39 -> ";:";40 -> "'\"";41 -> "`~";43 -> "\\|";51 -> ",<";52 -> ".>";53 -> "/?";else -> null}
        if (pair != null) return pair[if (shift) 1 else 0].code
        return when(scan) {1 -> 0xff1b;14 -> 0xff08;15 -> 0xff09;28,96 -> 0xff0d;29 -> 0xffe3;97 -> 0xffe4;
            42 -> 0xffe1;54 -> 0xffe2;56 -> 0xffe9;100 -> 0xffea;57 -> 32;58 -> 0xffe5;
            102 -> 0xff50;103 -> 0xff52;104 -> 0xff55;105 -> 0xff51;106 -> 0xff53;107 -> 0xff57;108 -> 0xff54;109 -> 0xff56;110 -> 0xff63;111 -> 0xffff;
            in 59..68 -> 0xffbe + scan - 59;87 -> 0xffc8;88 -> 0xffc9;125 -> 0xffeb;126 -> 0xffec;else -> 0}
    }
}
