package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.view.inspector.WindowInspector
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import org.json.JSONArray
import org.json.JSONObject
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Debug-only inspection contains geometry/results, never pixels, clipboard contents or editor text. */
object DebugScreenshot {
    private val saveFixtures = java.util.WeakHashMap<ScreenshotSave,java.io.File>()
    fun spaceDepth(params: android.view.WindowManager.LayoutParams?): Any {
        if (params == null) return JSONObject.NULL
        return runCatching {
            val attrs = Class.forName("android.view.SpaceWindowManager")
                .getMethod("getSpaceWindowAttributes",android.view.WindowManager.LayoutParams::class.java).invoke(null,params)
            Class.forName("android.view.ISpaceWindowAttributes").getMethod("getSpaceLayerDepth").invoke(attrs)
        }.getOrNull() ?: JSONObject.NULL
    }
    private val actions = mapOf("copy" to R.string.screenshot_copy, "save" to R.string.screenshot_save,
        "pin" to R.string.screenshot_pin, "brush" to R.string.screenshot_brush, "rectangle" to R.string.screenshot_rectangle,
        "oval" to R.string.screenshot_oval, "arrow" to R.string.screenshot_arrow, "line" to R.string.screenshot_line,
        "text" to R.string.screenshot_text, "apply-text" to R.string.screenshot_add_text, "undo" to R.string.screenshot_undo,
        "redo" to R.string.screenshot_redo, "close" to R.string.screenshot_close_pin,
        "zoom-in" to R.string.screenshot_zoom_in, "zoom-out" to R.string.screenshot_zoom_out,
        "select" to R.string.screenshot_select_tool, "thinner" to R.string.screenshot_thinner, "thicker" to R.string.screenshot_thicker)

    private fun activity(host: SpatialWindowHost, id: WindowId): Activity? =
        host.linuxSurfaceForDebug(id)?.context as? LinuxContainerActivity ?: host.mediaActivityForDebug(id) ?: host.pinActivityForDebug(id) ?: debugFileManagerActivity(id)

    private fun children(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(children(view.getChildAt(i)))
    }

