package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import com.pico.spatial.ui.design.windows.SpatialPopup
import com.pico.spatial.ui.design.windows.rememberSpatialPopupPositionProvider
import com.pico.spatial.ui.design.windows.popup.HorizontalPlacement
import com.pico.spatial.ui.design.windows.popup.VerticalPlacement
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.disableSpatialHoverEffect
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.PopupProperties
import com.pico.spatial.ui.design.*
import com.zkwz.spatialstudio.files.*
import java.io.File
import kotlinx.coroutines.*

/** APK-owned colors shared with the screenshot toolbar; native PicoTheme roles stay unchanged. */
internal object FileManagerColors {
    val Surface = Color(0xFFDDE1E5) // design-style: fixed-figma-color user-requested neutral palette, Surface
    val Menu = Color(0xFFF8F9FB) // design-style: fixed-figma-color user-requested neutral palette, Menu
    val Field = Color(0xFFCDD3D9) // design-style: fixed-figma-color user-requested neutral palette, Field
    val Danger = Color(0xFFB3261E) // design-style: fixed-figma-color user-requested neutral palette, Danger
    val Ink = Color(ScreenshotUi.INK)
    val Selected = Color(0xFFB9D2E8) // design-style: fixed-figma-color user-requested neutral palette, Selected
    val Secondary = Ink.copy(alpha = .7f)
}

enum class FileBrowserMode { OPEN, SAVE, MANAGE }
data class FileContextAction(val label: String, val perform: () -> Unit)

data class FileBrowserRequest(val title: String, val mode: FileBrowserMode = FileBrowserMode.OPEN, val extensions: Set<String>? = null)

/** Use the same constructor for every system app. It grants no access outside these explicit roots. */
fun androidFileRepository(context: Context): FileRepository {
    val files = context.filesDir.canonicalFile
    val home = File(files, "linux/home")
    require(home.canonicalFile.toPath().startsWith(files.toPath()))
    val shared = listOf(Environment.getExternalStorageDirectory()) +
        context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty().mapNotNull { it.directory }
    return FileRepository(home, shared)
}

/** Parent-owned SDK spatial child window, also safe over small screenshot pins. No Activity launch. */
@Composable
fun FileManagerSubwindow(onDismiss: () -> Unit, onAttach: (View) -> Unit = {}, onDetach: (View) -> Unit = {}, size: DpSize = DpSize(360.dp, 480.dp), visible: Boolean = true, position: androidx.compose.ui.window.PopupPositionProvider? = null, content: @Composable () -> Unit) {
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val dismiss by rememberUpdatedState(onDismiss)
    FileManagerPopup(visible = visible, onDismiss = {
        if (provider.windowHost.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) dismiss()
    }, modifier = Modifier.requiredSize(size), cornerRadius = 12.dp,
        position = position ?: rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.center(), verticalPlacement = VerticalPlacement.center()),
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = false, clippingEnabled = false, usePlatformDefaultWidth = false),
        onAttach = onAttach, onDetach = onDetach) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent { key ->
            val event = key.nativeKeyEvent
            if (event.keyCode !in setOf(android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_ESCAPE)) false
            else {
                if (visible && event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                    (event.keyCode != android.view.KeyEvent.KEYCODE_BACK || provider.windowHost.backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis()))) dismiss()
                true
            }
        }) { content(); HostPcKeyboardAnchor() }
    }
}

