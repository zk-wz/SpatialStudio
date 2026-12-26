package com.zkwz.spatialstudio.supervisor

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.zkwz.spatialstudio.platform.SpatialApplication
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.DebugLinuxWindowCapture
import com.zkwz.spatialstudio.content.store.StoreTxState
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout

/** Debug-only, shell-controlled entry point for deterministic device evidence capture. */
class DeviceDebugProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun isInitializationGate(): Boolean {
        val gate = "com.zkwz.spatialstudio.initialization"
        val packageName = requireContext().packageName
        return packageName == gate || packageName.startsWith("$gate.")
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        enforceShellCaller()
        val requestId = requireRequestId(extras?.getString(EXTRA_REQUEST_ID))
        val result = resultFile(requestId)
        result.delete()
        when (method) {
            "model_workspace_host_capture" -> Handler(Looper.getMainLooper()).post {
                val host=(requireContext().applicationContext as SpatialApplication).graph.windowHost
                com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.capture(host,extras?.getString("windowId").orEmpty(),extras?.getString("panelKey"),
                    File(result.parentFile,"${result.nameWithoutExtension}.png")) {body ->
                    writeResultAsync(result,body.put("schemaVersion",SCHEMA_VERSION).put("operation",method).put("requestId",requestId))
                }
            }
            "model_workspace_spatial_input" -> Handler(Looper.getMainLooper()).post {
                val host=(requireContext().applicationContext as SpatialApplication).graph.windowHost
                com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.spatialInput(host,
                    extras?.getString("windowId").orEmpty(),extras?.getString("panelKey"),
                    extras?.getString("x")?.toFloatOrNull()?:-1f,extras?.getString("y")?.toFloatOrNull()?:-1f) {body ->
                    writeResultAsync(result,body.put("schemaVersion",SCHEMA_VERSION).put("operation",method).put("requestId",requestId))
                }
            }
            "model_workspace_frame_hits" -> Handler(Looper.getMainLooper()).post {
                val host=(requireContext().applicationContext as SpatialApplication).graph.windowHost
                writeResultAsync(result,com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.frameHits(host,extras?.getString("windowId").orEmpty())
                    .put("schemaVersion",SCHEMA_VERSION).put("operation",method).put("requestId",requestId))
            }
            "model_workspace_desktop" -> {
                Handler(Looper.getMainLooper()).post {
                    val host=(requireContext().applicationContext as SpatialApplication).graph.windowHost
                    val command=com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.desktopCommand(host,extras)
                    writeResultAsync(result,com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.state(host)
                        .put("schemaVersion",SCHEMA_VERSION).put("operation",method).put("requestId",requestId)
                        .put("desktopCommand",command).put("accepted",command.optBoolean("accepted",false)))
                }
            }
            "model_workspace_state", "model_workspace_resize", "model_workspace_host_input" -> {
                Handler(Looper.getMainLooper()).post {
                    val host=(requireContext().applicationContext as SpatialApplication).graph.windowHost
                    val accepted=if(method=="model_workspace_host_input")com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.input(
                        host,extras?.getString("windowId").orEmpty(),extras?.getString("panelKey"),extras?.getString("x")?.toFloatOrNull()?:-1f,
                        extras?.getString("y")?.toFloatOrNull()?:-1f,extras?.getString("hover"))
                    else if(method=="model_workspace_resize")com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.resize(
                        host,extras?.getString("windowId").orEmpty(),extras?.getString("action").orEmpty(),
                        extras?.getString("width")?.toIntOrNull()?:0,extras?.getString("height")?.toIntOrNull()?:0)else true
                    writeResultAsync(result,com.zkwz.spatialstudio.windowhost.DebugModelWorkspace.state(host)
                        .put("schemaVersion",SCHEMA_VERSION).put("operation",method).put("requestId",requestId).put("accepted",accepted))
                }
            }
            "credential_keyring_state" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    val readiness = graph.launcher.prepareSessionCredentials()
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("readiness", readiness.name))
                }
            }
            "window-topology" -> {
                Handler(Looper.getMainLooper()).post {
                    (requireContext().applicationContext as SpatialApplication).graph.compositorHost.dumpTopology()
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "requested"))
                }
            }
            "session_recovery_probe" -> {
                val app = requireContext().applicationContext as SpatialApplication
                app.graph.appScope.launch(Dispatchers.IO) {
                    val supervisor = app.graph.supervisor
                    val before = supervisor.state.value
                    val guests = supervisor.guests.value.size
                    supervisor.onAppStartRecovery()
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("beforeState", before.name).put("afterState", supervisor.state.value.name)
                        .put("guestsBefore", guests).put("guestsAfter", supervisor.guests.value.size))
                }
            }
            "environment_preparation_state", "environment_preparation_retry", "environment_update_confirm", "environment_initialization_start" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    if (method == "environment_preparation_retry") graph.tools.rootfsInstall.prepareExisting()
                    if (method == "environment_update_confirm") {
                        val request = extras?.getLong("update_request", 0) ?: 0
                        require(request > 0) { "invalid update request" }
                        graph.tools.rootfsInstall.confirmUpdate(request)
                    }
                    if (method == "environment_initialization_start") {
                        // A cold-install gate must never authorize replacing an existing environment.
                        val workflow = graph.tools.rootfsInstall
                        if (!isInitializationGate() ||
                            graph.rootfsManager.currentState() != com.zkwz.spatialstudio.rootfs.RootfsState.ABSENT ||
                            workflow.snapshot.value.phase != com.zkwz.spatialstudio.content.tools.RootfsInstallPhase.IDLE) {
                            writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                                .put("operation", method).put("requestId", requestId).put("result", "rejected")
                                .put("reason", if (isInitializationGate()) "environment_not_empty" else "not_initialization_gate"))
                            return@launch
                        }
                        // The gate has no onboarding form. Use the same account setup as a fresh
                        // installation, with a one-off password that never leaves this process.
                        graph.rootfsManager.prepareNewAccount(
                            com.zkwz.spatialstudio.rootfs.NewGuestAccount.create("Tester", java.util.UUID.randomUUID().toString())
                        )
                        workflow.request()
                        workflow.confirm(workflow.snapshot.value.request)
                    }
                    val state = graph.tools.rootfsInstall.snapshot.value
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("phase", state.phase.name).put("running", state.running)
                        .put("updateRequest", state.request)
                        .put("updateSource", state.update?.source).put("updateTarget", state.update?.target)
                        .put("rootfsState", graph.rootfsManager.currentState().name)
                        .put("sessionState", graph.supervisor.state.value.name))
                }
            }
            "image_decoder_rejections" -> {
                val app = requireContext().applicationContext as SpatialApplication
                app.graph.appScope.launch(Dispatchers.IO) {
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("pixelCache", JSONObject(app.imageDecoder.pixelCacheStats()))
                        .put("rejections", JSONArray(app.imageDecoder.rejectionSnapshot().map { JSONObject(it) })))
                }
            }
            "file_browser_quick_access" -> {
                val app = requireContext().applicationContext as SpatialApplication
                val path = requireNotNull(extras?.getString("path"))
                val add = requireNotNull(extras.getString("add")).also { require(it in setOf("true", "false")) } == "true"
                app.editFileQuickAccess(path, add) { saved ->
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION).put("operation", method)
                        .put("requestId", requestId).put("result", if (saved) "ok" else "failed"))
                }
            }
            "files_ui_windows", "files_ui_state", "files_ui_capture", "files_ui_tap", "files_ui_input", "files_ui_key" -> {
                FileManagerWindowDebug.run(method, extras, result) { body ->
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                }
            }
            "media_ui_windows", "media_ui_capture", "media_ui_tap", "media_ui_hover", "media_ui_select", "media_ui_drag", "media_ui_path_input" -> {
                PlayerWindowDebug.run(method, extras, result) { body ->
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId))
                }
            }
            "management_windows", "management_capture", "management_tap", "management_swipe", "management_key", "management_settings", "management_home", "management_resize" -> {
                val app = requireContext().applicationContext as SpatialApplication
                ManagementWindowDebug.run(app, method, extras, result) { body ->
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId))
                }
            }
            "image_decoder_transport" -> {
                val app = requireContext().applicationContext as SpatialApplication
                app.graph.appScope.launch(Dispatchers.IO) {
                    val body = runCatching { ImageTransportGate.run(app, arg == "png") }.getOrElse {
                        JSONObject().put("result", "failed").put("reason", it.javaClass.simpleName)
                    }
                    writeResultAsync(result, body.put("operation", method).put("requestId", requestId).put("schemaVersion", SCHEMA_VERSION))
                }
            }
            "image_decoder_failures" -> {
                val app = requireContext().applicationContext as SpatialApplication
                app.graph.appScope.launch(Dispatchers.IO) {
                    val body = runCatching { ImageFailureGate.run(app) }.getOrElse {
                        JSONObject().put("result", "failed").put("reason", it.javaClass.simpleName)
                    }
                    writeResultAsync(result, body.put("operation", method).put("requestId", requestId).put("schemaVersion", SCHEMA_VERSION))
                }
            }
            "image_decoder_gate" -> {
                val app = requireContext().applicationContext as SpatialApplication
                app.graph.appScope.launch(Dispatchers.IO) {
                    val body = runCatching { ImageDecoderGate.run(app) }.getOrElse {
                        JSONObject().put("result", "failed").put("reason", it.javaClass.simpleName)
                    }
                    writeResultAsync(result, body.put("operation", method).put("requestId", requestId).put("schemaVersion", SCHEMA_VERSION))
                }
            }
            "minimize-window", "linux-task-state" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.Main.immediate) {
                    val record = graph.windowHost.registry.windows.value[id]
                    val revision = extras?.getInt("presentation_revision", record?.presentationRevision ?: -1) ?: -1
                    val requested = method == "minimize-window" && graph.windowHost.minimizeLinuxWindow(id, revision)
                    val body = com.zkwz.spatialstudio.windowhost.DebugWindowMinimize.state(graph.windowHost, id)
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok").put("requested", requested))
                }
            }
            "show-window" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.Main.immediate) {
                    val before = graph.windowHost.registry.windows.value[id]
                    val requested = graph.storeController.showWindow(id)
                    val focused = requested && kotlinx.coroutines.withTimeoutOrNull(3000) {
                        while (!DebugLinuxWindowCapture.hasWindowFocus(graph.windowHost, id)) {
                            kotlinx.coroutines.delay(50)
                        }
                        true
                    } == true
                    val after = graph.windowHost.registry.windows.value[id]
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("requested", requested).put("focused", focused)
                        .put("sameWindow", before != null && after?.windowId == before.windowId)
                        .put("sameGeneration", before != null && after?.generation == before.generation)
                        .put("samePeer", before != null && after?.peerPid == before.peerPid)
                        .put("sameTag", before != null && after?.tag == before.tag)
                        .put("feedback", graph.storeController.launchFeedback.value?.message ?: ""))
                }
            }
            "application_restart_state", "application_restart_request", "application_restart_cancel", "application_restart_confirm" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                val flow = graph.storeController.applicationRestart
                when (method) {
                    "application_restart_request" -> flow.request()
                    "application_restart_cancel" -> flow.cancel(extras?.getLong("restart_token") ?: 0)
                    "application_restart_confirm" -> flow.confirmSaved(extras?.getLong("restart_token") ?: 0)
                }
                val state = flow.snapshot.value
                writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                    .put("operation", method).put("requestId", requestId).put("result", "ok")
                    .put("phase", state.phase.name).put("restartToken", state.request)
                    .put("restartResult", state.result?.name ?: "")
                    .put("percent", graph.settings.snapshot.value.values.linuxFontSize.percent))
            }
            "touchpad_settings" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    val preferences = graph.settings.preferences()
                    val windows = kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                        DebugLinuxWindowCapture.touchpadState(graph.windowHost)
                    }
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("percent", preferences.linuxTouchpadScrollPercent).put("windows", windows))
                }
            }
            "touchpad-scroll" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                val x = extras?.getFloat(EXTRA_X, 0f) ?: 0f
                val y = extras?.getFloat(EXTRA_Y, 0f) ?: 0f
                val distance = extras?.getFloat("distance", 0f) ?: 0f
                require(distance.isFinite() && kotlin.math.abs(distance) <= 1000f)
                Handler(Looper.getMainLooper()).post {
                    val graph = (requireContext().applicationContext as SpatialApplication).graph
                    val accepted = DebugLinuxWindowCapture.touchpadScroll(graph.windowHost, id, x, y, distance)
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId)
                        .put("result", if (accepted) "ok" else "target_unavailable"))
                }
            }
            "input_method_settings" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                val selectedMethod = extras?.getString("mode")?.let { value ->
                    com.zkwz.spatialstudio.windowhost.LinuxInputMethod.entries.first { it.wireValue == value }
                }
                val builtin = extras?.getString("builtin") ?: com.zkwz.spatialstudio.windowhost.InputMethodSettings.DEFAULT_BUILTIN
                val scale = if (extras?.containsKey("scale_percent") == true) extras.getInt("scale_percent") else null
                graph.appScope.launch(Dispatchers.IO) {
                    var saved = true
                    if (selectedMethod != null) saved = graph.settings.saveLinuxInputMethod(selectedMethod, builtin).await()
                    if (scale != null) saved = graph.settings.saveLinuxInputMethodScalePercent(scale).await() && saved
                    val preferences = graph.settings.preferences()
                    val output = JSONObject().put("schemaVersion", SCHEMA_VERSION).put("requestId",requestId).put("operation",method)
                        .put("result",if(saved) "ok" else "rejected")
                        .put("mode",preferences.linuxInputMethod.wireValue).put("builtin",preferences.linuxBuiltinInputMethod)
                        .put("scalePercent",preferences.linuxInputMethodScalePercent)
                        .put("systemSelectable",com.zkwz.spatialstudio.windowhost.InputMethodSettings.isAllowed(preferences.linuxKeyboardMode,com.zkwz.spatialstudio.windowhost.LinuxInputMethod.SYSTEM))
                        .put("builtinSelectable",com.zkwz.spatialstudio.windowhost.InputMethodSettings.isAllowed(preferences.linuxKeyboardMode,com.zkwz.spatialstudio.windowhost.LinuxInputMethod.BUILTIN))
                        .put("englishSelectable",com.zkwz.spatialstudio.windowhost.InputMethodSettings.isAllowed(preferences.linuxKeyboardMode,com.zkwz.spatialstudio.windowhost.LinuxInputMethod.ENGLISH))
                    writeResultAsync(result,output)
                }
            }
            "chinese_ime_focus_test", "chinese_ime_hardware_test", "chinese_ime_space_test", "chinese_ime_type_test", "chinese_ime_commit_test", "chinese_ime_state", "chinese_ime_choose_first", "chinese_ime_toggle", "capture-chinese-ime" -> {
                val id = WindowId(requireWindowId(extras?.getString("window_id")))
                Handler(Looper.getMainLooper()).post {
                    val host = (requireContext().applicationContext as SpatialApplication).graph.windowHost
                    val compositor = (requireContext().applicationContext as SpatialApplication).graph.compositorHost
                    val output = when (method) {
                        "chinese_ime_state" -> DebugLinuxWindowCapture.chineseState(host, id).put("result", "ok").also { result ->
                            compositor.qtEditorStatus(id).forEach { (key, value) -> result.put(key, value) }
                        }
                        "chinese_ime_focus_test" -> {
                            compositor.onFocus(id, true)
                            JSONObject().put("result", "ok")
                        }
                        "chinese_ime_hardware_test", "chinese_ime_space_test" -> {
                            val active = compositor.qtEditorStatus(id)["qtMatched"] == true
                            val scans = if (method == "chinese_ime_space_test") listOf(57) else listOf(49, 23, 35, 30, 24)
                            if (active) for (scan in scans) {
                                compositor.onKey(id, scan, true, android.os.SystemClock.uptimeMillis())
                                compositor.onKey(id, scan, false, android.os.SystemClock.uptimeMillis())
                            }
                            JSONObject().put("result", if (active) "ok" else "target_unavailable")
                        }
                        "capture-chinese-ime" -> DebugLinuxWindowCapture.captureChineseCandidate(requireContext(), host, id, requestId)
                        else -> {
                            val accepted = when(method) {
                                "chinese_ime_type_test" -> DebugLinuxWindowCapture.typeChineseFixture(host,id)
                                "chinese_ime_commit_test" -> DebugLinuxWindowCapture.commitChineseFixture(host,id)
                                "chinese_ime_toggle" -> DebugLinuxWindowCapture.toggleChineseLanguage(host,id)
                                else -> DebugLinuxWindowCapture.selectFirstChineseCandidate(host,id)
                            }
                            JSONObject().put("result", if (accepted) "ok" else "target_unavailable")
                        }
                    }
                    writeResultAsync(result, output.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                }
            }
            "keyboard_control_test", "keyboard_shortcut_click", "keyboard_shortcut_close" -> {
                val id = WindowId(requireNotNull(extras?.getString("window_id")))
                Handler(Looper.getMainLooper()).post {
                    val graph = (requireContext().applicationContext as SpatialApplication).graph
                    val accepted = when (method) {
                        "keyboard_shortcut_click" -> DebugLinuxWindowCapture.openPcKeyboard(graph.windowHost, id)
                        "keyboard_shortcut_close" -> DebugLinuxWindowCapture.hidePcKeyboard(graph.windowHost, id)
                        else -> DebugLinuxWindowCapture.pcKeyboardControls(graph.windowHost, id)
                    }
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId)
                        .put("result", if (accepted) "ok" else "target_unavailable"))
                }
            }
            "host_pc_editor_test" -> {
                Handler(Looper.getMainLooper()).post {
                    com.zkwz.spatialstudio.windowhost.DebugHandProtection.testHostEditor(requireNotNull(extras).getInt("root_id")) { body ->
                        writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                    }
                }
            }
            "drag_scroll_settings" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    fun boolean(key: String): Boolean? = extras?.getString(key)?.let { require(it == "true" || it == "false"); it == "true" }
                    boolean("provided")?.let { check(graph.settings.saveWindowDragScroll(it).await()) }
                    if (extras?.getString("reload") == "true") graph.settings.reload()
                    val values = graph.settings.preferences()
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION).put("operation", method)
                        .put("requestId", requestId).put("result", "ok").put("enabled", values.windowDragScroll))
                }
            }
            "side_panel_capture" -> {
                Handler(Looper.getMainLooper()).post {
                    val body = com.zkwz.spatialstudio.windowhost.DebugHandProtection.capturePanel(requireContext(),
                        requireNotNull(extras).getInt("root_id"), requestId)
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                }
            }
            "drag_scroll_gesture" -> {
                val data = requireNotNull(extras)
                val x = requireNotNull(data.getString("x")).toFloat()
                val y = requireNotNull(data.getString("y")).toFloat()
                val dx = (data.getString("dx") ?: "0").toFloat()
                val dy = (data.getString("dy") ?: "0").toFloat()
                require(listOf(x, y, dx, dy).all { it.isFinite() && kotlin.math.abs(it) <= 8192f })
                Handler(Looper.getMainLooper()).post {
                    val accepted = com.zkwz.spatialstudio.windowhost.DebugDragScroll.gesture(data.getString("window_id") ?: "",
                        data.getString("source") ?: "", x, y, dx, dy, data.getString("cancel") == "true")
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION).put("operation", method)
                        .put("requestId", requestId).put("result", if (accepted) "ok" else "target_unavailable"))
                }
            }
            "side_panel_transition" -> {
                Handler(Looper.getMainLooper()).post {
                    com.zkwz.spatialstudio.windowhost.DebugHandProtection.tracePanel(requireNotNull(extras).getInt("root_id")) { body ->
                        writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                    }
                }
            }
            "hand_protection_test", "hand_protection_state", "hand_protection_click", "hand_protection_pointer", "side_panel_hover", "host_pc_key", "host_pc_focus_path", "host_pc_close" -> {
                Handler(Looper.getMainLooper()).post {
                    val body = when (method) {
                        "side_panel_hover" -> JSONObject().put("result", if (com.zkwz.spatialstudio.windowhost.DebugHandProtection.hoverPanel(
                            requireNotNull(extras).getInt("root_id"), extras.getString("action") ?: "move",
                            extras.getString("x")?.toFloatOrNull() ?: 0f, extras.getString("y")?.toFloatOrNull() ?: 0f)) "ok" else "unavailable")
                        "hand_protection_test" -> com.zkwz.spatialstudio.windowhost.DebugHandProtection.test()
                        "host_pc_focus_path" -> JSONObject().put("result",
                            if (com.zkwz.spatialstudio.windowhost.DebugHandProtection.focusHostPath(requireNotNull(extras).getString("window_id") ?: "")) "ok" else "unavailable")
                        "host_pc_close" -> JSONObject().put("result",
                            if (com.zkwz.spatialstudio.windowhost.DebugHandProtection.closeHostKeyboard(requireNotNull(extras).getInt("root_id"))) "ok" else "unavailable")
                        "host_pc_key" -> JSONObject().put("result",
                            if (com.zkwz.spatialstudio.windowhost.DebugHandProtection.hostPcKey(requireNotNull(extras).getInt("root_id"),
                                extras.getInt("vk"), extras.getInt("kind"))) "ok" else "rejected")
                        "hand_protection_pointer" -> JSONObject().put("result",
                            if (com.zkwz.spatialstudio.windowhost.DebugHandProtection.pointer(requireNotNull(extras).getInt("root_id"),
                                extras.getString("source") ?: "")) "ok" else "target_unavailable")
                        "hand_protection_click" -> JSONObject().put("result",
                            if (com.zkwz.spatialstudio.windowhost.DebugHandProtection.click(requireNotNull(extras).getInt("root_id"), extras.getString("button"), extras.getString("direct") == "true", extras.getString("mouse") == "true")) "ok" else "target_unavailable")
                        else -> JSONObject().put("result", "ok")
                    }
                    body.put("windows", com.zkwz.spatialstudio.windowhost.DebugHandProtection.states())
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                }
            }
            "translation_ui" -> {
                val app = requireContext().applicationContext as SpatialApplication
                val id = WindowId(checkNotNull(extras?.getString("window_id")))
                val operation = extras?.getString("action") ?: "state"
                Handler(Looper.getMainLooper()).post {
                    val body = runCatching { com.zkwz.spatialstudio.windowhost.DebugTranslation.run(app.graph.windowHost, id, operation, result.parentFile!!, requestId) }
                        .getOrElse { JSONObject().put("result", "error").put("reason", it.javaClass.simpleName) }
                    writeResultAsync(result, body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId))
                }
            }
            "screenshot_settings" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                val enabled = extras?.getString("enabled")?.let { require(it in setOf("true", "false")); it == "true" }
                val reset = extras?.getString("reset") == "true"
                val action = extras?.getString("action")?.let { com.zkwz.spatialstudio.windowhost.ScreenshotShortcutAction.valueOf(it) }
                val binding = extras?.getString("binding")
                val chord = binding?.takeIf { it.isNotEmpty() }?.let { checkNotNull(com.zkwz.spatialstudio.windowhost.KeyboardShortcut.parse(it.replace(',', ':'))) }
                graph.appScope.launch(Dispatchers.IO) {
                    val saved = (enabled == null || graph.settings.saveScreenshotEnabled(enabled).await()) &&
                        (!reset || graph.settings.resetScreenshotShortcuts().await()) &&
                        (action == null || graph.settings.saveScreenshotShortcut(action,chord).await())
                    val value = graph.settings.preferences().screenshot
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION).put("operation", method)
                        .put("requestId", requestId).put("result", if(saved) "ok" else "error")
                        .put("enabled",value.enabled).put("capture",value.capture?.wireValue ?: JSONObject.NULL)
                        .put("pin",value.pin?.wireValue ?: JSONObject.NULL).put("closeAll",value.closeAll?.wireValue ?: JSONObject.NULL))
                }
            }
            "hand_protection_settings" -> {
                val enabled = extras?.getString("enabled")?.let { when (it) {
                    "true" -> true; "false" -> false; else -> error("invalid protection preference")
                } }
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    val saved = enabled == null || graph.settings.saveWindowHandProtection(enabled).await()
                    val prefs = graph.settings.preferences()
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION).put("operation", method)
                        .put("requestId", requestId).put("result", if (saved) "ok" else "error").put("enabled", prefs.windowHandProtection))
                }
            }
            "keyboard_settings" -> {
                val mode = extras?.getString("mode")?.let { value ->
                    com.zkwz.spatialstudio.windowhost.LinuxKeyboardMode.entries.firstOrNull { it.wireValue == value }
                        ?: error("invalid keyboard mode")
                }
                val value = extras?.getString("show_on_click")?.let {
                    when (it) { "true" -> true; "false" -> false; else -> error("invalid keyboard preference") }
                }
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    val saved = if (mode != null) graph.settings.saveLinuxKeyboardMode(mode).await()
                        else value == null || graph.settings.saveLinuxSoftKeyboardOnClick(value).await()
                    val preferences = graph.settings.preferences()
                    val windows = kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
                        DebugLinuxWindowCapture.keyboardState(graph.windowHost)
                    }
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId)
                        .put("result", if (saved) "ok" else "error")
                        .put("showOnClick", preferences.linuxSoftKeyboardOnClick)
                        .put("mode", preferences.linuxKeyboardMode.wireValue)
                        .put("unsupported", graph.settings.keyboardUnsupported.value).put("windows", windows))
                }
            }
            "font_settings" -> {
                val size = extras?.getString("font_size")?.let { value ->
                    GuestFontSize.entries.firstOrNull { it.name == value } ?: error("invalid font size")
                }
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    val body = JSONObject().put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId)
                    try {
                        val saved = size == null || graph.settings.setLinuxFontSize(size)
                        val preferences = graph.settings.preferences()
                        body.put("result", if (saved) "ok" else "error")
                            .put("fontSize", preferences.linuxFontSize.name)
                            .put("percent", preferences.linuxFontSize.percent)
                            .put("writable", graph.settings.snapshot.value.writable)
                    } catch (_: Exception) { body.put("result", "error") }
                    writeResultAsync(result, body)
                }
            }
            "clipboard_contract" -> {
                Handler(Looper.getMainLooper()).post {
                    val context = requireContext()
                    val body = JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId)
                    try {
                        val bridge = com.zkwz.spatialstudio.windowhost.ClipboardBridge
                        val plain = android.content.ClipData.newPlainText("test", "clipboard regression 中文")
                        val uri = android.content.ClipData.newRawUri("test", Uri.parse("content://clipboard-regression.invalid/file"))
                        // Advertised text MIME still must not cause URI dereferencing.
                        val textUri = android.content.ClipData("test", arrayOf("text/plain"), android.content.ClipData.Item(Uri.parse("content://clipboard-regression.invalid/text")))
                        val intent = android.content.ClipData.newIntent("test", android.content.Intent("clipboard.regression"))
                        val originated = android.content.ClipData.newPlainText("test", "loop")
                        originated.description.extras = android.os.PersistableBundle().apply { putBoolean(bridge.ORIGIN_EXTRA, true) }
                        val checks = JSONObject()
                            .put("plain_text", bridge.textForGuest(plain) == "clipboard regression 中文")
                            .put("uri_ignored", bridge.textForGuest(uri) == null)
                            .put("text_mime_uri_ignored", bridge.textForGuest(textUri) == null)
                            .put("intent_ignored", bridge.textForGuest(intent) == null)
                            .put("origin_ignored", bridge.textForGuest(originated) == null)
                            .put("oversized_ignored", bridge.textForGuest(android.content.ClipData.newPlainText("test", "a".repeat(bridge.MAX_TEXT_BYTES + 1))) == null)
                        body.put("checks", checks).put("result", if (checks.keys().asSequence().all { checks.getBoolean(it) }) "ok" else "error")
                        val manager = context.getSystemService(android.content.ClipboardManager::class.java)
                        val current = manager?.primaryClip
                        body.put("currentAvailable", current != null).put("currentItems", current?.itemCount ?: 0)
                        if (current != null && current.itemCount > 0) {
                            val item = current.getItemAt(0)
                            body.put("currentHasUri", item.uri != null).put("currentHasIntent", item.intent != null)
                                .put("currentInlineChars", item.text?.length ?: 0)
                                .put("currentAccepted", bridge.textForGuest(current) != null)
                        }
                    } catch (_: Exception) { body.put("result", "error") }
                    writeResultAsync(result, body)
                }
            }
            "ime_connection_test" -> {
                Handler(Looper.getMainLooper()).post {
                    val body = try { DebugImeConnectionTest.run(requireContext()) }
                    catch (_: Exception) { JSONObject().put("result", "error") }
                    body.put("schemaVersion", SCHEMA_VERSION).put("operation", method).put("requestId", requestId)
                    writeResultAsync(result, body)
                }
            }
            "file_access_state", "file_access_settings" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                Handler(Looper.getMainLooper()).post {
                    if (method == "file_access_settings") graph.fileAccess.requestAccess()
                    else graph.fileAccess.refresh()
                    val state = graph.fileAccess.snapshot.value
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId).put("result", "ok")
                        .put("granted", state.granted).put("feedback", state.message ?: ""))
                }
            }
            "app_center_request_install", "app_center_capability_state", "app_center_capability_confirm",
            "environment_wine_request" -> {
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                graph.appScope.launch(Dispatchers.IO) {
                    val body = JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId)
                    try {
                        val controller = graph.storeController
                        val workflow = checkNotNull(controller.additionalCapabilities)
                        if (method == "environment_wine_request") {
                            // Exercise the normal confirmation and installer in the isolated
                            // gate without continuing into a third-party application install.
                            check(isInitializationGate())
                            val target = requireContext().assets.open("wine-patches/downloads.json").bufferedReader().use {
                                JSONObject(it.readText()).getJSONObject("selection").getString("targetVersion")
                            }
                            workflow.checkAndRequest(
                                listOf(com.zkwz.spatialstudio.pkgman.CapabilityRequirement("wine", target)),
                                appName = "Wine", appId = "wine",
                            )
                        }
                        if (method == "app_center_request_install") {
                            val appId = requireNotNull(extras?.getString("app_id"))
                            require(com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.any { it.appId == appId })
                            val item = graph.catalog.store.value.discover.single { it.appId == appId }
                            require(item.action == com.zkwz.spatialstudio.catalog.StoreAction.INSTALL)
                            controller.requestInstall(item)
                        }
                        if (method == "app_center_capability_confirm") {
                            val request = requireNotNull(extras?.getString("capability_request")).toLong()
                            val state = workflow.snapshot.value
                            check(state.request == request && state.phase in setOf(
                                com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase.CONFIRMATION,
                                com.zkwz.spatialstudio.content.tools.CapabilityInstallPhase.FAILED))
                            workflow.confirm(request)
                        }
                        val state = workflow.snapshot.value
                        body.put("result", "ok").put("capabilityRequest", state.request)
                            .put("capabilityPhase", state.phase.name).put("running", state.running)
                            .put("applicationName", state.appName)
                            .put("applicationId", state.appId)
                            .put("currentVersions", JSONObject(state.currentVersions.mapValues { it.value ?: JSONObject.NULL }))
                            .put("requirements", JSONArray(state.requirements.map { row ->
                                JSONObject().put("capability", row.capability).put("minVersion", row.minVersion)
                            })).put("progressStage", state.progress.stage.name)
                            .put("txPhase", controller.tx.value.phase)
                    } catch (failure: Exception) {
                        body.put("result", "failed").put("reason", failure.javaClass.simpleName)
                    }
                    writeResultAsync(result, body)
                }
            }
            "app_center_refresh", "app_center_icon_audit", "app_center_install", "app_center_update", "app_center_remove", "app_center_state", "app_center_open", "app_center_open_twice" -> {
                val appId = extras?.getString("app_id") ?: "org.xfce.mousepad"
                val graph = (requireContext().applicationContext as SpatialApplication).graph
                require(com.zkwz.spatialstudio.pkgman.CandidateProfiles.all.any { it.appId == appId } ||
                    (method == "app_center_open" && graph.catalog.store.value.installed.any { it.appId == appId }))
                graph.appScope.launch(Dispatchers.IO) {
                    val body = JSONObject().put("schemaVersion",1).put("operation",method).put("requestId",requestId)
                    try {
                        val controller = graph.storeController
                        when (method) {
                            "app_center_refresh", "app_center_icon_audit" -> controller.refreshCatalogNow()
                            "app_center_install", "app_center_update" -> {
                                val item = graph.catalog.store.value.discover.single { it.appId == appId }
                                if (method == "app_center_update") {
                                    require(graph.catalog.store.value.installed.any { it.desktopId == item.desktopId })
                                    // Explicit Debug maintenance uses the same per-app plan/commit pipeline.
                                    // libalpm resolves installed dependencies from the prepared bundles.
                                    controller.requestInstall(item.copy(action = com.zkwz.spatialstudio.catalog.StoreAction.INSTALL))
                                } else {
                                    require(item.action == com.zkwz.spatialstudio.catalog.StoreAction.INSTALL) { "Application is already installed; use app_center_update" }
                                    controller.requestInstall(item)
                                }
                                withTimeout(1_200_000) { controller.tx.first { it.phase in setOf("Completed", "Failed", "RecoveryRequired", "Cancelled", "PostProcessingFailed", "InstallRepairConfirmation", "LockRepairConfirmation", "LockRepairFailed", "LockRepaired", "DownloadRepairConfirmation") } }
                            }
                            "app_center_remove" -> {
                                val item = graph.catalog.store.value.installed.single { it.appId == appId }
                                controller.requestRemove(item)
                                withTimeout(180_000) { controller.tx.first { it.phase in setOf("Completed", "Failed", "RecoveryRequired", "Cancelled", "PostProcessingFailed", "InstallRepairConfirmation", "LockRepairConfirmation", "LockRepairFailed", "LockRepaired", "DownloadRepairConfirmation") } }
                            }
                            "app_center_open", "app_center_open_twice" -> {
                                val item = graph.catalog.store.value.installed.single { it.appId == appId }
                                val task = controller.open(item)
                                if (method == "app_center_open_twice") {
                                    body.put("startingDuring", item.desktopId in controller.startingApps.value)
                                    val duplicate = controller.open(item).await()
                                    body.put("duplicateBusy", duplicate == com.zkwz.spatialstudio.content.store.StoreLaunchResult.Rejected(com.zkwz.spatialstudio.content.store.StoreLaunchResult.Reason.BUSY))
                                }
                                val outcome = withTimeout(1_200_000) { task.await() }
                                body.put("startingAfter", item.desktopId in controller.startingApps.value)
                                body.put("launchResult",when(outcome) {
                                    is com.zkwz.spatialstudio.content.store.StoreLaunchResult.Rejected -> "Rejected:${outcome.reason}"
                                    is com.zkwz.spatialstudio.content.store.StoreLaunchResult.HostWindow -> "HostWindow:${outcome.windowId.raw}"
                                    is com.zkwz.spatialstudio.content.store.StoreLaunchResult.Command -> "Command:${outcome.outcome.javaClass.simpleName}"
                                })
                            }
                        }
                        val state=controller.tx.value
                        val catalog=graph.catalog.store.value
                        body.put("clientVersion", catalog.clientVersion)
                        body.put("catalogVersion", catalog.catalogVersion)
                            .put("recommendationOrder", JSONArray(catalog.recommendationOrder))
                            .put("libraryItems", JSONArray(com.zkwz.spatialstudio.catalog.StoreLibrary.items(catalog).map { item ->
                                JSONObject().put("desktopId", item.desktopId).put("id", item.id)
                                    .put("category", item.storeCategory.name).put("action", item.action.name)
                                    .put("source", item.source.name)
                                    .put("installed", item.installed)
                                    .put("openFromCenter", item.openFromCenter).put("launchable", item.launchable)
                            }))
                        body.put("allItems", JSONArray(com.zkwz.spatialstudio.catalog.StoreLibrary.filter(catalog, "", com.zkwz.spatialstudio.catalog.StoreCategory.ALL).map { it.desktopId }))
                        body.put("otherItems", JSONArray(com.zkwz.spatialstudio.catalog.StoreLibrary.filter(catalog, "", com.zkwz.spatialstudio.catalog.StoreCategory.OTHER).map { it.desktopId }))
                        body.put("installedItems", JSONArray(catalog.installed.map { item ->
                            val row = JSONObject().put("appId",item.appId).put("desktopId",item.desktopId)
                                .put("name",item.name).put("iconRefCount",item.iconRefs.size)
                                .put("summary", item.summary).put("description", item.description).put("version", item.version ?: JSONObject.NULL)
                                .put("softwareVersion", item.softwareVersion ?: JSONObject.NULL)
                                .put("usageInstructions", item.usageInstructions).put("notice", item.notice)
                            if (method == "app_center_icon_audit") {
                                val resources = requireContext().resources
                                val bundled = if (item.source == com.zkwz.spatialstudio.catalog.StoreSource.LOCAL) null
                                    else com.zkwz.spatialstudio.content.store.bundledStoreIcon(item.desktopId)
                                if (bundled != null) {
                                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                    android.graphics.BitmapFactory.decodeResource(resources,bundled,bounds)
                                    val drawable = requireContext().getDrawable(bundled)!!
                                    val canvasBitmap = android.graphics.Bitmap.createBitmap(256,256,android.graphics.Bitmap.Config.ARGB_8888)
                                    drawable.setBounds(0,0,256,256)
                                    drawable.draw(android.graphics.Canvas(canvasBitmap))
                                    val pixels = IntArray(256*256)
                                    canvasBitmap.getPixels(pixels,0,256,0,0,256,256)
                                    row.put("iconSource","apk").put("iconResource",resources.getResourceEntryName(bundled))
                                        .put("iconWidth", if (bounds.outWidth > 0) bounds.outWidth else drawable.intrinsicWidth)
                                        .put("iconHeight",if (bounds.outHeight > 0) bounds.outHeight else drawable.intrinsicHeight)
                                        .put("iconDistinctPixels",pixels.toSet().size)
                                    canvasBitmap.recycle()
                                } else {
                                    val file = controller.resolveIconFile(item)
                                    val directoryIcon = item.iconPngBase64?.let { controller.iconDecoder.decodeDirectory(it, 128) }
                                    val bitmap = directoryIcon ?: file?.let { controller.iconDecoder.decodeFile(it,controller.iconCacheKey(item,it)) }
                                    row.put("iconSource",when { directoryIcon != null -> "ota"; bitmap != null -> "desktop"; else -> "generic" })
                                        .put("iconWidth",bitmap?.width ?: 0).put("iconHeight",bitmap?.height ?: 0)
                                }
                            }
                            row
                        }))
                        body.put("discoverItems", JSONArray(catalog.discover.map { item ->
                            JSONObject().put("appId", item.appId).put("desktopId", item.desktopId)
                                .put("summary", item.summary).put("description", item.description).put("version", item.version ?: JSONObject.NULL)
                                .put("softwareVersion", item.softwareVersion ?: JSONObject.NULL)
                                .put("usageInstructions", item.usageInstructions)
                        }))
                        body.put("result","ok").put("phase",state.phase).put("error",state.error)
                            .put("reindexFailed",state.reindexFailed).put("catalogAvailable",catalog.catalogAvailable)
                            .put("catalogError",catalog.catalogError).put("discoverCount",catalog.discover.size)
                            .put("installedCount",catalog.installed.size)
                            .put("installedApps",org.json.JSONArray(catalog.installed.map { it.appId }))
                            .put("mousepadInstalled",catalog.installed.any { it.appId == "org.xfce.mousepad" })
                            .put("appId",appId).put("appInstalled",catalog.installed.any { it.appId == appId })
                            .put("chromiumInstalled",catalog.installed.any { it.appId == "chromium" })
                            .put("terminalInstalled",catalog.installed.any { it.appId == "com.zkwz.spatialstudio.terminal" && it.installed && it.action == com.zkwz.spatialstudio.catalog.StoreAction.OPEN })
                            .put("terminalInstallable",catalog.discover.any { it.appId == "com.zkwz.spatialstudio.terminal" && it.installable })
                        state.plan?.let { plan -> body.put("adds",plan.adds.size).put("upgrades",plan.upgrades.size)
                            .put("removes",plan.removes.size).put("downloadBytes",plan.downloadBytes) }
                    } catch (_: Exception) { body.put("result","error") }
                    writeResultAsync(result,body)
                }
            }

            "shared_perf_state" -> Handler(Looper.getMainLooper()).post {
                val host = (requireContext().applicationContext as SpatialApplication).graph.windowHost
                writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                    .put("requestId", requestId).put("operation", method)
                    .put("shared", DebugLinuxWindowCapture.sharedPerfState(host)))
            }
            METHOD_LIST_WINDOWS -> listWindows(requestId, result)
            METHOD_BEGIN_STOP, METHOD_FINISH_STOP, METHOD_CONFIRM_STOP, METHOD_REQUEST_STOP -> {
                val token = extras?.getLong("stop_token", 0) ?: 0
                val stopped = extras?.getBoolean("stopped", false) ?: false
                if (method == METHOD_FINISH_STOP) require(token > 0) { "invalid stop token" }
                val app = requireContext().applicationContext as SpatialApplication
                app.graph.appScope.launch(Dispatchers.IO) {
                    val body = JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("operation", method).put("requestId", requestId)
                    try {
                        if (method == METHOD_BEGIN_STOP) body.put("stopToken", app.graph.compositorHost.beginSessionStop())
                        else if (method == METHOD_FINISH_STOP) app.graph.compositorHost.finishSessionStop(token, stopped)
                        else if (method == METHOD_REQUEST_STOP) {
                            app.graph.storeController.sessionStop.request()
                            body.put("stopRequest", app.graph.storeController.sessionStop.snapshot.value.request)
                        } else {
                            val workflow = app.graph.storeController.sessionStop
                            workflow.request()
                            val request = workflow.snapshot.value.request
                            workflow.confirm(request)
                            val state = withTimeout(20_000) {
                                workflow.snapshot.first { it.request == request &&
                                    (it.result != null || it.phase == com.zkwz.spatialstudio.content.tools.SessionStopPhase.FAILED) }
                            }
                            body.put("stopResult", state.result?.name ?: "FAILED")
                        }
                        body.put("result", "ok")
                    } catch (_: Exception) { body.put("result", "error") }
                    writeResultAsync(result, body)
                }
            }
            METHOD_OBSERVE_WINDOWS -> {
                Thread({
                    val app = requireContext().applicationContext as SpatialApplication
                    val observation = app.graph.compositorHost.observeWindowsForStop()
                    val registered = app.graph.windowHost.registry.windows.value.values.count {
                        it.contentSource == com.zkwz.spatialstudio.windowhost.WindowContentSource.LINUX &&
                            it.state != com.zkwz.spatialstudio.windowhost.WindowState.CLOSED
                    }
                    writeResultAsync(result, JSONObject()
                        .put("schemaVersion", SCHEMA_VERSION).put("operation", method)
                        .put("requestId", requestId).put("result", "ok")
                        .put("nativeObservation", observation.name).put("registeredLinuxWindows", registered))
                }, "device-debug-observation").start()
            }
            "recreate-window-activity" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                Handler(Looper.getMainLooper()).post {
                    val app = requireContext().applicationContext as SpatialApplication
                    val completed: (Boolean) -> Unit = { ready ->
                        writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                            .put("operation", method).put("requestId", requestId)
                            .put("result", if (ready) "ok" else "target_unavailable")
                            .put("surfaceRecreated", ready))
                    }
                    if (!DebugLinuxWindowCapture.recreateActivity(app.graph.windowHost, id, completed)) completed(false)
                }
            }
            "screenshot-pin-capture", "screenshot-size-capture", "screenshot-tooltip-capture" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                Handler(Looper.getMainLooper()).post {
                    val app = requireContext().applicationContext as SpatialApplication
                    val done: (JSONObject) -> Unit = { body ->
                        writeResultAsync(result, body.put("requestId", requestId).put("schemaVersion", SCHEMA_VERSION))
                    }
                    when (method) {
                        "screenshot-pin-capture" -> com.zkwz.spatialstudio.windowhost.DebugScreenshot.capturePin(app, app.graph.windowHost, id, requestId, done)
                        "screenshot-size-capture" -> com.zkwz.spatialstudio.windowhost.DebugScreenshot.captureSizeBadge(app, app.graph.windowHost, id, requestId, done)
                        else -> com.zkwz.spatialstudio.windowhost.DebugScreenshot.captureTooltip(app, app.graph.windowHost, id, requestId, done)
                    }
                }
            }
            "screenshot-state", "screenshot-action", "screenshot-snap-fixture" -> {
                val action = extras?.getString("input").orEmpty()
                val id = if (method == "screenshot-snap-fixture") null else WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                Handler(Looper.getMainLooper()).post {
                    val host = (requireContext().applicationContext as SpatialApplication).graph.windowHost
                    val data = when (method) {
                        "screenshot-state" -> com.zkwz.spatialstudio.windowhost.DebugScreenshot.state(host, checkNotNull(id))
                        "screenshot-action" -> JSONObject().put("requested", com.zkwz.spatialstudio.windowhost.DebugScreenshot.action(host, checkNotNull(id), action))
                            .put("state",com.zkwz.spatialstudio.windowhost.DebugScreenshot.state(host, checkNotNull(id)))
                        else -> com.zkwz.spatialstudio.windowhost.DebugScreenshot.snapFixture()
                    }
                    writeResultAsync(result, data.put("schemaVersion", SCHEMA_VERSION).put("requestId", requestId).put("result", "ok"))
                }
            }
            "screenshot-back-pair" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                val target = WindowId(requireWindowId(extras?.getString("return_window") ?: id.raw))
                Handler(Looper.getMainLooper()).post {
                    val host = (requireContext().applicationContext as SpatialApplication).graph.windowHost
                    DebugLinuxWindowCapture.screenshotBackPair(host, id, target) { delivered ->
                        writeResultAsync(result, JSONObject().put("requestId", requestId).put("result", "ok").put("delivered", delivered))
                    }
                }
            }
            "window-screenshot-input" -> {
                val id = WindowId(requireWindowId(extras?.getString(EXTRA_WINDOW_ID)))
                val operation = extras?.getString("input") ?: "start"
                require(operation in setOf("start", "cancel", "enter", "down", "move", "up", "hover", "drag-fixture", "preview-drag-fixture", "annotation-fixture", "tap-fixture", "select-fixture", "left-edge-fixture", "double-tap-fixture", "pin-wheel-up", "pin-wheel-down", "pin-wheel-horizontal", "back", "platform-back", "f1", "f3", "shift-f3", "ctrl-c", "ctrl-s"))
                val x = extras?.getFloat(EXTRA_X, 0f) ?: 0f
                val y = extras?.getFloat(EXTRA_Y, 0f) ?: 0f
                Handler(Looper.getMainLooper()).post {
                    val graph = (requireContext().applicationContext as SpatialApplication).graph
                    val accepted = DebugLinuxWindowCapture.screenshotInput(graph.windowHost, id, operation, x, y)
                    writeResultAsync(result, JSONObject().put("schemaVersion", SCHEMA_VERSION)
                        .put("requestId", requestId).put("operation", method)
                        .put("result", if (accepted) "ok" else "target_unavailable")
                        .put("active", com.zkwz.spatialstudio.windowhost.DebugScreenshot.state(graph.windowHost, id).optBoolean("active")))
                }
            }
            METHOD_CAPTURE_WINDOW, "capture-window-ui" -> {
                val windowId = requireWindowId(extras?.getString(EXTRA_WINDOW_ID))
                captureWindow(requestId, windowId, result, method == "capture-window-ui")
            }
            METHOD_CLICK_WINDOW -> {
                val windowId = requireWindowId(extras?.getString(EXTRA_WINDOW_ID))
                val x = extras.getFiniteFloat(EXTRA_X)
                val y = extras.getFiniteFloat(EXTRA_Y)
                val button = extras?.getInt(EXTRA_BUTTON, BTN_LEFT) ?: BTN_LEFT
                require(button in 1..0x2ff) { "invalid button" }
                clickWindow(requestId, windowId, x, y, button, result)
            }
            else -> throw IllegalArgumentException("unsupported debug method: $method")
        }
        return Bundle().apply {
            putBoolean("accepted", true)
            putString("result_path", relativePath(result))
        }
    }

    private fun listWindows(requestId: String, result: File) {
        Handler(Looper.getMainLooper()).post {
            val app = requireContext().applicationContext as SpatialApplication
            val windows = DebugLinuxWindowCapture.targets(app.graph.windowHost)
            writeResultAsync(
                result,
                JSONObject()
                    .put("schemaVersion", SCHEMA_VERSION)
                    .put("operation", METHOD_LIST_WINDOWS)
                    .put("requestId", requestId)
                    .put("result", "ok")
                    .put("pid", Process.myPid())
                    .put(
                        "windows",
                        JSONArray().apply {
                            windows.forEach { window ->
                                put(
                                    JSONObject()
                                        .put("windowId", window.windowId)
                                        .put("title", window.title)
                                        .put("appId", window.appId)
                                        .put("state", window.state)
                                        .put("visibility", window.visibility)
                                        .put("width", window.width)
                                        .put("height", window.height)
                                        .put("surfaceValid", window.surfaceValid)
                                        .put("displayLabel", window.displayLabel)
                                        .put("nameSource", window.nameSource)
                                        .put("peerPid", window.peerPid)
                                        .put("contentReady", window.contentReady),
                                )
                            }
                        },
                    ),
            )
        }
    }

    private fun captureWindow(requestId: String, windowId: String, result: File, captureUi: Boolean = false) {
        Handler(Looper.getMainLooper()).post {
            val app = requireContext().applicationContext as SpatialApplication
            val target = DebugLinuxWindowCapture.targets(app.graph.windowHost)
                .firstOrNull { it.windowId == windowId }
            if (target == null || !target.surfaceValid) {
                writeErrorAsync(
                    result,
                    METHOD_CAPTURE_WINDOW,
                    requestId,
                    windowId,
                    "target_unavailable",
                )
                return@post
            }
            val started = DebugLinuxWindowCapture.capture(
                requireContext().applicationContext,
                app.graph.windowHost,
                WindowId(windowId),
                requestId,
                onComplete = { output ->
                if (output == null) {
                    writeErrorAsync(
                        result,
                        METHOD_CAPTURE_WINDOW,
                        requestId,
                        windowId,
                        "pixel_copy_failed",
                    )
                } else {
                    writeResultAsync(
                        result,
                        JSONObject()
                            .put("schemaVersion", SCHEMA_VERSION)
                            .put("operation", METHOD_CAPTURE_WINDOW)
                            .put("requestId", requestId)
                            .put("result", "ok")
                            .put("pid", Process.myPid())
                            .put("windowId", windowId)
                            .put("width", target.width)
                            .put("height", target.height)
                            .put("captureSource", if (captureUi) "android-window-ui" else "linux-surface")
                            .put("relativePath", relativePath(output)),
                    )
                }
                }, captureUi = captureUi,
            )
            if (!started) {
                writeErrorAsync(
                    result,
                    METHOD_CAPTURE_WINDOW,
                    requestId,
                    windowId,
                    "capture_not_started",
                )
            }
        }
    }

    /** Window-targeted input bypasses PICO's spatial ray hit-test. This is a
     * Debug-only test primitive; release has neither this provider nor the
     * native listener entry point exposed to adb. */
    private fun clickWindow(
        requestId: String,
        windowId: String,
        x: Float,
        y: Float,
        button: Int,
        result: File,
    ) {
        Handler(Looper.getMainLooper()).post {
            val app = requireContext().applicationContext as SpatialApplication
            val target = DebugLinuxWindowCapture.targets(app.graph.windowHost)
                .firstOrNull { it.windowId == windowId && it.surfaceValid }
            if (
                target == null ||
                x < 0f || x >= target.width.toFloat() ||
                y < 0f || y >= target.height.toFloat()
            ) {
                writeErrorAsync(
                    result,
                    METHOD_CLICK_WINDOW,
                    requestId,
                    windowId,
                    "target_or_coordinate_unavailable",
                )
                return@post
            }
            val sink = app.graph.compositorHost
            val id = WindowId(windowId)
            val now = SystemClock.uptimeMillis()
            sink.onPointerMotion(id, x, y, now)
            sink.onPointerFrame(id, now)
            sink.onPointerButton(id, button, true, now + 1)
            sink.onPointerFrame(id, now + 1)
            sink.onPointerButton(id, button, false, now + 2)
            sink.onPointerFrame(id, now + 2)
            writeResultAsync(
                result,
                JSONObject()
                    .put("schemaVersion", SCHEMA_VERSION)
                    .put("operation", METHOD_CLICK_WINDOW)
                    .put("requestId", requestId)
                    .put("result", "ok")
                    .put("pid", Process.myPid())
                    .put("windowId", windowId)
                    .put("x", x.toDouble())
                    .put("y", y.toDouble())
                    .put("button", button),
            )
        }
    }

    private fun writeErrorAsync(
        result: File,
        operation: String,
        requestId: String,
        windowId: String,
        detail: String,
    ) {
        writeResultAsync(
            result,
            JSONObject()
                .put("schemaVersion", SCHEMA_VERSION)
                .put("operation", operation)
                .put("requestId", requestId)
                .put("result", "error")
                .put("pid", Process.myPid())
                .put("windowId", windowId)
                .put("detail", detail),
        )
    }

    private fun writeResultAsync(result: File, body: JSONObject) {
        Thread({
            runCatching {
                val directory = result.parentFile ?: error("result directory missing")
                check(directory.exists() || directory.mkdirs())
                val temporary = File(directory, "${result.name}.tmp")
                temporary.writeText(body.toString(), Charsets.UTF_8)
                check(temporary.renameTo(result))
            }
        }, "device-debug-result").start()
    }

    private fun resultFile(requestId: String): File =
        File(requireContext().cacheDir, "device-debug/$requestId.json")

    private fun relativePath(file: File): String =
        file.relativeTo(requireContext().dataDir).invariantSeparatorsPath

    private fun enforceShellCaller() {
        val uid = Binder.getCallingUid()
        if (uid != ROOT_UID && uid != SHELL_UID) {
            throw SecurityException("device debug provider is restricted to adb shell")
        }
    }

    private fun requireRequestId(value: String?): String {
        require(value != null && value.matches(SAFE_ID)) { "invalid request_id" }
        return value
    }

    private fun requireWindowId(value: String?): String {
        require(value != null && value.matches(WINDOW_ID)) { "invalid window_id" }
        return value
    }

    private fun Bundle?.getFiniteFloat(key: String): Float {
        val value = this?.getFloat(key, Float.NaN) ?: Float.NaN
        require(value.isFinite()) { "invalid $key" }
        return value
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        private const val SCHEMA_VERSION = 1
        private const val ROOT_UID = 0
        private const val SHELL_UID = 2000
        private const val EXTRA_REQUEST_ID = "request_id"
        private const val EXTRA_WINDOW_ID = "window_id"
        private const val EXTRA_X = "x"
        private const val EXTRA_Y = "y"
        private const val EXTRA_BUTTON = "button"
        private const val METHOD_REQUEST_STOP = "request-session-stop"
        private const val METHOD_CONFIRM_STOP = "confirm-session-stop"
        private const val METHOD_BEGIN_STOP = "begin-session-stop"
        private const val METHOD_FINISH_STOP = "finish-session-stop"
        private const val METHOD_OBSERVE_WINDOWS = "observe-windows"
        private const val METHOD_LIST_WINDOWS = "list-windows"
        private const val METHOD_CAPTURE_WINDOW = "capture-window"
        private const val METHOD_CLICK_WINDOW = "click-window"
        private const val BTN_LEFT = 0x110
        private val SAFE_ID = Regex("[A-Za-z0-9._-]{1,96}")
        private val WINDOW_ID = Regex("win-[a-f0-9-]{36}")
    }
}
