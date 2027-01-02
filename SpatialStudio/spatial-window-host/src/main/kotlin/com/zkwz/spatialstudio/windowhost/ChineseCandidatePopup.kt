@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.graphics.RectF
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceSpatialPopup as SpatialPopup
import kotlin.math.roundToInt

/** Same PICO layer-depth contract used by SDK 6.1.9, in native integer units, not dp/meters. */
private class ChineseCandidateDepth {
    private val attributesType=Class.forName("android.view.ISpaceWindowAttributes")
    private val attributes=Class.forName("android.view.SpaceWindowManager")
        .getMethod("getSpaceWindowAttributes",WindowManager.LayoutParams::class.java)
    private val setDepth=attributesType.getMethod("setSpaceLayerDepth",Int::class.javaPrimitiveType)
    private val depth=((attributesType.getMethod("getLayerDepthBaseX2").invoke(null) as Int)/2f).roundToInt()
    fun apply(params: WindowManager.LayoutParams) {setDepth.invoke(attributes.invoke(null,params),depth)}
}

/** Retain the SDK popup, its native depth, and the hidden state's non-touchable window flag. */
@Composable
private fun ChineseCandidateSharedDepth(visible: Boolean) {
    val view=LocalView.current
    val window=remember(view) {
        generateSequence(view) {it.parent as? View}.filterIsInstance<DialogWindowProvider>().first().window
    }
    val currentVisible by rememberUpdatedState(visible)
    val touchFlag=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    DisposableEffect(window) {
        val depth=ChineseCandidateDepth()
        val previous=window.callback
        val callback=object: Window.Callback by previous {
            override fun onWindowAttributesChanged(attrs: WindowManager.LayoutParams) {
                depth.apply(attrs)
                attrs.flags=if(currentVisible)attrs.flags and touchFlag.inv() else attrs.flags or touchFlag
                previous.onWindowAttributesChanged(attrs)
            }
        }
        window.callback=callback
        window.attributes=window.attributes
        onDispose {if(window.callback===callback)window.callback=previous}
    }
    SideEffect {
        val desired=if(visible)0 else touchFlag
        if(window.attributes.flags and touchFlag!=desired)window.setFlags(desired,touchFlag)
    }
}

/** Existing Shared candidate palette, also used by Stage attachments. */
private object ChineseCandidateColors {
    val Surface=Color(0xF0202228) // design-style: fixed-figma-color existing Shared candidate surface
    val Preedit=Color(0xFF9DC8FF) // design-style: fixed-figma-color existing Shared preedit
    val Selected=Color(0xFF3E6092) // design-style: fixed-figma-color existing Shared selection
    val Label=Color(0xFFADB4C2) // design-style: fixed-figma-color existing Shared candidate label
}

/** Cursor coordinates and popup offsets use the same parent-window pixels; depth is separate. */
internal class ChineseCandidatePosition(private val left: Int, private val top: Int, private val bottom: Int, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize): IntOffset {
        val limit = if (anchorBounds.width > 1 && anchorBounds.height > 1) anchorBounds else IntRect(IntOffset.Zero, windowSize)
        val x = left.coerceIn(limit.left, (limit.right - popupContentSize.width).coerceAtLeast(limit.left))
        return IntOffset(x, bottom + gap)
    }
}

private const val QUICK_INPUT_LINE_HEIGHT = 1.25f

@Composable
internal fun rememberCursorPosition(cursor: RectF): ChineseCandidatePosition {
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    return remember(cursor.left, cursor.top, cursor.bottom, gap) {
        ChineseCandidatePosition(cursor.left.toInt(), cursor.top.toInt(), cursor.bottom.toInt(), gap)
    }
}

/** Presentation of the owning window's existing keyboard action, not another input session. */
internal class CursorKeyboardControl(val open: () -> Unit,
    val attach: (View) -> Unit, val detach: (View) -> Unit, val editorEpoch: Long)

@Composable
private fun CursorKeyboardButton(control: CursorKeyboardControl) {
    val bounds=remember {android.graphics.Rect()}
    Box(Modifier.size(36.dp)) {
        WorkspaceIconButton(onClick=control.open,
            modifier=Modifier.fillMaxSize().focusProperties {canFocus=false}
                .semantics {testTag="cursor-keyboard-shortcut"}.onGloballyPositioned {coordinates ->
                    val rect=coordinates.boundsInWindow()
                    bounds.set(rect.left.roundToInt(),rect.top.roundToInt(),rect.right.roundToInt(),rect.bottom.roundToInt())
                },
            size=IconButtonDefaults.Small,
            colors=ButtonDefaults.buttonColors(containerColor=ChineseCandidateColors.Surface,
                contentColor=Color(windowControlInactive))) {
            Icon(painterResource(R.drawable.ic_full_keyboard),
                stringResource(R.string.side_control_keyboard_hint),
                modifier=Modifier.size(20.dp))
        }
        // The inspection endpoint stays noninteractive; its bounds refer to the real SDK button.
        AndroidView(factory={context ->FullKeyboardShortcut(context).also(control.attach)},
            modifier=Modifier.size(0.dp),update={
                it.touchBounds=bounds;it.presentation="cursor"
                it.alpha=0f;it.isClickable=false;it.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },onRelease=control.detach)
    }
}