/** The reusable browser body. Embed directly for the app, or in FileManagerSubwindow for a picker. */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun FileManagerPanel(
    repository: FileRepository,
    request: FileBrowserRequest,
    directory: String,
    navigate: (String) -> Unit,
    choose: (FileEntry) -> Unit,
    close: () -> Unit,
    modifier: Modifier = Modifier,
    selectedPath: String? = null,
    enabled: Boolean = true,
    refresh: Int = 0,
    cornerRadius: Dp = 16.dp,
    activate: (FileEntry) -> Unit = choose,
    clearSelection: () -> Unit = {},
    contextActions: (FileEntry?) -> List<FileContextAction> = { emptyList() },
    contextSelected: (FileEntry) -> Unit = {},
    contextPosition: (IntOffset) -> Unit = {},
    visibleEntries: (List<FileEntry>) -> Unit = {},
    writableChanged: (Boolean) -> Unit = {},
    buttonModifier: (String) -> Modifier = { Modifier },
    multiSelect: Boolean = false,
    selectedPaths: Set<String> = emptySet(),
    headerActions: @Composable RowScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val english = LocalConfiguration.current.locales[0].language != "zh"
    fun label(zh: String, en: String) = if (english) en else zh
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by provider.fileBrowserPreferences.collectAsState<FileBrowserPreferences, FileBrowserPreferences?>(null)
    val hidden = preferences?.showHidden ?: false
    var preferenceFailed by remember { mutableStateOf(false) }
    var quickOpen by remember { mutableStateOf(false) }
    var contextTarget by remember { mutableStateOf<FileMenuTarget?>(null) }
    var lastContextTarget by remember { mutableStateOf<FileMenuTarget?>(null) }
    LaunchedEffect(directory, hidden) { contextTarget = null; quickOpen = false }
    val scope = remember(repository) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val model = remember(repository) { FileBrowserModel(repository, scope) }
    DisposableEffect(model) { onDispose { model.close(); scope.cancel() } }
    val state by model.state.collectAsState()
    LaunchedEffect(model, directory, request.extensions, hidden, refresh) { model.load(directory, request.extensions, hidden) }
    val entries = if (state.loading || state.path != directory) emptyList() else state.listing?.entries.orEmpty()
    val currentVisible by rememberUpdatedState(visibleEntries)
    val currentWritable by rememberUpdatedState(writableChanged)
    DisposableEffect(entries) { currentVisible(entries); onDispose { currentVisible(emptyList()) } }
    SideEffect { currentWritable(state.path == directory && state.listing?.writable == true && !state.loading) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun go(path: String) { if (!enabled) return; focus.clearFocus(); keyboard?.hide(); navigate(repository.normalize(path, directory)) }
    PicoTheme {
        CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink) {
            // design-style: opaque-root — matches the screenshot toolbar, SDK window material is disabled.
            Column(modifier.fillMaxSize().handProtectedContent().clearSelectionOnBackground(enabled) { focus.clearFocus(); keyboard?.hide(); clearSelection() }.background(FileManagerColors.Surface, RoundedCornerShape(cornerRadius))
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(request.title, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    if (request.mode == FileBrowserMode.MANAGE) headerActions()
                    else FileIcon(PlayerSymbol.CLOSE, label("关闭", "Close"), modifier = buttonModifier("cancel"), onClick = close)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    FileIcon(PlayerSymbol.UP, label("上一级", "Up"), enabled = enabled && repository.parent(directory) != null,
                        modifier = buttonModifier("up"), onClick = { repository.parent(directory)?.let(::go) })
                    FilePathField(directory, english, Modifier.weight(1f), enabled = enabled, fieldTag = if (request.mode == FileBrowserMode.SAVE) "screenshot-save-path" else "file-manager-path", navigate = ::go)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    FileTextAction(label("主目录", "Home"), enabled, buttonModifier("home")) { go(repository.homePath) }
                    FileTextAction(label("共享存储", "Shared"), enabled, buttonModifier("shared")) { go("/mnt/shared") }
                    Box {
                        FileTextAction(label("快捷访问", "Quick access"), enabled) { quickOpen = true }
                        FileManagerMenu(visible = quickOpen, onDismissRequest = { quickOpen = false }) {
                            val paths = preferences?.quickAccess.orEmpty()
                            if (paths.isEmpty()) Text(label("暂无快捷访问", "No shortcuts"), Modifier.padding(8.dp), color = FileManagerColors.Secondary, fontSize = 13.sp)
                            paths.forEach { path -> FileMenuRow(path.substringAfterLast('/').ifEmpty { "/" },
                                trailingIcon = { FileIcon(PlayerSymbol.CLOSE, label("移除快捷访问", "Remove shortcut"), onClick = {
                                    provider.editFileQuickAccess(path, false) { preferenceFailed = !it }
                                }) }, onClick = { quickOpen = false; go(path) }) }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text(label("显示隐藏文件", "Show hidden files"), fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = hidden, onCheckedChange = { provider.saveFileBrowserHidden(it) { ok -> preferenceFailed = !ok } }, enabled = enabled && preferences != null)
                }
                if (preferenceFailed) Text(label("设置保存失败", "Unable to save preference"), color = PicoTheme.colorScheme.error, fontSize = 12.sp)
                val listState = rememberLazyListState()
                LaunchedEffect(directory, hidden) { listState.scrollToItem(0) }
                var listOrigin by remember { mutableStateOf(Offset.Zero) }
                val density = LocalDensity.current
                var rowHeightPx by remember(directory, density.fontScale) { mutableIntStateOf(0) }
                fun showContext(entry: FileEntry?, point: Offset) {
                    val actions = if (enabled) contextActions(entry) else emptyList()
                    if (actions.isNotEmpty()) {
                        if (entry != null) contextSelected(entry)
                        contextPosition(point.round())
                        contextTarget = FileMenuTarget(point.round(), entry, actions)
                        lastContextTarget = contextTarget
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { listOrigin = it.positionInWindow() }
                    .blankFileActions(enabled, { clearSelection() }, { point -> showContext(null, listOrigin + point) })) {
                    when {
                        state.loading || state.path != directory -> Text(label("正在读取…", "Loading…"))
                        state.failed -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(label("无法打开此文件夹", "Unable to open this folder"))
                            FileButton({ model.load(directory, request.extensions, hidden) }) { Text(label("重试", "Retry")) }
                        }
                        entries.isEmpty() -> Text(label("没有可显示的文件", "No matching files"), color = FileManagerColors.Secondary)
                        else -> {
                            val rowHeight = if (rowHeightPx > 0) with(density) { rowHeightPx.toDp() } else 40.dp
                            val blankHeight = maxOf(96.dp, maxHeight - (rowHeight + 2.dp) * entries.size)
                            LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp).hostDragScroll(listState), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                items(entries, key = { it.path }) { entry ->
                                    Box {
                                        var rowOrigin by remember { mutableStateOf(Offset.Zero) }
                                        var downPoint by remember { mutableStateOf(Offset.Zero) }
                                        val openContext: (Offset) -> Unit = { point -> showContext(entry, rowOrigin + point) }
                                        val selected = entry.path == selectedPath || entry.path in selectedPaths
                                        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).onSizeChanged { rowHeightPx = it.height }.onGloballyPositioned { rowOrigin = it.positionInWindow() }
                                            .background(if (selected) FileManagerColors.Selected else Color.Transparent, RoundedCornerShape(6.dp))
                                            .semantics { this.selected = selected; if (multiSelect) role = Role.Checkbox }
                                            .pointerInput(entry.path) { awaitPointerEventScope { while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                if (event.type == PointerEventType.Press) event.changes.firstOrNull()?.let { downPoint = it.position }
                                            } } }
                                            .secondaryClick(enabled, openContext)
                                            .combinedClickable(enabled = enabled, onLongClick = { openContext(downPoint) },
                                                onDoubleClick = if (request.mode == FileBrowserMode.MANAGE && !multiSelect) ({ focus.clearFocus(); keyboard?.hide(); activate(entry) }) else null,
                                                onClick = {
                                                if (entry.directory && request.mode != FileBrowserMode.MANAGE) go(entry.path)
                                                else { focus.clearFocus(); keyboard?.hide(); choose(entry) }
                                            }).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (multiSelect) { FileSelectionCircle(selected); Spacer(Modifier.width(8.dp)) }
                                            Box(Modifier.width(36.dp).height(22.dp), contentAlignment = Alignment.Center) {
                                                if (entry.directory) PlayerGlyph(PlayerSymbol.FOLDER, FileManagerColors.Ink)
                                                else CommonFileTypes.label(entry.name)?.let { suffix ->
                                                    Text(suffix, color = FileManagerColors.Secondary, fontWeight = FontWeight.SemiBold,
                                                        fontSize = minOf(8f, 48f / suffix.length).sp,
                                                        maxLines = 1, overflow = TextOverflow.Clip)
                                                }
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(entry.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                        }
                                    }
                                }
                                item(key = "file-list-blank-area") {
                                    var blankOrigin by remember { mutableStateOf(Offset.Zero) }
                                    Box(Modifier.fillMaxWidth().height(blankHeight).onGloballyPositioned { blankOrigin = it.positionInWindow() }
                                        .blankFileActions(enabled, { clearSelection() }, { point -> showContext(null, blankOrigin + point) }))
                                }
                            }
                            if (listState.canScrollBackward || listState.canScrollForward) BasicScrollIndicator(
                                state = rememberScrollIndicatorState(listState), modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(12.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                                colors = ScrollIndicatorDefaults.scrollIndicatorColors(trackColor = FileManagerColors.Ink.copy(alpha = .12f), indicatorColor = FileManagerColors.Secondary, scrollMarksColor = FileManagerColors.Secondary, backgroundColor = Color.Transparent))
                        }
                    }
                }
                if (state.listing?.truncated == true) Text(label("文件过多，仅显示前1000项", "Showing the first 1,000 entries"), fontSize = 12.sp)
                footer()
            }
            (contextTarget ?: lastContextTarget)?.let { target ->
                FileManagerMenu(visible = contextTarget != null, onDismissRequest = { contextTarget = null }, position = FileMenuPointPosition(target.point)) {
                    target.actions.forEach { action -> FileMenuRow(action.label, onClick = { contextTarget = null; action.perform() }) }
                }
            }
        }
    }
}