    fun state(host: SpatialWindowHost, id: WindowId): JSONObject {
        val activity = activity(host, id) ?: return JSONObject().put("present", false)
        val sourceLocation = IntArray(2)
        host.linuxSurfaceForDebug(id)?.getLocationInWindow(sourceLocation)
        val save = when(activity) {
            is LinuxContainerActivity -> activity.screenshotSave
            is MediaPlayerActivity -> activity.screenshotSave
            is FileManagerActivity -> activity.screenshotSave
            is ScreenshotPinActivity -> activity.screenshotSave
            else -> null
        }
        val sourceViews = children(activity.window.decorView).toList()
        val editor = sourceViews.filterIsInstance<ScreenshotEditor>().firstOrNull()
        val views = (sourceViews + editor?.panelRoot?.let { children(it).toList() }.orEmpty()).distinct()
        val selector = views.firstOrNull { it.javaClass.simpleName == "SelectionView" }
        val controller = when (activity) {
            is LinuxContainerActivity -> activity.screenshotControllerForDebug()
            is MediaPlayerActivity -> activity.screenshotControllerForDebug()
            is FileManagerActivity -> activity.screenshotControllerForDebug()
            else -> null
        }
        val targets = controller?.let {
            WindowScreenshot::class.java.getDeclaredField("candidates").apply { isAccessible = true }.get(it) as? List<*>
        }.orEmpty().filterIsInstance<ScreenshotCrop>()
        val selectedText = editor?.let { ScreenshotEditor::class.java.getDeclaredField("selectedText").apply { isAccessible = true }.get(it) as? View }
        val inlineInput = sourceViews.filterIsInstance<android.widget.EditText>().firstOrNull { it.parent === editor }
        val textGeometry = selectedText?.let(::screenshotTextPoints)
        val pin = activity as? ScreenshotPinActivity
        val pinBitmap = pin?.let { ScreenshotPinActivity::class.java.getDeclaredField("bitmap").apply { isAccessible = true }.get(it) as? Bitmap }
        return JSONObject().put("save",JSONObject(save?.status.orEmpty()).apply {
                put("rootId",save?.root?.let(System::identityHashCode) ?: 0)
                put("spaceDepth",spaceDepth(save?.root?.layoutParams as? android.view.WindowManager.LayoutParams))
                put("actualX", (save?.root?.layoutParams as? android.view.WindowManager.LayoutParams)?.x)
                put("actualY", (save?.root?.layoutParams as? android.view.WindowManager.LayoutParams)?.y)
                put("anchor",save?.anchor?.let { JSONArray(listOf(it.left,it.top,it.right,it.bottom)) })
                put("width",save?.root?.width ?: 0).put("height",save?.root?.height ?: 0)
                put("testToken",save?.let { saveFixtures[it]?.name } ?: "")
                put("buttons",JSONObject().apply { save?.buttonBounds?.forEach { (key,rect) -> put(key,JSONArray(listOf(rect.centerX(),rect.centerY()))) } })
            })
            .put("notice",JSONObject().put("visible",save?.notice?.visible == true).put("attached",save?.notice?.root?.isAttachedToWindow == true)
                .put("shownAt",save?.notice?.shownAt ?: 0L).put("attachedAt",save?.notice?.attachedAt ?: 0L))
            .put("export",JSONObject(controller?.exportTimings.orEmpty())).put("sourceLeft",sourceLocation[0]).put("sourceTop",sourceLocation[1])
            .put("sourceSpaceDepth",spaceDepth(activity.window.attributes))
            .put("inlineText",JSONObject().put("attached",inlineInput?.isAttachedToWindow == true)
                .put("inImage",inlineInput != null && inlineInput.parent === editor)
                .put("x",inlineInput?.left ?: 0).put("y",inlineInput?.top ?: 0)
                .put("width",inlineInput?.width ?: 0).put("height",inlineInput?.height ?: 0)
                .put("rotation",inlineInput?.rotation ?: 0f).put("scale",inlineInput?.scaleX ?: 0f))
            .put("textCount",sourceViews.count { it.tag == ja.burhanrashid52.photoeditor.ViewType.TEXT })
            .put("textTool",editor?.let { ScreenshotEditor::class.java.getDeclaredField("textTool\$delegate").apply { isAccessible = true }.get(it) as? androidx.compose.runtime.State<*> }?.value == true)
            .put("pinReady", pinBitmap != null).put("pinWidth", pinBitmap?.width ?: 0).put("pinHeight", pinBitmap?.height ?: 0)
            .put("pinZoom", pin?.let { ScreenshotPinActivity::class.java.getDeclaredField("zoom").apply { isAccessible = true }.getFloat(it) } ?: 0f)
            .put("pinOpacity", pin?.let { ScreenshotPinActivity::class.java.getDeclaredField("opacity").apply { isAccessible = true }.getFloat(it) } ?: 0f)
            .put("toolbar", JSONObject().apply {
                val root = editor?.panelRoot
                val p = editor?.panelPlacement
                val layout = root?.layoutParams as? android.view.WindowManager.LayoutParams
                put("spaceDepth",spaceDepth(layout))
                put("rootId",root?.let(System::identityHashCode) ?: 0)
                put("attached", root?.isAttachedToWindow == true)
                put("separateRoot", root != null && root !== activity.window.decorView)
                put("expectedLeft",p?.left ?: 0).put("expectedTop",p?.top ?: 0)
                put("expectedWidth",p?.width ?: 0).put("expectedHeight",p?.height ?: 0)
                put("actualX",layout?.x ?: 0).put("actualY",layout?.y ?: 0)
                put("layoutWidth",layout?.width ?: 0).put("layoutHeight",layout?.height ?: 0)
                val panelWindow = editor?.panelView?.let { panel -> generateSequence(panel) { it.parent as? View }
                    .filterIsInstance<androidx.compose.ui.window.DialogWindowProvider>().firstOrNull()?.window }
                put("windowFound",panelWindow != null).put("ownDecor",panelWindow?.decorView === root)
                put("windowWidth",panelWindow?.attributes?.width ?: 0)
                put("width",root?.width ?: 0).put("height",root?.height ?: 0)
            })
            .put("tooltip",JSONObject().apply {
                val root = editor?.tooltipRoot
                val layout = root?.layoutParams as? android.view.WindowManager.LayoutParams
                val target = editor?.tooltip?.target
                val anchor = editor?.tooltipAnchor
                put("rootId",root?.let(System::identityHashCode) ?: 0).put("attached",root?.isAttachedToWindow == true)
                put("x",layout?.x ?: 0).put("y",layout?.y ?: 0).put("flags",layout?.flags ?: 0)
                put("width",root?.width ?: 0).put("height",root?.height ?: 0).put("spaceDepth",spaceDepth(layout))
                put("anchorLeft",anchor?.left ?: 0).put("anchorTop",anchor?.top ?: 0)
                put("anchorWidth",anchor?.width ?: 0).put("anchorHeight",anchor?.height ?: 0)
                put("action",actions.entries.firstOrNull { target?.contentDescription?.toString() == activity.getString(it.value) }?.key ?: "")
                put("nativeTooltipCount",editor?.panelView?.let { children(it).count { child -> child.tooltipText != null } } ?: 0)
            })
            .put("sizeBadge", JSONObject().apply {
                val root = controller?.sizeBadgeRoot
                val layout = root?.layoutParams as? android.view.WindowManager.LayoutParams
                val crop = controller?.currentCrop
                put("rootId",root?.let(System::identityHashCode) ?: 0).put("attached",root?.isAttachedToWindow == true)
                put("separateRoot",root != null && root !== activity.window.decorView)
                put("x",layout?.x ?: 0).put("y",layout?.y ?: 0)
                put("width",root?.width ?: 0).put("height",root?.height ?: 0).put("flags",layout?.flags ?: 0)
                put("selectionWidth",crop?.width ?: 0).put("selectionHeight",crop?.height ?: 0)
                put("selectionLeft",crop?.left ?: 0).put("selectionTop",crop?.top ?: 0)
            })
            .put("attachedRootIds",JSONArray(WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow }.map(System::identityHashCode)))
            .put("present", true).put("editing", editor != null).put("selecting", selector != null)
            .put("active", controller?.active == true).put("targetCount", targets.size)
            .put("cropLeft", editor?.crop?.left ?: 0).put("cropTop", editor?.crop?.top ?: 0)
            .put("undoEnabled", views.filterIsInstance<Button>().firstOrNull { it.contentDescription == activity.getString(R.string.screenshot_undo) }?.isEnabled == true)
            .put("redoEnabled", views.filterIsInstance<Button>().firstOrNull { it.contentDescription == activity.getString(R.string.screenshot_redo) }?.isEnabled == true)
            .put("pinToolbarCount", if (pin != null) views.filterIsInstance<Button>().size else 0)
            .put("textHandles", JSONObject().apply { textGeometry?.let { p ->
                put("scale",JSONArray(listOf(p[4],p[5])));put("rotate",JSONArray(listOf(p[8],p[9])));put("center",JSONArray(listOf(p[10],p[11])))
            } })
            .put("textScale", editor?.let { ScreenshotEditor::class.java.getDeclaredField("selectedText").apply { isAccessible = true }.get(it) as? View }?.scaleX ?: 0f)
            .put("textRotation", editor?.let { ScreenshotEditor::class.java.getDeclaredField("selectedText").apply { isAccessible = true }.get(it) as? View }?.rotation ?: 0f)
            .put("cropWidth", editor?.crop?.width ?: 0).put("cropHeight", editor?.crop?.height ?: 0)
            .put("targets", JSONArray().apply { targets.forEach { put(JSONArray(listOf(it.left, it.top, it.width, it.height))) } })
            .put("controls", JSONObject().apply {
                for ((key, resource) in actions) {
                    val button = views.filterIsInstance<Button>().firstOrNull { (it.contentDescription?.toString() == activity.getString(resource) || it.text.toString() == activity.getString(resource)) && it.isShown }
                    if (button != null) {
                        val location = IntArray(2).also(button::getLocationInWindow)
                        put(key, JSONArray(listOf(location[0] + button.width / 2, location[1] + button.height / 2)))
                    }
                }
            }).put("pins", JSONArray().apply { host.registry.windows.value.values.filter { it.contentSource == WindowContentSource.HOST_IMAGE }
                .forEach { put(JSONObject().put("windowId", it.windowId.raw).put("state", it.state.name)) } })
    }

    fun action(host: SpatialWindowHost, id: WindowId, action: String): Boolean {
        val activity = activity(host, id) ?: return false
        val sourceViews = children(activity.window.decorView).toList()
        val editor = sourceViews.filterIsInstance<ScreenshotEditor>().firstOrNull()
        val views = (sourceViews + editor?.panelRoot?.let { children(it).toList() }.orEmpty()).distinct()
        val save = when(activity) {
            is LinuxContainerActivity -> activity.screenshotSave
            is MediaPlayerActivity -> activity.screenshotSave
            is FileManagerActivity -> activity.screenshotSave
            is ScreenshotPinActivity -> activity.screenshotSave
            else -> null
        }
        if (action == "save-path-fixture" || action == "save-name-fixture") {
            val root = save?.root ?: return false
            val tag = if (action == "save-path-fixture") "screenshot-save-path" else "screenshot-save-name"
            val input = children(root).filterIsInstance<android.widget.EditText>().firstOrNull { it.tag == tag } ?: return false
            if (action == "save-path-fixture") {
                val folder = saveFixtures.getOrPut(save) { java.io.File(activity.filesDir,"linux/home/SpatialStudio-save-check-${java.util.UUID.randomUUID()}").apply { check(mkdirs()) } }
                input.setText("~/${folder.name}")
                input.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_GO)
            } else input.setText("saved-check.png")
            return true
        }
        if (action.startsWith("save-dialog-")) {
            val root = save?.root ?: return false
            val rect = save.buttonBounds[action.removePrefix("save-dialog-")] ?: return false
            val screen = IntArray(2).also(root::getLocationOnScreen)
            val now = android.os.SystemClock.uptimeMillis()
            for (kind in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(now,now+if(kind == MotionEvent.ACTION_UP) 30 else 0,kind,
                    screen[0]+rect.exactCenterX(),screen[1]+rect.exactCenterY(),0)
                event.offsetLocation(-screen[0].toFloat(),-screen[1].toFloat())
                try { root.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            return true
        }
        if (action == "text-point-fixture" || action == "text-reopen-fixture") {
            if (editor == null) return false
            if (!state(host,id).optBoolean("textTool")) return false
            val selected = ScreenshotEditor::class.java.getDeclaredField("selectedText").apply { isAccessible = true }.get(editor) as? View
            val center = if (action == "text-reopen-fixture") selected?.let(::screenshotTextPoints) ?: return false else null
            val x = center?.get(10) ?: 200f
            val y = center?.get(11) ?: 180f
            return DebugLinuxWindowCapture.screenshotInput(host,id,"down",x,y) &&
                DebugLinuxWindowCapture.screenshotInput(host,id,"up",x,y)
        }
        if (action == "finish-text-fixture") {
            return DebugLinuxWindowCapture.screenshotInput(host,id,"enter",0f,0f)
        }
        if (action == "rotate-text-fixture") {
            val selected = editor?.let { ScreenshotEditor::class.java.getDeclaredField("selectedText").apply { isAccessible = true }.get(it) as? View } ?: return false
            val points = screenshotTextPoints(selected)
            val radius = kotlin.math.hypot(points[8]-points[10],points[9]-points[11])
            return DebugLinuxWindowCapture.screenshotInput(host,id,"down",points[8],points[9]) &&
                DebugLinuxWindowCapture.screenshotInput(host,id,"move",points[10]+radius,points[11]) &&
                DebugLinuxWindowCapture.screenshotInput(host,id,"up",points[10]+radius,points[11])
        }
        if (action == "text-fixture") {
            val input = views.filterIsInstance<android.widget.EditText>().firstOrNull { it.isShown } ?: return false
            input.setText("SpatialStudio")
            return true
        }
        if (action == "recreate-pin" && activity is ScreenshotPinActivity) { activity.recreate(); return true }
        if (activity is ScreenshotPinActivity && action in setOf("copy", "save", "close")) {
            return DebugLinuxWindowCapture.screenshotInput(host,id,when(action) { "copy" -> "ctrl-c"; "save" -> "ctrl-s"; else -> "cancel" },0f,0f)
        }
        val hover = action.startsWith("hover-") || action.startsWith("leave-")
        val hint = action.startsWith("hint-")
        val key = if (hover || hint) action.substringAfter('-') else action
        val resource = actions[key] ?: return false
        val button = views.filterIsInstance<Button>()
            .firstOrNull { (it.contentDescription?.toString() == activity.getString(resource) || it.text.toString() == activity.getString(resource)) && it.isShown } ?: return false
        if (hint) return button.performLongClick()
        val scroll = button.parent?.parent as? android.widget.HorizontalScrollView
        scroll?.scrollTo(button.left, 0)
        val location = IntArray(2).also(button::getLocationInWindow)
        val now = android.os.SystemClock.uptimeMillis()
        if (hover) {
            val eventAction = if (action.startsWith("leave-")) MotionEvent.ACTION_HOVER_EXIT else MotionEvent.ACTION_HOVER_MOVE
            val screen = IntArray(2).also(button::getLocationOnScreen)
            val coords = MotionEvent.PointerCoords().apply { x = screen[0]+button.width/2f; y = screen[1]+button.height/2f }
            val event = MotionEvent.obtain(now,now,eventAction,1,
                arrayOf(MotionEvent.PointerProperties().apply { this.id = 0; toolType = MotionEvent.TOOL_TYPE_MOUSE }),
                arrayOf(coords),0,0,1f,1f,0,0,android.view.InputDevice.SOURCE_MOUSE,0)
            event.offsetLocation((location[0]-screen[0]).toFloat(),(location[1]-screen[1]).toFloat())
            try { button.rootView.dispatchGenericMotionEvent(event) } finally { event.recycle() }
            return true
        }
        val screen = IntArray(2).also(button::getLocationOnScreen)
        for (eventAction in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(now, now + if (eventAction == MotionEvent.ACTION_UP) 30 else 0,
                eventAction, screen[0] + button.width / 2f, screen[1] + button.height / 2f, 0)
            event.offsetLocation((location[0]-screen[0]).toFloat(),(location[1]-screen[1]).toFloat())
            try {
                if (button.rootView === activity.window.decorView) activity.dispatchTouchEvent(event)
                else button.rootView.dispatchTouchEvent(event)
            } finally { event.recycle() }
        }
        return true
    }

    fun capturePin(context: android.content.Context, host: SpatialWindowHost, id: WindowId, request: String, done: (JSONObject) -> Unit) {
        captureWindow(context,host.pinActivityForDebug(id)?.window,request,done)
    }

    fun captureSizeBadge(context: android.content.Context, host: SpatialWindowHost, id: WindowId, request: String, done: (JSONObject) -> Unit) {
        val controller = when (val activity = activity(host,id)) {
            is LinuxContainerActivity -> activity.screenshotControllerForDebug()
            is MediaPlayerActivity -> activity.screenshotControllerForDebug()
            is FileManagerActivity -> activity.screenshotControllerForDebug()
            else -> null
        }
        val root = controller?.sizeBadgeRoot
        val window = root?.let { children(it).filterIsInstance<androidx.compose.ui.window.DialogWindowProvider>().firstOrNull()?.window }
        captureWindow(context,window?.takeIf { it.decorView === root && root.isAttachedToWindow },request,done)
    }

    fun captureTooltip(context: android.content.Context, host: SpatialWindowHost, id: WindowId, request: String, done: (JSONObject) -> Unit) {
        val root = activity(host,id)?.window?.decorView?.let { children(it).filterIsInstance<ScreenshotEditor>().firstOrNull()?.tooltipRoot }
        val window = root?.let { children(it).filterIsInstance<androidx.compose.ui.window.DialogWindowProvider>().firstOrNull()?.window }
        captureWindow(context,window?.takeIf { it.decorView === root && root.isAttachedToWindow },request,done)
    }

    private fun captureWindow(context: android.content.Context, target: android.view.Window?, request: String, done: (JSONObject) -> Unit) {
        val window = target ?: run { done(JSONObject().put("result", "unavailable")); return }
        val root = window.decorView
        if (root == null || root.width <= 0 || root.height <= 0) { done(JSONObject().put("result", "unavailable")); return }
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        android.view.PixelCopy.request(window, bitmap, { result ->
            if (result != android.view.PixelCopy.SUCCESS) { bitmap.recycle(); done(JSONObject().put("result", "copy_failed")); return@request }
            Thread {
                try {
                    val file = java.io.File(context.cacheDir, "window-captures/$request.png").apply { parentFile?.mkdirs() }
                    file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    done(JSONObject().put("result", "ok").put("relativePath", "cache/window-captures/$request.png"))
                } finally { bitmap.recycle() }
            }.start()
        }, android.os.Handler(android.os.Looper.getMainLooper()))
    }

    fun snapFixture(): JSONObject {
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(35, 35, 35))
        val paint = Paint().apply { color = Color.LTGRAY }
        canvas.drawRect(80f, 70f, 700f, 500f, paint)
        paint.color = Color.DKGRAY
        canvas.drawRect(160f, 140f, 480f, 340f, paint)
        return try {
            val regions = ScreenshotSnap.detect(bitmap)
            val small = screenshotTarget(regions, 240f, 220f)
            val large = screenshotTarget(regions, 100f, 100f)
            JSONObject().put("nestedRegion", small != null && kotlin.math.abs(small.width - 320) <= 8 && kotlin.math.abs(small.height - 200) <= 8)
                .put("parentRegion", large != null && kotlin.math.abs(large.width - 620) <= 8 && kotlin.math.abs(large.height - 430) <= 8)
                .put("fullWindow", regions.contains(ScreenshotCrop(0, 0, 800, 600)))
                .put("bounded", regions.size <= 257)
        } finally { bitmap.recycle() }
    }
}
