package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceSwitch as Switch

import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton as IconButton

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager
import android.view.View
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.disableSpatialHoverEffect
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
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
import kotlinx.coroutines.flow.first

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
data class FileContextAction(val label: String, val enabled: Boolean = true, val perform: () -> Unit)

data class FileBrowserRequest(val title: String, val mode: FileBrowserMode = FileBrowserMode.OPEN, val extensions: Set<String>? = null)

/** Use the same constructor for every system app. It grants no access outside these explicit roots. */
fun androidFileRepository(context: Context): FileRepository {
    val files = context.filesDir.canonicalFile
    val provider = context.applicationContext as? SpatialWindowHostProvider
    val home = provider?.guestHomeDirectory ?: File(files, "linux/home")
    require(home.canonicalFile.toPath().startsWith(files.toPath()))
    val shared = listOf(Environment.getExternalStorageDirectory()) +
        context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty().mapNotNull { it.directory }
    return FileRepository(home, shared, provider?.guestHomePath ?: "/home", File(context.applicationInfo.nativeLibraryDir, "libspatial_runtime.so"))
}

/** Parent-owned SDK spatial child window, also safe over small screenshot pins. No Activity launch. */
@Composable
fun FileManagerSubwindow(onDismiss: () -> Unit, onAttach: (View) -> Unit = {}, onDetach: (View) -> Unit = {}, size: DpSize = DpSize(360.dp, 480.dp), visible: Boolean = true, position: androidx.compose.ui.window.PopupPositionProvider? = null, persistent: Boolean = false, wrapHeight: Boolean = false, content: @Composable () -> Unit) {
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val dismiss by rememberUpdatedState(onDismiss)
    WorkspaceAnimatedPopup(visible = visible, onDismiss = {
        if (!persistent && provider.windowHost.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) dismiss()
    }, modifier = if (wrapHeight) Modifier.requiredWidth(size.width) else Modifier.requiredSize(size), cornerRadius = 12.dp,
        position = position ?: rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.center(), verticalPlacement = VerticalPlacement.center()),
        properties = PopupProperties(focusable = true, dismissOnBackPress = !persistent, dismissOnClickOutside = false, clippingEnabled = false, usePlatformDefaultWidth = false),
        onAttach = onAttach, onDetach = onDetach) {
        Box((if (wrapHeight) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).onPreviewKeyEvent { key ->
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

/** A light popup owns both defaults even when its parent draws white playback controls. */
@Composable
internal fun FilePanelTheme(content: @Composable () -> Unit) {
    PicoTheme {
        CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink,
            LocalTextStyle provides LocalTextStyle.current.copy(color = FileManagerColors.Ink),
            content = content)
    }
}

@Composable
internal fun FilePanelSurface(title: String, modifier: Modifier, cornerRadius: Dp = 16.dp,
    actions: @Composable RowScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // design-style: opaque-root — matches the screenshot toolbar, SDK window material is disabled.
    Column(modifier.background(FileManagerColors.Surface, RoundedCornerShape(cornerRadius)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            actions()
        }
        content()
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
    cutPaths: Set<String> = emptySet(),
    revealPaths: Set<String> = emptySet(),
    revealRequest: Int = 0,
    pathEditingChanged: (Boolean) -> Unit = {},
    headerActions: @Composable RowScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    val english = LocalConfiguration.current.locales[0].language != "zh"
    fun label(zh: String, en: String) = if (english) en else zh
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by provider.fileBrowserPreferences.collectAsState<FileBrowserPreferences, FileBrowserPreferences?>(null)
    val hidden = preferences?.showHidden ?: false
    val notice = remember { ScreenshotNotice() }
    var quickOpen by remember { mutableStateOf(false) }
    var contextTarget by remember { mutableStateOf<FileMenuTarget?>(null) }
    var lastContextTarget by remember { mutableStateOf<FileMenuTarget?>(null) }
    LaunchedEffect(directory, hidden) { contextTarget = null; quickOpen = false }
    val scope = remember(repository) { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    val model = remember(repository) { FileBrowserModel(repository, scope) }
    DisposableEffect(model) { onDispose { model.close(); scope.cancel() } }
    val state by model.state.collectAsState()
    LaunchedEffect(model, directory, request.extensions, hidden, refresh) { model.load(directory, request.extensions, hidden) }
    val entries = state.listing?.entries.orEmpty()
    val contentReady = state.path == directory && !state.loading
    LaunchedEffect(state.failed, state.path, refresh) {
        if (state.failed && contentReady) notice.show(label("无法打开此文件夹", "Unable to open this folder"))
    }
    val currentVisible by rememberUpdatedState(visibleEntries)
    val currentWritable by rememberUpdatedState(writableChanged)
    DisposableEffect(entries, contentReady) { currentVisible(if (contentReady) entries else emptyList()); onDispose { currentVisible(emptyList()) } }
    SideEffect { if (contentReady) currentWritable(state.listing?.writable == true) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun openFailed() { notice.show(label("无法打开目标，请检查链接或访问权限", "Unable to open target. Check link or access permissions.")) }
    fun go(path: String) {
        if (!enabled) return
        focus.clearFocus(); keyboard?.hide()
        scope.launch {
            val target = withContext(Dispatchers.IO) { runCatching {
                val logical = repository.normalize(path, directory)
                require(repository.openEntry(logical).directory)
                logical
            } }
            target.fold(onSuccess = { navigate(it) }, onFailure = { openFailed() })
        }
    }
    FilePanelTheme {
        FilePanelSurface(request.title, modifier.fillMaxSize().handProtectedContent()
            .clearSelectionOnBackground(enabled) { focus.clearFocus(); keyboard?.hide(); clearSelection() },
            cornerRadius, actions = {
                if (request.mode == FileBrowserMode.MANAGE) headerActions()
                else FileIcon(PlayerSymbol.CLOSE, label("关闭", "Close"), modifier = buttonModifier("cancel"), onClick = close)
            }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                FileIcon(PlayerSymbol.UP, label("上一级", "Up"), enabled = enabled && repository.parent(directory) != null,
                    modifier = buttonModifier("up"), onClick = { repository.parent(directory)?.let(::go) })
                FilePathField(directory, english, Modifier.weight(1f), enabled = enabled, fieldTag = if (request.mode == FileBrowserMode.SAVE) "screenshot-save-path" else "file-manager-path", navigate = ::go, focusChanged = pathEditingChanged)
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
                                provider.editFileQuickAccess(path, false) { if (!it) notice.show(label("设置保存失败", "Unable to save preference")) }
                            }) }, onClick = { quickOpen = false; go(path) }) }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(label("显示隐藏文件", "Show hidden files"), fontSize = 12.sp)
                Spacer(Modifier.width(8.dp))
                Switch(checked = hidden, onCheckedChange = { provider.saveFileBrowserHidden(it) { ok -> if (!ok) notice.show(label("设置保存失败", "Unable to save preference")) } }, enabled = enabled && preferences != null)
            }
            // Directory replacement retires all previous item layers; same-directory edits still animate.
            key(state.listingPath) {
                val listState = rememberLazyListState()
                val latestContentReady by rememberUpdatedState(contentReady)
                val latestEntries by rememberUpdatedState(entries)
                LaunchedEffect(directory, revealRequest, revealPaths) {
                    if (revealPaths.isEmpty()) return@LaunchedEffect
                    snapshotFlow { latestContentReady && latestEntries.any { it.path in revealPaths } }.first { it }
                    // Wait for the lazy list to measure the newly inserted keys before deciding visibility.
                    snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it >= latestEntries.size + 1 }
                    val index = latestEntries.indexOfFirst { it.path in revealPaths }
                    val layout = listState.layoutInfo
                    val visible = layout.visibleItemsInfo.any { it.key == latestEntries[index].path && it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset }
                    if (!visible) listState.animateScrollToItem(index)
                }
                LaunchedEffect(directory, hidden) { snapshotFlow { latestContentReady }.first { it }; listState.scrollToItem(0) }
                var listOrigin by remember { mutableStateOf(Offset.Zero) }
                var rowHeightPx by remember(directory, LocalDensity.current) { mutableIntStateOf(0) }
                fun showContext(entry: FileEntry?, point: Offset) {
                    val actions = if (enabled && contentReady) contextActions(entry) else emptyList()
                    if (actions.isNotEmpty()) {
                        if (entry != null) contextSelected(entry)
                        contextPosition(point.round())
                        contextTarget = FileMenuTarget(point.round(), entry, actions)
                        lastContextTarget = contextTarget
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onGloballyPositioned { listOrigin = it.positionInWindow() }
                    .blankFileActions(enabled && contentReady, { clearSelection() }, { point -> showContext(null, listOrigin + point) })) {
                    when {
                        state.loading && state.path == directory && state.showLoading -> Text(label("正在读取…", "Loading…"))
                        state.failed && contentReady -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FileButton({ model.load(directory, request.extensions, hidden) }) { Text(label("重试", "Retry")) }
                        }
                        state.listing != null -> {
                            LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp).workspaceScrollMotion(listState), state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                items(entries, key = { it.path }) { entry ->
                                    Box(Modifier.animateItem(fadeInSpec = tween(180), placementSpec = spring(stiffness = 400f), fadeOutSpec = tween(180))) {
                                        var rowOrigin by remember { mutableStateOf(Offset.Zero) }
                                        var downPoint by remember { mutableStateOf(Offset.Zero) }
                                        val openContext: (Offset) -> Unit = { point -> showContext(entry, rowOrigin + point) }
                                        val selected = entry.path == selectedPath || entry.path in selectedPaths
                                        val opacity by animateFloatAsState(if (entry.path in cutPaths) .45f else 1f, tween(120), label = "cut-file")
                                        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).onSizeChanged { rowHeightPx = it.height }.onGloballyPositioned { rowOrigin = it.positionInWindow() }
                                            .graphicsLayer { alpha = opacity }
                                            .background(if (selected) FileManagerColors.Selected else Color.Transparent, RoundedCornerShape(6.dp))
                                            .semantics { this.selected = selected; if (entry.path in cutPaths) stateDescription = label("已剪切", "Cut"); if (multiSelect) role = Role.Checkbox }
                                            .pointerInput(entry.path) { awaitPointerEventScope { while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                                if (event.type == PointerEventType.Press) event.changes.firstOrNull()?.let { downPoint = it.position }
                                            } } }
                                            .secondaryClick(enabled && contentReady, openContext)
                                            .workspaceControlFeedback(enabled && contentReady).combinedClickable(enabled = enabled && contentReady, onLongClick = { openContext(downPoint) },
                                                role = if (request.mode == FileBrowserMode.OPEN) Role.Button else null,
                                                onClickLabel = when {
                                                    request.mode != FileBrowserMode.OPEN -> null
                                                    entry.directory -> label("打开文件夹", "Open folder")
                                                    else -> label("选择文件", "Choose file")
                                                },
                                                onDoubleClick = if (request.mode == FileBrowserMode.MANAGE && !multiSelect) ({ focus.clearFocus(); keyboard?.hide(); activate(entry) }) else null,
                                                onClick = {
                                                if (entry.directory && request.mode != FileBrowserMode.MANAGE) go(entry.path)
                                                else {
                                                    focus.clearFocus(); keyboard?.hide()
                                                    if (request.mode == FileBrowserMode.MANAGE) choose(entry)
                                                    else scope.launch {
                                                        val target = withContext(Dispatchers.IO) { runCatching { repository.openEntry(entry.path) } }
                                                        target.fold(onSuccess = { choose(it) }, onFailure = { openFailed() })
                                                    }
                                                }
                                            }).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                            if (multiSelect) { FileSelectionIndicator(selected); Spacer(Modifier.width(8.dp)) }
                                            // The type badge repeats the suffix; keep the picker action named by the file alone.
                                            Box(Modifier.width(36.dp).height(22.dp)
                                                .then(if (request.mode == FileBrowserMode.OPEN) Modifier.clearAndSetSemantics {} else Modifier),
                                                contentAlignment = Alignment.Center) {
                                                if (entry.linkTarget != null) FileLinkGlyph(entry.directory)
                                                else if (entry.directory) PlayerGlyph(PlayerSymbol.FOLDER, FileManagerColors.Ink)
                                                else (CommonFileTypes.label(entry.name) ?: "FILE").let { suffix ->
                                                    Text(suffix, color = FileManagerColors.Secondary, fontWeight = FontWeight.SemiBold,
                                                        fontSize = minOf(8f, 48f / suffix.length).sp,
                                                        maxLines = 1, overflow = TextOverflow.Clip)
                                                }
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(entry.linkTarget?.let { "${entry.name} ($it)" } ?: entry.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                        }
                                    }
                                }
                                item(key = "file-list-blank-area") {
                                    var blankOrigin by remember { mutableStateOf(Offset.Zero) }
                                    // Only the trailing target needs the viewport. A resize must not
                                    // subcompose the whole browser or invalidate every row a second time.
                                    Spacer(Modifier.fillMaxWidth().onGloballyPositioned { blankOrigin = it.positionInWindow() }
                                        .blankFileActions(enabled, { clearSelection() }, { point -> showContext(null, blankOrigin + point) })
                                        .layout { measurable, constraints ->
                                            val viewport = measurable.measure(constraints)
                                            val row = if (rowHeightPx > 0) rowHeightPx else 40.dp.roundToPx()
                                            val remaining = viewport.height - (row + 2.dp.roundToPx()) * entries.size
                                            layout(viewport.width, maxOf(96.dp.roundToPx(), remaining)) { viewport.place(0, 0) }
                                        }.fillParentMaxHeight())
                                }
                            }
                            if (listState.canScrollBackward || listState.canScrollForward) BasicScrollIndicator(
                                state = rememberScrollIndicatorState(listState), modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(12.dp),
                                contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                                colors = ScrollIndicatorDefaults.scrollIndicatorColors(trackColor = FileManagerColors.Ink.copy(alpha = .12f), indicatorColor = FileManagerColors.Secondary, scrollMarksColor = FileManagerColors.Secondary, backgroundColor = Color.Transparent))
                            var showEmpty by remember { mutableStateOf(false) }
                            LaunchedEffect(entries.isEmpty(), contentReady) { showEmpty = false; if (entries.isEmpty() && contentReady) { delay(220); showEmpty = true } }
                            if (showEmpty) Text(label("没有可显示的文件", "No matching files"), color = FileManagerColors.Secondary)
                        }
                    }
                }
            }
            LaunchedEffect(state.listing?.truncated, directory, refresh) {
                if (state.listing?.truncated == true) notice.show(label("文件过多，仅显示前1000项", "Showing the first 1,000 entries"))
            }
            footer()
        }
        notice.Content()
        (contextTarget ?: lastContextTarget)?.let { target ->
            FileManagerMenu(visible = contextTarget != null, onDismissRequest = { contextTarget = null }, position = FileMenuPointPosition(target.point)) {
                target.actions.forEach { action -> FileMenuRow(action.label, enabled = action.enabled, onClick = { contextTarget = null; action.perform() }) }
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
internal fun FilePathField(directory: String, english: Boolean, modifier: Modifier, fieldTag: String, enabled: Boolean, navigate: (String) -> Unit, focusChanged: (Boolean) -> Unit = {}) {
    SharedHostEditorContent {
    val value=remember(directory) {androidx.compose.foundation.text.input.TextFieldState(directory,androidx.compose.ui.text.TextRange(directory.length))}
    val textScroll=rememberScrollState()
    var invalid by remember { mutableStateOf(false) }
    val pathNotice = remember { ScreenshotNotice() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val currentNavigate by rememberUpdatedState(navigate)
    LaunchedEffect(value) {snapshotFlow {value.text.toString() to value.selection}.collect {invalid=false}}
    val hostEditor=LocalHostEditor.current
    var pathFocused by remember {mutableStateOf(false)}
    var textCoordinates by remember {mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null)}
    var textLayout by remember {mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null)}
    if (pathFocused && hostEditor != null) {
        // Observe these values during composition so focus, caret and scroll changes schedule publication.
        val coordinates = textCoordinates
        val caret = textLayout?.let { layout ->
            val offset = value.selection.end.coerceIn(0, layout.layoutInput.text.length)
            layout.getCursorRect(offset).translate(Offset(-textScroll.value.toFloat(), 0f))
        }
        SideEffect { hostEditor.cursor(coordinates, caret) }
    }
    fun submit() { runCatching { currentNavigate(value.text.toString()) }.onSuccess { focus.clearFocus(); keyboard?.hide(); invalid = false }.onFailure { invalid = true } }
    val hover = remember { SpatialHoverEffectGroup.obtain() }
    val context = LocalContext.current
    FileTextMenus(english) { openMenu ->
    Column(modifier) {
        var fieldOrigin by remember { mutableStateOf(Offset.Zero) }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(FileManagerColors.Field, RoundedCornerShape(10.dp))
            .spatialHoverEffectGroup(hover.behavior(SpatialHoverEffectGroup.Behavior.Responder))
            .spatialHoverEffect(style = SpatialHoverStyle.Highlight).workspaceControlFeedback()) {
        Row(Modifier.fillMaxWidth().onGloballyPositioned { fieldOrigin = it.positionInWindow() }
            .spatialHoverEffectGroup(hover.behavior(SpatialHoverEffectGroup.Behavior.Trigger)).spatialHoverEffect { alpha(1f) }
            .secondaryClick(enabled) { point ->
                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                val selected = value.selection.let { range -> value.text.substring(range.min, range.max) }
                fun replace(text: String) {
                    val range = value.selection
                    val next = value.text.toString().replaceRange(range.min, range.max, text)
                    if (next.length <= 4096 && next.none { it == '\u0000' || it == '\n' || it == '\r' }) {
                        value.edit { replace(0,length,next);selection=androidx.compose.ui.text.TextRange(range.min + text.length) }
                        invalid = false
                    }
                }
                fun copy() { clipboard.setPrimaryClip(android.content.ClipData.newPlainText("", selected)) }
                openMenu(FileTextMenuRequest(IntOffset((fieldOrigin.x + point.x).roundToInt(), (fieldOrigin.y + point.y).roundToInt()), buildList {
                    add(FileContextAction(if (english) "Cut" else "剪切", selected.isNotEmpty()) { copy(); replace("") })
                    add(FileContextAction(if (english) "Copy" else "复制", selected.isNotEmpty(), ::copy))
                    add(FileContextAction(if (english) "Paste" else "粘贴", clipboard.hasPrimaryClip()) {
                        clipboard.primaryClip?.takeIf { it.itemCount == 1 }?.getItemAt(0)?.text?.let { replace(it.toString()) }
                    })
                    add(FileContextAction(if (english) "Select all" else "全选", value.text.isNotEmpty()) {
                        value.edit {selection=androidx.compose.ui.text.TextRange(0,length)}
                    })
                }))
            }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { PlayerGlyph(PlayerSymbol.FOLDER, FileManagerColors.Secondary) }
            HostPcComposeInput {
            // design-style: custom-component — SDK 6.1.9 TextField's focused surface conflicts with this light toolbar; use the standard Foundation editor, not custom pointer/selection handling.
            CompositionLocalProvider(androidx.compose.foundation.text.selection.LocalTextSelectionColors provides
                androidx.compose.foundation.text.selection.TextSelectionColors(FileManagerColors.Ink, FileManagerColors.Selected)) {
                androidx.compose.foundation.text.BasicTextField(state=value, scrollState=textScroll, inputTransformation={
                    if(length>4096 || asCharSequence().any {it=='\u0000' || it=='\n' || it=='\r'})revertAllChanges()
                }, onTextLayout={getResult ->textLayout=getResult()}, modifier = Modifier.weight(1f).height(40.dp).padding(horizontal = 8.dp).testTag(fieldTag)
                    .onFocusChanged {pathFocused=it.isFocused;focusChanged(it.isFocused)}
                    .onInterceptKeyBeforeSoftKeyboard {event ->hostEditor?.let {it.input.physicalKey(it,event.nativeKeyEvent)};false}
                    .onPreviewKeyEvent {hostEditor?.input?.previewKey(it.nativeKeyEvent)==true}
                    .pointerInput(hostEditor) {awaitPointerEventScope {while(true) {
                        if(awaitPointerEvent(PointerEventPass.Initial).changes.any {it.pressed && !it.previousPressed})hostEditor?.let {it.input.placeCursor(it)}
                    }}}
                    .spatialHoverEffectGroup(hover.behavior(SpatialHoverEffectGroup.Behavior.Trigger)).spatialHoverEffect { alpha(1f) }, enabled = enabled, lineLimits=androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
                    textStyle = PicoTheme.typography.bodySmall.copy(color = FileManagerColors.Ink, textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(FileManagerColors.Ink),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Go,
                        // Compose 1.10 also delays creating the input session when this is false.
                        showKeyboardOnFocus = hostEditor?.let { !it.systemKeyboard || it.autoShowKeyboard } ?: true),
                    onKeyboardAction={submit()},
                    decorator = { editor -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                        Box(Modifier.onGloballyPositioned {textCoordinates=it}) {editor()}
                    } })
            }
            }
            FileIcon(PlayerSymbol.GO, if (english) "Go" else "前往", enabled = enabled,
                modifier = Modifier.spatialHoverEffectGroup(hover.behavior(SpatialHoverEffectGroup.Behavior.Trigger)).spatialHoverEffect { alpha(1f) }, onClick = ::submit)
        }
        }
        LaunchedEffect(invalid) { if (invalid) pathNotice.show(if (english) "Invalid path" else "路径无效") }
        pathNotice.Content()
    }
    }
    }
}