internal val ChineseCandidatePanel.hasComposition: Boolean
    get() = preedit.isNotEmpty() || candidates.isNotEmpty()

/** Retain a mounted candidate only while the same real editor generation owns its results. */
@Composable
internal fun rememberCandidateSurface(panel: ChineseCandidatePanel?, keyboard: CursorKeyboardControl?,
    preview: List<QuickInputEntry>?): Boolean {
    var displayed by remember(panel?.windowId, panel?.epoch) { mutableStateOf(false) }
    val composing = panel?.hasComposition == true
    SideEffect { if (composing) displayed = true }
    return preview != null || composing || keyboard != null || panel != null && displayed
}

/** Compact input panel attached to the focused application's cursor, with no editor-focus transfer. */
@Composable
internal fun ChineseCandidatePopup(panel: ChineseCandidatePanel, cursor: RectF, input: ChineseInputController?, scalePercent: Int,
    attach: (View) -> Unit, detach: (View) -> Unit, firstCandidateBounds: (RectF) -> Unit,
    keyboard: CursorKeyboardControl?, preview: List<QuickInputEntry>?) {
    val shared=LocalModelPanelContext.current==null
    val visible=panel.hasComposition || keyboard!=null || preview!=null
    val position = rememberCursorPosition(cursor)
    SpatialPopup(
        onDismissRequest = {}, popupPositionProvider = position,
        cornerRadius = 8.dp, defaultMinWidth = Dp.Unspecified, defaultMinHeight = Dp.Unspecified,
        disableMaterialBackground = true,
        motion = WorkspacePanelMotion(0, 0, 1f, 0f),
        retainedVisibility = visible,
        properties = PopupProperties(focusable = false, dismissOnBackPress = false,
            dismissOnClickOutside = false, clippingEnabled = false, usePlatformDefaultWidth = false),
    ) {
        if(shared)ChineseCandidateSharedDepth(visible)
        ChineseCandidateRow(panel,cursor,input,scalePercent,keyboard,preview,attach,detach,firstCandidateBounds)
    }
}

/** The same cursor row is hosted by a Shared popup or the existing Stage source panel. */
@Composable
internal fun ChineseCandidateRow(panel: ChineseCandidatePanel, cursor: RectF, input: ChineseInputController?, scalePercent: Int,
    keyboard: CursorKeyboardControl?, preview: List<QuickInputEntry>?,
    attach: (View) -> Unit = {}, detach: (View) -> Unit = {}, firstCandidateBounds: (RectF) -> Unit = {}) {
    if(LocalModelHoverRaster.current!=null) {
        val request=LocalModelHostFrameRequest.current
        LaunchedEffect(request,panel,scalePercent,keyboard!=null,keyboard?.editorEpoch,preview,
            cursor.left,cursor.top,cursor.right,cursor.bottom) {
            request()
            if (preview == null) input?.candidateFrameRequested(panel)
        }
    }
    val visible = panel.hasComposition || keyboard != null
    var measured by remember { mutableStateOf(IntSize.Zero) }
    PicoTheme {
        if (preview != null) {
            QuickInputList(preview, cursor, scalePercent, Modifier.onSizeChanged { measured = it })
        } else if (visible) {
            Row(Modifier.onSizeChanged { measured = it }, verticalAlignment=androidx.compose.ui.Alignment.Top) {
                if(keyboard!=null)key(keyboard.editorEpoch) {CursorKeyboardButton(keyboard)}
                if(input!=null && panel.hasComposition)
                    ChineseCandidateContent(panel,cursor,input,scalePercent,attach,detach,firstCandidateBounds)
            }
        } else {
            // Keep the native allocation, but no old text, controls, or background in the hidden frame.
            val density = LocalDensity.current
            Spacer(Modifier.size(with(density) { measured.width.toDp() }, with(density) { measured.height.toDp() }))
        }
    }
}

private fun cursorFontPixels(cursor: RectF, scalePercent: Int) =
    (cursor.height() * .9f).coerceIn(20f, 28f) * (scalePercent / 100f)