@Composable
internal fun FileButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    selected: Boolean = false, content: @Composable RowScope.() -> Unit) {
    Button(onClick, modifier = modifier, enabled = enabled, size = ButtonDefaults.Small,
        colors = ButtonDefaults.buttonColors(containerColor = if (selected) FileManagerColors.Selected else FileManagerColors.Ink.copy(alpha = .2f),
            contentColor = FileManagerColors.Ink), shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), content = content)
}

@Composable
internal fun FilePathField(directory: String, english: Boolean, modifier: Modifier, fieldTag: String, enabled: Boolean, navigate: (String) -> Unit) {
    var value by remember(directory) { mutableStateOf(directory) }
    var editor by remember { mutableStateOf<HostPcEditText?>(null) }
    var focused by remember { mutableStateOf(false) }
    var invalid by remember { mutableStateOf(false) }
    val currentNavigate by rememberUpdatedState(navigate)
    fun submit() { val input = editor?.text?.toString() ?: value; runCatching { currentNavigate(input) }.onSuccess { editor?.clearFocus(); invalid = false }.onFailure { invalid = true } }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).spatialHoverEffect(style = SpatialHoverStyle.Highlight).background(FileManagerColors.Field, RoundedCornerShape(10.dp)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).padding(horizontal = 8.dp).disableSpatialHoverEffect(disabled = true)) {
                FileTextField(value, { value = it; invalid = false }, Modifier.fillMaxWidth().alpha(if (focused) 1f else 0f), fieldTag, path = true,
                    onSubmit = ::submit, enabled = enabled, highlight = false, onFocus = { focused = it; if (!it) value = directory }, onEditor = { editor = it })
                if (!focused) AndroidView(factory = { context -> android.widget.TextView(context).apply {
                    tag = "$fieldTag-display"; setSingleLine(true); setHorizontallyScrolling(false)
                    ellipsize = android.text.TextUtils.TruncateAt.START
                    gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
                    textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    textSize = 14f; setTextColor(ScreenshotUi.INK); setPadding(8, 0, 8, 0)
                } }, modifier = Modifier.fillMaxWidth().height(40.dp), update = { display ->
                    display.text = directory; display.isEnabled = enabled
                    display.setOnClickListener { if (enabled) editor?.requestFocus() }
                })
            }
            if (focused) FileIcon(PlayerSymbol.GO, if (english) "Go" else "前往", enabled = enabled, onClick = ::submit)
        }
        if (invalid) Text(if (english) "Invalid path" else "路径无效", color = PicoTheme.colorScheme.error, fontSize = 12.sp)
    }
}

