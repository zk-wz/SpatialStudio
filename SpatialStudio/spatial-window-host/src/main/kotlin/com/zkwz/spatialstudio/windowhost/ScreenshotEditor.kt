package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.view.doOnLayout
import java.lang.ref.WeakReference
import ja.burhanrashid52.photoeditor.*
import ja.burhanrashid52.photoeditor.shape.ShapeBuilder
import ja.burhanrashid52.photoeditor.shape.ShapeType
import ja.burhanrashid52.photoeditor.shape.ArrowPointerLocation
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class ScreenshotOutput { COPY, SAVE, PIN }

/** Full frozen document stays intact. Crop is a movable viewport, independent of annotations. */
internal class ScreenshotEditor(
    context: Context,
    private val frame: Bitmap,
    initialCrop: ScreenshotCrop,
    private val output: (ScreenshotOutput, Bitmap, Long, Long) -> Unit,
    private val cancel: () -> Unit,
    windowLeft: Int,
    windowTop: Int,
    private val localCoordinates: Boolean = false,
    private val panelKey: (ScreenshotEditor, KeyEvent) -> Boolean,
) : FrameLayout(context) {
    var crop by mutableStateOf(initialCrop)
        private set
    private val photoView = PhotoEditorView(context)
    private val editor: PhotoEditor
    private var color = Color.rgb(255, 67, 67)
    private var strokeIndex = 2
    private val widths = listOf(1, 2, 4, 8, 12, 20)
    private var shape: ShapeType? by mutableStateOf(null)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exportStartedAt = 0L
    private var busy = false
    private var disposed = false
    val tooltip = ScreenshotTooltipState { !disposed && !busy }
    private var tooltipRootRef: WeakReference<View>? = null
    val tooltipRoot get() = tooltipRootRef?.get()
    fun attachTooltip(root: View) { if (!disposed) tooltipRootRef = WeakReference(root) }
    fun detachTooltip(root: View) { if (tooltipRoot === root) tooltipRootRef = null }
    val tooltipAnchor: ScreenshotPanelPlacement? get() {
        val target = tooltip.target?.takeIf { it.isAttachedToWindow && it.isShown && it.rootView === panelRoot } ?: return null
        val position = IntArray(2).also(target::getLocationInWindow)
        if (localCoordinates) {
            val base = IntArray(2).also(controls::getLocationInWindow)
            position[0] -= base[0]; position[1] -= base[1]
        }
        val panel = panelPlacement
        return ScreenshotPanelPlacement(panel.left+position[0],panel.top+position[1],target.width,target.height)
    }
    private var textInput: EditText? = null
    var textEditing by mutableStateOf(false)
        private set
    internal val nativeEditorFocused get() = textInput?.let { it.hasFocus() && it.hasWindowFocus() } == true
    private var originX by mutableStateOf(windowLeft)
    private var originY by mutableStateOf(windowTop)
    val frameLeftInWindow get() = originX
    val frameTopInWindow get() = originY
    private var panelRootRef: WeakReference<View>? = null
    val panelRoot get() = panelRootRef?.get()
    val panelPlacement get() = screenshotPanelPlacement(crop,originX,originY,
        resources.displayMetrics.density,shape != null || textTool)
    val panelView: View get() = controls
    fun attachPanel(root: View) { if (!disposed) panelRootRef = WeakReference(root) }
    fun detachPanel(root: View) { if (panelRoot === root) panelRootRef = null }

    private var applyText: (() -> Unit)? = null
    private var selectedText: View? = null
    private var addingText = false
    private var textTool by mutableStateOf(false)
    private lateinit var textButton: Button
    private var textOrigin: Pair<Float,Float>? = null
    private var editingText: View? = null
    private var finishTextTouch = false
    private var historyAction = false
    private data class EditChange(val undo: () -> Unit, val redo: () -> Unit)
    private val undoHistory = ArrayDeque<EditChange>()
    private val redoHistory = ArrayDeque<EditChange>()
    private fun rememberChange(change: EditChange) {
        if (historyAction || disposed) return
        undoHistory.addLast(change);redoHistory.clear();updateHistory()
    }
    private lateinit var saveButton: Button
    val saveAnchor: androidx.compose.ui.unit.IntRect? get() {
        if (!saveButton.isAttachedToWindow) return null
        val location = IntArray(2).also(saveButton::getLocationInWindow)
        if (localCoordinates) {
            val base = IntArray(2).also(controls::getLocationInWindow)
            location[0] -= base[0]; location[1] -= base[1]
        }
        val panel = panelPlacement
        return androidx.compose.ui.unit.IntRect(panel.left + location[0], panel.top + location[1],
            panel.left + location[0] + saveButton.width, panel.top + location[1] + saveButton.height)
    }
    private lateinit var undoButton: Button
    private lateinit var redoButton: Button
    private lateinit var widthValue: TextView
    private val controls = object : LinearLayout(context) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean =
            if (!disposed && panelKey(this@ScreenshotEditor,event)) true else super.dispatchKeyEvent(event)
    }.apply {
        orientation = LinearLayout.VERTICAL; background = ScreenshotUi.background(context)
        setPadding(dp(6), dp(4), dp(6), dp(4))
    }
    private val properties = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
    private val toolButtons = mutableMapOf<Button, ShapeType?>()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private var handle: ScreenshotHandle? = null
    private var originalCrop = crop
    private var startX = 0f
    private var startY = 0f
    private data class TextGesture(val view: View, val handle: ScreenshotTextHandle, val initial: ScreenshotTextTransform,
        val centerX: Float, val centerY: Float, val startX: Float, val startY: Float, val translationX: Float, val translationY: Float)
    private var textGesture: TextGesture? = null
    private var longPress: Runnable? = null


    init {
        setWillNotDraw(false)
        isFocusableInTouchMode = true
        clipChildren = true
        addView(photoView, LayoutParams(frame.width, frame.height))
        photoView.source.scaleType = ImageView.ScaleType.FIT_XY
        photoView.source.setImageBitmap(frame)
        editor = PhotoEditor.Builder(context, photoView).setClipSourceImage(true).build()
        editor.setOnPhotoEditorListener(object : OnPhotoEditorListener {
            override fun onEditTextChangeListener(rootView: View, text: String, colorCode: Int) { selectedText = rootView; textEntry(rootView, text) }
            override fun onAddViewListener(viewType: ViewType, numberOfAddedViews: Int) {
                if (!historyAction) rememberChange(EditChange({ editor.undo() }, { editor.redo() }))
                if (viewType == ViewType.TEXT && addingText) {
                    val view = textViews().lastOrNull()
                    selectedText = view
                    val origin = textOrigin
                    view?.doOnLayout {
                        if (disposed || view.parent !== photoView) return@doOnLayout
                        if (origin != null) {
                            val label = view.findViewById<TextView>(ja.burhanrashid52.photoeditor.R.id.tvPhotoEditorText)
                            val rect = android.graphics.Rect(0,0,0,0)
                            photoView.offsetDescendantRectToMyCoords(label,rect)
                            view.translationX += origin.first-rect.left
                            view.translationY += origin.second-rect.top
                        }
                        editor.clearHelperBox()
                        updateProperties()
                    }
                }
                updateHistory()
            }
            override fun onRemoveViewListener(viewType: ViewType, numberOfAddedViews: Int) {
                updateHistory()
            }
            override fun onStartViewChangeListener(viewType: ViewType) = Unit
            override fun onStopViewChangeListener(viewType: ViewType) { updateProperties() }
            override fun onTouchSourceImage(event: MotionEvent) = Unit
        })
        val primary = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val tools = LinearLayout(context)
        val scrolling = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(tools) }
        primary.addView(scrolling, LinearLayout.LayoutParams(0, dp(ScreenshotToolbarSize.ROW_DP), 1f))
        listOf(R.string.screenshot_select_tool to null, R.string.screenshot_brush to ShapeType.Brush,
            R.string.screenshot_rectangle to ShapeType.Rectangle, R.string.screenshot_oval to ShapeType.Oval,
            R.string.screenshot_line to ShapeType.Line, R.string.screenshot_arrow to ShapeType.Arrow(ArrowPointerLocation.END)).forEach { (label, type) ->
            toolButtons[button(tools, label) { textTool = false; shape = type; selectedText = null; applyTool() }] = type
        }
        textButton = button(tools, R.string.screenshot_text) { textTool = true; shape = null; selectedText = null; applyTool() }
        undoButton = button(tools, R.string.screenshot_undo) { undo() }
        redoButton = button(tools, R.string.screenshot_redo) { redo() }
        button(primary, R.string.screenshot_copy) { export(ScreenshotOutput.COPY) }
        saveButton = button(primary, R.string.screenshot_save) { export(ScreenshotOutput.SAVE) }
        button(primary, R.string.screenshot_pin) { export(ScreenshotOutput.PIN) }
        button(primary, R.string.screenshot_cancel) { cancel() }
        controls.addView(primary)
        val propertyScroll = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(properties) }
        controls.addView(propertyScroll, LinearLayout.LayoutParams(-1, dp(ScreenshotToolbarSize.ROW_DP)))
        listOf(Color.rgb(255,67,67), Color.rgb(255,210,50), Color.rgb(50,205,100), Color.rgb(60,160,255), Color.WHITE, Color.BLACK).forEachIndexed { index, value ->
            properties.addView(Button(context).apply {
                text = "●"; textSize = 20f; setTextColor(value); background = ScreenshotUi.background(context, Color.TRANSPARENT)
                minWidth = 0; minimumWidth = 0; setPadding(0,0,0,0)
                contentDescription = context.getString(R.string.screenshot_color, index + 1)
                setOnClickListener { tooltip.dismiss(); if (!busy && !disposed) { color = value; if (shape == null && !textTool) shape = ShapeType.Brush; textInput?.setTextColor(color); applyTool() } }
            }.also(tooltip::bind), LinearLayout.LayoutParams(dp(ScreenshotToolbarSize.BUTTON_DP), dp(ScreenshotToolbarSize.BUTTON_DP)))
        }
        button(properties, R.string.screenshot_thinner) { strokeIndex = (strokeIndex - 1).coerceAtLeast(0); applyTool() }
        widthValue = valueLabel(properties)
        button(properties, R.string.screenshot_thicker) { strokeIndex = (strokeIndex + 1).coerceAtMost(widths.lastIndex); applyTool() }
        applyTool(); updateHistory()
    }

    private fun dp(value: Int) = ScreenshotUi.dp(context, value)
    private fun textViews() = (0 until photoView.childCount).map { photoView.getChildAt(it) }.filter { it.tag == ViewType.TEXT }
    private fun button(row: LinearLayout, label: Int, icon: Boolean = true, action: () -> Unit) = ScreenshotUi.button(context, label, icon) {
        tooltip.dismiss()
        if (!busy && !disposed) { applyText?.invoke(); action() }
    }.also {
        tooltip.bind(it)
        row.addView(it, LinearLayout.LayoutParams(if (icon) dp(ScreenshotToolbarSize.BUTTON_DP) else -2, dp(ScreenshotToolbarSize.BUTTON_DP)))
    }
    private fun valueLabel(row: LinearLayout) = TextView(context).apply {
        gravity = Gravity.CENTER; setTextColor(ScreenshotUi.INK); textSize = 14f
        row.addView(this, LinearLayout.LayoutParams(dp(48), dp(ScreenshotToolbarSize.BUTTON_DP)))
    }
    private fun applyTool() {
        shape?.let { editor.setShape(ShapeBuilder().withShapeType(it).withShapeSize(widths[strokeIndex].toFloat()).withShapeColor(color)) }
        editor.setBrushDrawingMode(shape != null)
        editor.clearHelperBox()
        toolButtons.forEach { (button, type) -> button.isSelected = !textTool && type === shape }
        if (::textButton.isInitialized) textButton.isSelected = textTool
        updateProperties()
    }
    private fun updateProperties() {
        if (!::widthValue.isInitialized) return
        widthValue.text = "${widths[strokeIndex]} px"
        properties.parent.let { (it as View).visibility = if (shape != null || textTool) VISIBLE else GONE }
        invalidate()
    }
    private fun updateHistory() {
        if (::undoButton.isInitialized) { undoButton.isEnabled = undoHistory.isNotEmpty(); undoButton.alpha = if (undoHistory.isNotEmpty()) 1f else 0.3f }
        if (::redoButton.isInitialized) { redoButton.isEnabled = redoHistory.isNotEmpty(); redoButton.alpha = if (redoHistory.isNotEmpty()) 1f else 0.3f }
    }
    private fun undo() {
        val change = undoHistory.removeLastOrNull() ?: return
        historyAction = true
        try { change.undo(); redoHistory.addLast(change) } finally { historyAction = false }
        updateHistory(); updateProperties()
    }
    private fun redo() {
        val change = redoHistory.removeLastOrNull() ?: return
        historyAction = true
        try { change.redo(); undoHistory.addLast(change) } finally { historyAction = false }
        updateHistory(); updateProperties()
    }
    private fun textEntry(existing: View? = null, value: String = "", x: Float = crop.left.toFloat(), y: Float = crop.top.toFloat()) {
        applyText?.invoke()
        tooltip.dismiss(); shape = null; textTool = true; applyTool()
        val label = existing?.findViewById<TextView>(ja.burhanrashid52.photoeditor.R.id.tvPhotoEditorText)
        if (label != null) color = label.currentTextColor
        val input = object : EditText(context) {
            override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
                super.onWindowFocusChanged(hasWindowFocus)
                if (hasWindowFocus) post { showTextKeyboard(this) }
            }
        }.apply {
            setText(value); setTextColor(color); setSingleLine()
            gravity = Gravity.TOP or Gravity.START
            textSize = 18f
            label?.let { setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,it.textSize) }
            setPadding(dp(4),dp(4),dp(4),dp(4)); includeFontPadding = label?.includeFontPadding ?: true
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(Color.TRANSPARENT); setStroke(dp(1),Color.rgb(52,140,242))
            }
            filters = arrayOf(android.text.InputFilter.LengthFilter(1024))
            hint = context.getString(R.string.screenshot_text_hint)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        }
        val width = minOf(crop.width,label?.let { it.width+input.paddingLeft+input.paddingRight }
            ?: maxOf(dp(120),minOf(dp(280),crop.right-x.toInt())))
        val height = minOf(crop.height,maxOf(dp(36),(label?.height ?: input.paint.fontSpacing.toInt())+input.paddingTop+input.paddingBottom))
        val center = existing?.let(::screenshotTextPoints)
        val left = if (center == null) x.toInt().coerceIn(crop.left,crop.right-width) else (center[10]-width/2f).toInt()
        val top = if (center == null) y.toInt().coerceIn(crop.top,crop.bottom-height) else (center[11]-height/2f).toInt()
        textInput = input; textEditing = true; editingText = existing
        addView(input,LayoutParams(width,height).apply { leftMargin = left; topMargin = top })
        if (existing != null) { input.scaleX = existing.scaleX; input.scaleY = existing.scaleY; input.rotation = existing.rotation; existing.alpha = 0f }
        applyText = {
            val text = input.text.toString()
            if (text.isNotBlank()) {
                if (existing == null) {
                    textOrigin = (input.left+input.paddingLeft).toFloat() to (input.top+input.paddingTop).toFloat()
                    addingText = true
                    try { editor.addText(text, colorCodeTextView = color) } finally { addingText = false; textOrigin = null }
                } else {
                    selectedText = existing
                    val oldColor = label?.currentTextColor ?: color
                    val nextColor = color
                    editor.editText(existing,text,nextColor)
                    if (text != value || oldColor != nextColor) rememberChange(EditChange(
                        { editor.editText(existing,value,oldColor) }, { editor.editText(existing,text,nextColor) }))
                }
            }
            hideText(); updateProperties()
        }
        input.setOnEditorActionListener { _, _, _ -> applyText?.invoke(); true }
        input.requestFocus(); input.setSelection(input.length())
        input.post { showTextKeyboard(input) }
    }
    private fun showTextKeyboard(input: EditText) {
        if (!disposed && textInput === input && input.isAttachedToWindow && input.hasWindowFocus()) {
            input.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }
    }
    private fun hideText() {
        val token = textInput?.windowToken
        if (token != null) (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(token, 0)
        textInput?.let(::removeView); editingText?.alpha = 1f; editingText = null
        textInput = null; textEditing = false; applyText = null; requestFocus()
    }
    fun key(event: KeyEvent) {
        if (event.action == KeyEvent.ACTION_DOWN) tooltip.dismiss()
        textInput?.let {
            if (event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN) applyText?.invoke()
            else it.dispatchKeyEvent(event)
            return
        }
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount != 0 || busy) return
        when {
            event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_Z -> if (event.isShiftPressed) redo() else undo()
            event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_Y -> redo()
            event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_C -> export(ScreenshotOutput.COPY)
            event.isCtrlPressed && event.keyCode == KeyEvent.KEYCODE_S -> export(ScreenshotOutput.SAVE)
            event.keyCode == KeyEvent.KEYCODE_ENTER -> export(ScreenshotOutput.COPY)
        }
    }
    fun export(action: ScreenshotOutput) {
        tooltip.dismiss()
        if (busy || disposed) return
        if (exportStartedAt == 0L) exportStartedAt = android.os.SystemClock.elapsedRealtime()
        if (!photoView.isLaidOut || photoView.isLayoutRequested) {
            busy = true
            photoView.doOnLayout { photoView.post { busy = false; export(action) } }
            return
        }
        if (textInput != null) {
            applyText?.invoke()
            busy = true
            photoView.postOnAnimation { photoView.post { busy = false; export(action) } }
            return
        }
        hideText(); busy = true
        val selection = crop
        scope.launch {
            try {
                val renderStart = android.os.SystemClock.elapsedRealtime()
                // No filter UI is exposed here. Match PhotoSaverTask's View.draw path directly in the crop.
                editor.clearHelperBox()
                val owned = Bitmap.createBitmap(selection.width,selection.height,Bitmap.Config.ARGB_8888)
                try {
                    val canvas = Canvas(owned)
                    canvas.translate(-selection.left.toFloat(),-selection.top.toFloat())
                    photoView.draw(canvas)
                } catch (failure: Throwable) { owned.recycle(); throw failure }
                if (disposed) { owned.recycle(); return@launch }
                output(action,owned,exportStartedAt,android.os.SystemClock.elapsedRealtime()-renderStart)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { busy = false; exportStartedAt = 0L; Toast.makeText(context, R.string.screenshot_failed, Toast.LENGTH_SHORT).show() }
        }
    }
    fun retry() { busy = false; exportStartedAt = 0L }
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed,left,top,right,bottom)
        val location = IntArray(2).also(::getLocationInWindow)
        originX = if (localCoordinates) left else location[0]
        originY = if (localCoordinates) top else location[1]
    }

    private fun textAt(x: Float, y: Float): View? = textViews().asReversed().firstOrNull {
        val point = floatArrayOf(x-it.left, y-it.top)
        val inverse = android.graphics.Matrix()
        it.matrix.invert(inverse); inverse.mapPoints(point)
        point[0] >= 0 && point[0] < it.width && point[1] >= 0 && point[1] < it.height
    }
    private fun cropHandleAt(x: Float, y: Float) = screenshotHandleAt(crop,x,y,dp(4).toFloat(),dp(1).toFloat())
    fun canQuickCopyAt(x: Float, y: Float): Boolean = !disposed && !busy && !textTool && textInput == null &&
        crop.contains(x, y) && cropHandleAt(x, y) == null &&
        textHandleAt(x, y) == null && textAt(x, y) == null
    private fun textHandleAt(x: Float, y: Float): ScreenshotTextHandle? {
        val view = selectedText?.takeIf { it.parent === photoView && shape == null } ?: return null
        val points = screenshotTextPoints(view)
        val radius = dp(6).toFloat()
        val closest = listOf(0,2,4,6,8).map { it to ((x-points[it])*(x-points[it])+(y-points[it+1])*(y-points[it+1])) }
            .filter { it.second <= radius*radius }.minByOrNull { it.second }?.first ?: return null
        return if (closest == 8) ScreenshotTextHandle.ROTATE else ScreenshotTextHandle.SCALE
    }
    private fun startTextGesture(view: View, kind: ScreenshotTextHandle, x: Float, y: Float) {
        val points = screenshotTextPoints(view)
        val gesture = TextGesture(view,kind,ScreenshotTextTransform(view.scaleX,view.rotation),points[10],points[11],x,y,view.translationX,view.translationY)
        textGesture = gesture
        if (kind == ScreenshotTextHandle.MOVE) {
            longPress = Runnable {
                if (textGesture === gesture) {
                    textGesture = null
                    val label = view.findViewById<TextView>(ja.burhanrashid52.photoeditor.R.id.tvPhotoEditorText)
                    textEntry(view,label?.text?.toString().orEmpty())
                }
            }.also { postDelayed(it,android.view.ViewConfiguration.getLongPressTimeout().toLong()) }
        }
    }
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) tooltip.dismiss()
        if (busy) return true
        if (finishTextTouch) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) finishTextTouch = false
            return true
        }
        textInput?.let { input ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                val point = floatArrayOf(event.x-input.left,event.y-input.top)
                val inverse = android.graphics.Matrix()
                input.matrix.invert(inverse); inverse.mapPoints(point)
                if (point[0] < 0 || point[1] < 0 || point[0] >= input.width || point[1] >= input.height) {
                    applyText?.invoke(); finishTextTouch = true; return true
                }
            }
            return super.dispatchTouchEvent(event)
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val textHandle = textHandleAt(event.x,event.y)
            if (textHandle != null) { startTextGesture(checkNotNull(selectedText),textHandle,event.x,event.y); return true }
            handle = cropHandleAt(event.x,event.y)
            if (handle == null && shape == null && crop.contains(event.x,event.y)) {
                selectedText = textAt(event.x,event.y)
                if (textTool) {
                    val label = selectedText?.findViewById<TextView>(ja.burhanrashid52.photoeditor.R.id.tvPhotoEditorText)
                    textEntry(selectedText,label?.text?.toString().orEmpty(),event.x,event.y)
                    finishTextTouch = true; return true
                }
                selectedText?.let { startTextGesture(it,ScreenshotTextHandle.MOVE,event.x,event.y); updateProperties(); return true }
                handle = ScreenshotHandle.MOVE
                updateProperties()
            }
            if (handle != null) { originalCrop = crop; startX = event.x; startY = event.y; return true }
            if (!crop.contains(event.x,event.y)) return true
        }
        textGesture?.let { gesture ->
            when(event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (abs(event.x-gesture.startX)+abs(event.y-gesture.startY) > dp(6)) { longPress?.let(::removeCallbacks); longPress = null }
                    if (gesture.handle == ScreenshotTextHandle.MOVE) {
                        gesture.view.translationX = gesture.translationX + event.x-gesture.startX
                        gesture.view.translationY = gesture.translationY + event.y-gesture.startY
                    } else {
                        val transform = screenshotTextTransform(gesture.initial,gesture.handle,gesture.centerX,gesture.centerY,gesture.startX,gesture.startY,event.x,event.y)
                        gesture.view.scaleX = transform.scale;gesture.view.scaleY = transform.scale;gesture.view.rotation = transform.rotation
                    }
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPress?.let(::removeCallbacks);longPress = null;textGesture = null
                    if(event.actionMasked == MotionEvent.ACTION_UP) {
                        val target = gesture.view
                        val finalScale = target.scaleX;val finalRotation = target.rotation
                        val finalX = target.translationX;val finalY = target.translationY
                        if (finalScale != gesture.initial.scale || finalRotation != gesture.initial.rotation || finalX != gesture.translationX || finalY != gesture.translationY) {
                            rememberChange(EditChange({
                                target.scaleX=gesture.initial.scale;target.scaleY=gesture.initial.scale;target.rotation=gesture.initial.rotation
                                target.translationX=gesture.translationX;target.translationY=gesture.translationY
                            }, {
                                target.scaleX=finalScale;target.scaleY=finalScale;target.rotation=finalRotation;target.translationX=finalX;target.translationY=finalY
                            }))
                        }
                    }
                    if(event.actionMasked == MotionEvent.ACTION_CANCEL) {
                        gesture.view.scaleX = gesture.initial.scale;gesture.view.scaleY = gesture.initial.scale;gesture.view.rotation = gesture.initial.rotation
                        gesture.view.translationX = gesture.translationX;gesture.view.translationY = gesture.translationY
                    }
                    invalidate()
                }
            }
            return true
        }
        handle?.let { active ->
            when(event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    crop = screenshotResize(originalCrop,active,(event.x-startX).roundToInt(),(event.y-startY).roundToInt(),frame.width,frame.height,dp(12))
                    invalidate()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { handle = null }
            }
            return true
        }
        return super.dispatchTouchEvent(event)
    }
    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (child !== photoView && child !== textInput) return super.drawChild(canvas,child,drawingTime)
        val checkpoint = canvas.save(); canvas.clipRect(crop.left,crop.top,crop.right,crop.bottom)
        val result = super.drawChild(canvas,child,drawingTime); canvas.restoreToCount(checkpoint)
        if (child === photoView) { drawCrop(canvas); drawTextSelection(canvas) }
        return result
    }
    private fun drawTextSelection(canvas: Canvas) {
        val view = selectedText?.takeIf { it.parent === photoView && shape == null && textInput == null } ?: return
        val p = screenshotTextPoints(view)
        pen.color = Color.rgb(52,140,242);pen.style = Paint.Style.STROKE;pen.strokeWidth = dp(1).toFloat().coerceAtLeast(1.5f)
        canvas.drawPath(android.graphics.Path().apply { moveTo(p[0],p[1]);for(i in 2..6 step 2) lineTo(p[i],p[i+1]);close() },pen)
        canvas.drawLine((p[0]+p[2])/2,(p[1]+p[3])/2,p[8],p[9],pen)
        for(i in listOf(0,2,4,6,8)) {
            val r = dp(if(i==8) 5 else 4).toFloat()
            pen.style = Paint.Style.FILL;pen.color = Color.WHITE
            if(i==8) canvas.drawCircle(p[i],p[i+1],r,pen) else canvas.drawRect(p[i]-r,p[i+1]-r,p[i]+r,p[i+1]+r,pen)
            pen.style = Paint.Style.STROKE;pen.color = Color.rgb(52,140,242)
            if(i==8) canvas.drawCircle(p[i],p[i+1],r,pen) else canvas.drawRect(p[i]-r,p[i+1]-r,p[i]+r,p[i+1]+r,pen)
        }
    }

    private fun drawCrop(canvas: Canvas) {
        pen.color = Color.rgb(52,140,242);pen.style = Paint.Style.STROKE;pen.strokeWidth = dp(1).toFloat().coerceAtLeast(1.5f)
        canvas.drawRect(crop.left.toFloat(),crop.top.toFloat(),crop.right.toFloat(),crop.bottom.toFloat(),pen)
        for (point in ScreenshotHandle.entries.filter { it != ScreenshotHandle.MOVE }) {
            val x = when(point.horizontal) { -1 -> crop.left.toFloat();1 -> crop.right.toFloat();else -> crop.left + crop.width/2f }
            val y = when(point.vertical) { -1 -> crop.top.toFloat();1 -> crop.bottom.toFloat();else -> crop.top + crop.height/2f }
            val r = dp(3).toFloat();pen.style=Paint.Style.FILL;pen.color=Color.WHITE;canvas.drawRect(x-r,y-r,x+r,y+r,pen)
            pen.style=Paint.Style.STROKE;pen.color=Color.rgb(52,140,242);canvas.drawRect(x-r,y-r,x+r,y+r,pen)
        }
    }
    fun dispose() {
        tooltip.dispose(); tooltipRootRef = null
        longPress?.let(::removeCallbacks); longPress = null; textGesture = null; disposed = true
        textInput?.windowToken?.let { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(it,0) }
        textInput?.let(::removeView); editingText?.alpha = 1f; editingText = null
        textInput = null; textEditing = false; applyText = null; panelRootRef = null
        scope.cancel(); editor.clearAllViews(); photoView.source.setImageDrawable(null)
    }
    override fun onDraw(canvas: Canvas) { canvas.drawBitmap(frame,0f,0f,null);canvas.drawColor(0x88000000.toInt()) }
}