/** A read-only replacement for the candidate row. The editor and its composition stay active. */
@Composable
private fun QuickInputList(entries: List<QuickInputEntry>, cursor: RectF, scalePercent: Int, modifier: Modifier) {
    val density = LocalDensity.current
    val pixels = cursorFontPixels(cursor, scalePercent)
    val font = with(density) { pixels.toSp() }
    val lineHeight = font * QUICK_INPUT_LINE_HEIGHT
    val unit = with(density) { pixels.toDp() }
    val scroll = rememberLazyListState()
    LazyColumn(
        modifier = modifier.width(unit * 20).heightIn(max = unit * 15).handProtectedContent()
            .background(ChineseCandidateColors.Surface, RoundedCornerShape(8.dp)).workspaceScrollMotion(scroll),
        state = scroll, contentPadding = PaddingValues(unit * .6f),
        verticalArrangement = Arrangement.spacedBy(unit * .45f),
    ) {
        if (entries.isEmpty()) item {
            Text(stringResource(R.string.quick_input_list_empty), color = ChineseCandidateColors.Label, fontSize = font, lineHeight = lineHeight)
        }
        items(entries) { entry ->
            Row(Modifier.fillMaxWidth().alpha(if (entry.enabled) 1f else .5f)) {
                Text(entry.code, Modifier.width(unit * 3), color = ChineseCandidateColors.Preedit,
                    fontSize = font, lineHeight = lineHeight, fontWeight = FontWeight.Bold)
                Text(entry.text, Modifier.weight(1f), color = Color.White, fontSize = font, lineHeight = lineHeight)
            }
        }
    }
}

@Composable
internal fun ChineseCandidateContent(panel: ChineseCandidatePanel, cursor: RectF, input: ChineseInputController, scalePercent: Int,
    attach: (View) -> Unit = {}, detach: (View) -> Unit = {}, firstCandidateBounds: (RectF) -> Unit = {}) {
    val density = LocalDensity.current
    // Guest cursor height is already in physical parent-window pixels, unlike Spatial UI dp/sp.
    val scale = scalePercent / 100f
    val fontPx = cursorFontPixels(cursor, scalePercent)
    val candidateFont = with(density) { fontPx.toSp() }
    val labelFont = with(density) { (fontPx * .7f).toSp() }
    val captionFont = with(density) { (fontPx * .8f).toSp() }
    val horizontalPadding = with(density) { (8f * scale).toDp() }
    val verticalPadding = with(density) { (6f * scale).toDp() }
    val spacing = with(density) { (4f * scale).toDp() }
    // design-style: opaque-root — the shared candidate body owns its dark surface; system glass is disabled.
    val view = LocalView.current
    val full = LocalModelHoverRaster.current != null
    // The Full raster retains one compact scrolling viewport across candidate updates.
    val viewportWidth = with(density) { (fontPx * 22f).toDp() }
    val candidateHeight = with(density) { (candidateFont * 1.25f).toDp() } + verticalPadding * 2
    val viewport = if (full) Modifier.width(viewportWidth) else Modifier
    DisposableEffect(view) { attach(view.rootView); onDispose { detach(view.rootView) } }
    Column(viewport.handProtectedContent().background(ChineseCandidateColors.Surface, RoundedCornerShape(8.dp)).padding(horizontalPadding),
        verticalArrangement = Arrangement.spacedBy(spacing)) {
        if (full || panel.preedit.isNotEmpty()) Text(panel.preedit.ifEmpty { " " }, color = ChineseCandidateColors.Preedit, fontSize = captionFont,
            lineHeight = captionFont * 1.25f, maxLines = 1, softWrap = false)
        val scroll = rememberScrollState()
        Row((if (full) Modifier.height(candidateHeight) else Modifier).workspaceScrollMotion(scroll, horizontal = true).horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(spacing)) {
            panel.candidates.forEachIndexed { index, candidate ->
                Row(Modifier.background(if (index == panel.selected) ChineseCandidateColors.Selected else Color.Transparent, RoundedCornerShape(5.dp))
                    .onGloballyPositioned { coordinates ->
                        if (index == 0) coordinates.boundsInWindow().let { firstCandidateBounds(RectF(it.left, it.top, it.right, it.bottom)) }
                    }.focusProperties {canFocus=false}.clickable { input.select(panel, index) }.padding(horizontal = horizontalPadding, vertical = verticalPadding),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(spacing)) {
                    Text(candidate.label.ifEmpty { (index + 1).toString() }, color = ChineseCandidateColors.Label, fontSize = labelFont,
                        lineHeight = labelFont * 1.25f, maxLines = 1, softWrap = false)
                    Text(candidate.text, color = Color.White, fontSize = candidateFont, fontWeight = FontWeight.Medium,
                        lineHeight = candidateFont * 1.25f, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                }
            }
            if (panel.previous) Text("‹", Modifier.focusProperties {canFocus=false}.clickable { input.page(panel, false) }.padding(horizontalPadding), color = Color.White,
                fontSize = candidateFont, lineHeight = candidateFont * 1.25f)
            if (panel.next) Text("›", Modifier.focusProperties {canFocus=false}.clickable { input.page(panel, true) }.padding(horizontalPadding), color = Color.White,
                fontSize = candidateFont, lineHeight = candidateFont * 1.25f)
        }
    }
}