/** Native spatial popup with the same surface and compact rows as its owning file window. */
@Composable
internal fun FileManagerMenu(onDismissRequest: () -> Unit, position: androidx.compose.ui.window.PopupPositionProvider? = null, visible: Boolean = true, width: Dp = 240.dp, height: Dp? = null, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val bounds = Modifier.width(width).then(if (height != null) Modifier.height(height) else Modifier.heightIn(max = 360.dp))
    FileManagerPopup(visible = visible, onDismiss = onDismissRequest, modifier = bounds, cornerRadius = 8.dp,
        position = position ?: rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.alignStart(), verticalPlacement = VerticalPlacement.below(offset = 4.dp)),
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true, clippingEnabled = false, usePlatformDefaultWidth = false)) {
        PicoTheme { CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink) {
            // design-style: opaque-root — explicit light file surface, system popup material disabled.
            Box(bounds.background(FileManagerColors.Menu, RoundedCornerShape(8.dp))
                .padding(4.dp)) {
                Column(Modifier.fillMaxWidth().hostDragScroll(scroll).verticalScroll(scroll), content = content)
                ScrollIndicator(state = scroll, orientation = Orientation.Vertical, minVisibleSize = Dp.Unspecified,
                    colors = ScrollIndicatorDefaults.scrollIndicatorColors(indicatorColor = FileManagerColors.Secondary))
            }
        } }
    }
}

@Composable
internal fun FileMenuRow(title: String, leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth(), size = ButtonDefaults.Small,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = FileManagerColors.Ink)) {
        leadingIcon?.let { it(); Spacer(Modifier.width(8.dp)) }
        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, textAlign = TextAlign.Start)
        trailingIcon?.invoke()
    }
}

@Composable
internal fun FileIcon(symbol: PlayerSymbol, description: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(28.dp).semantics { contentDescription = description },
        size = ButtonDefaults.Small, colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = FileManagerColors.Ink)) {
        PlayerGlyph(symbol, FileManagerColors.Ink)
    }
}