/** Native spatial popup with the same surface and compact rows as its owning file window. */
@Composable
internal fun FileManagerMenu(onDismissRequest: () -> Unit, position: androidx.compose.ui.window.PopupPositionProvider? = null, visible: Boolean = true, width: Dp = 240.dp, height: Dp? = null, focusable: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val bounds = Modifier.width(width).then(if (height != null) Modifier.height(height) else Modifier.heightIn(max = 360.dp))
    WorkspaceAnimatedPopup(visible = visible, onDismiss = onDismissRequest, modifier = bounds, cornerRadius = 8.dp,
        position = position ?: rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.alignStart(), verticalPlacement = VerticalPlacement.below(offset = 4.dp)),
        properties = PopupProperties(focusable = focusable, dismissOnBackPress = true, dismissOnClickOutside = true, clippingEnabled = false, usePlatformDefaultWidth = false)) {
        FilePanelTheme {
            // design-style: opaque-root — explicit light file surface, system popup material disabled.
            Box(bounds.background(FileManagerColors.Menu, RoundedCornerShape(8.dp))
                .padding(4.dp)) {
                Column(Modifier.fillMaxWidth().workspaceScrollMotion(scroll).verticalScroll(scroll), content = content)
                ScrollIndicator(state = scroll, orientation = Orientation.Vertical, minVisibleSize = Dp.Unspecified,
                    colors = ScrollIndicatorDefaults.scrollIndicatorColors(indicatorColor = FileManagerColors.Secondary))
            }
        }
    }
}