@Composable
internal fun FileTextAction(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier, size = ButtonDefaults.Small,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = FileManagerColors.Ink)) { Text(text, fontSize = 13.sp) }
}

/** Child controls consume their own taps; only unhandled background taps clear selection. */
@Composable
private fun Modifier.clearSelectionOnBackground(enabled: Boolean, clear: () -> Unit): Modifier {
    val current by rememberUpdatedState(clear)
    return pointerInput(enabled) { if (enabled) detectTapGestures(onTap = { current() }) }
}

/** Consume a secondary press before clickable can treat it as a primary action. */
@Composable
private fun Modifier.secondaryClick(enabled: Boolean, action: (Offset) -> Unit): Modifier {
    val current by rememberUpdatedState(action)
    return pointerInput(enabled) {
    awaitPointerEventScope {
        var pressed = false
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (enabled && event.buttons.isSecondaryPressed) {
                if (!pressed && event.type == PointerEventType.Press) { pressed = true; current(event.changes.firstOrNull()?.position ?: Offset.Zero) }
                event.changes.forEach { it.consume() }
            } else if (pressed) { event.changes.forEach { it.consume() }; pressed = false }
        }
    }
}
}

/** HostPcEditText is required to share the existing full-PC keyboard and Chinese input protocol. */
@Composable
internal fun FileTextField(value: String, changed: (String) -> Unit, modifier: Modifier = Modifier,
    fieldTag: String, path: Boolean = false, onSubmit: () -> Unit = {}, onFocus: (Boolean) -> Unit = {}, onEditor: (HostPcEditText?) -> Unit = {}, hint: String = "", enabled: Boolean = true, highlight: Boolean = true) {
    val host = LocalHostKeyboardController.current
    val full = LocalHostFullKeyboard.current
    val currentChanged by rememberUpdatedState(changed)
    val currentSubmit by rememberUpdatedState(onSubmit)
    val currentFocus by rememberUpdatedState(onFocus)
    AndroidView(factory = { context -> HostPcEditText(context).apply {
        tag = fieldTag; keyboard = host; setSingleLine(true); textSize = 14f; setHint(hint); setHintTextColor(0xff5b6b7c.toInt())
        setTextColor(ScreenshotUi.INK); setBackgroundColor(android.graphics.Color.TRANSPARENT); setPadding(8, 0, 8, 0)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = (if (path) android.view.inputmethod.EditorInfo.IME_ACTION_GO else android.view.inputmethod.EditorInfo.IME_ACTION_DONE) or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        filters = arrayOf(android.text.InputFilter.LengthFilter(if (path) 4096 else 255)); setText(value)
        setOnFocusChangeListener { _, focused -> currentFocus(focused); if (focused) setSelection(length()) }
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { currentChanged(s?.toString().orEmpty()) }
        })
        setOnEditorActionListener { _, _, _ -> currentSubmit(); true }; onEditor(this)
    } }, modifier = modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).then(
        if (highlight) Modifier.spatialHoverEffect(style = SpatialHoverStyle.Highlight) else Modifier.disableSpatialHoverEffect(disabled = true)), onRelease = { onEditor(null) }, update = { view ->
        view.keyboard = host; view.showSoftInputOnFocus = !full; view.isEnabled = enabled
        view.ellipsize = if (path && !view.hasFocus()) android.text.TextUtils.TruncateAt.START else null
        if (!view.hasFocus() && view.text.toString() != value) view.setText(value)
    })
}

private data class FileMenuTarget(val point: IntOffset, val entry: FileEntry?, val actions: List<FileContextAction>)

internal class FileMenuPointPosition(private val point: IntOffset) : androidx.compose.ui.window.PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) = point
}

/** Row controls consume their presses first; only unused list space owns creation actions. */
@Composable
private fun Modifier.blankFileActions(enabled: Boolean, clear: () -> Unit, context: (Offset) -> Unit): Modifier {
    val currentClear by rememberUpdatedState(clear)
    val currentContext by rememberUpdatedState(context)
    return this.pointerInput(enabled) {
        if (enabled) detectTapGestures(onTap = { currentClear() }, onLongPress = { currentContext(it) })
    }.pointerInput(enabled) {
        awaitPointerEventScope {
            var held = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (enabled && event.buttons.isSecondaryPressed && event.type == PointerEventType.Press && event.changes.none { it.isConsumed }) {
                    held = true; currentContext(event.changes.firstOrNull()?.position ?: Offset.Zero)
                }
                if (held) { event.changes.forEach { it.consume() }; if (!event.buttons.isSecondaryPressed) held = false }
            }
        }
    }
}