@Composable
internal fun FileMenuRow(title: String, leadingIcon: (@Composable () -> Unit)? = null, trailingIcon: (@Composable () -> Unit)? = null, enabled: Boolean = true, onClick: () -> Unit) {
    FileMenuButton(onClick, enabled) {
        leadingIcon?.let { it(); Spacer(Modifier.width(8.dp)) }
        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, textAlign = TextAlign.Start)
        trailingIcon?.invoke()
    }
}

@Composable
internal fun FileMenuButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth(), size = ButtonDefaults.Small,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = FileManagerColors.Ink),
        content = content)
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
    SharedHostEditorContent {
    val host = LocalHostKeyboardController.current
    val full = LocalHostFullKeyboard.current
    val hostEditor=LocalHostEditor.current
    val currentChanged by rememberUpdatedState(changed)
    val currentSubmit by rememberUpdatedState(onSubmit)
    val currentFocus by rememberUpdatedState(onFocus)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val textPixels = with(density) { 14.sp.toPx() }
    val horizontalPadding = with(density) { 4.dp.roundToPx() }
    val english = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language != "zh"
    FileTextMenus(english) { openMenu ->
    AndroidView(factory = { context -> object : HostPcEditText(context) {
        override fun showContextMenu(): Boolean = showContextMenu(width / 2f, height.toFloat())
        override fun showContextMenu(x: Float, y: Float): Boolean {
            val origin = IntArray(2).also(::getLocationInWindow)
            val selected = selectionStart >= 0 && selectionEnd >= 0 && selectionStart != selectionEnd
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
            fun action(label: String, id: Int, enabled: Boolean) = FileContextAction(label, enabled) { onTextContextMenuItem(id) }
            openMenu(FileTextMenuRequest(IntOffset(origin[0] + x.roundToInt(), origin[1] + y.roundToInt()), buildList {
                add(action(if (english) "Cut" else "剪切", android.R.id.cut, selected))
                add(action(if (english) "Copy" else "复制", android.R.id.copy, selected))
                add(action(if (english) "Paste" else "粘贴", android.R.id.paste, clipboard.hasPrimaryClip()))
                add(action(if (english) "Select all" else "全选", android.R.id.selectAll, length() > 0))
            }))
            return true
        }
    }.apply {
        tag = fieldTag; keyboard = host; setSingleLine(true); setHint(hint); setHintTextColor(0xff5b6b7c.toInt())
        setTextColor(ScreenshotUi.INK); setBackgroundColor(android.graphics.Color.TRANSPARENT)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = (if (path) android.view.inputmethod.EditorInfo.IME_ACTION_GO else android.view.inputmethod.EditorInfo.IME_ACTION_DONE) or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
        filters = arrayOf(android.text.InputFilter.LengthFilter(if (path) 4096 else 255)); setText(value)
        if (path) setSelection(length())
        setSelectAllOnFocus(false)
        gravity = android.view.Gravity.CENTER_VERTICAL or android.view.Gravity.START
        textDirection = View.TEXT_DIRECTION_LTR; textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setOnFocusChangeListener { _, focused -> currentFocus(focused) }
        addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { currentChanged(s?.toString().orEmpty()) }
        })
        setOnEditorActionListener { _, _, _ -> currentSubmit(); true }; onEditor(this)
    } }, modifier = modifier.height(40.dp).clip(RoundedCornerShape(10.dp)).then(
        if (highlight) Modifier.spatialHoverEffect(style = SpatialHoverStyle.Highlight).workspaceControlFeedback() else Modifier.disableSpatialHoverEffect(disabled = true)), onRelease = { onEditor(null) }, update = { view ->
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, textPixels)
        view.setPadding(horizontalPadding, 0, horizontalPadding, 0)
        view.hostEditor=hostEditor; view.keyboard = host; view.showSoftInputOnFocus = !full && (hostEditor==null || (!hostEditor.appManaged && hostEditor.autoShowKeyboard)); view.isEnabled = enabled
        if (!view.hasFocus() && view.text.toString() != value) {
            view.setText(value)
            if (path) view.setSelection(view.length())
        }
    })
    }
    }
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
