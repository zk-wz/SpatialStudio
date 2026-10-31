@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.graphics.SpatialHoverStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.pico.spatial.ui.design.windows.Subwindow
import com.pico.spatial.ui.design.windows.SubwindowPlacement
import com.pico.spatial.ui.foundation.geometry.DpOffset3D
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.platform.stub.delegate.SpatialActivityDelegate
import com.pico.spatial.ui.platform.stub.delegate.spatialActivityDelegate
import com.zkwz.spatialstudio.files.FileEntry
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.*

/** A real built-in app; its screen and every picker share FileManagerPanel and FileRepository. */
class FileManagerActivity : ComponentActivity() {
    private val spatialDelegate: SpatialActivityDelegate by spatialActivityDelegate()
    private var id: WindowId? = null
    private val provider get() = applicationContext as SpatialWindowHostProvider
    private val model by lazy { ViewModelProvider(this)[FileManagerModel::class.java] }
    private var keyboard: HostPcKeyboardController? = null
    private var pathEditing = false
    internal val screenshotSave = ScreenshotSave(this)
    private var screenshot: WindowScreenshot? by mutableStateOf(null)
    internal fun screenshotControllerForDebug(): WindowScreenshot? = if (BuildConfig.DEBUG) screenshot else null
    private fun screenshotController(): WindowScreenshot? {
        screenshot?.let { return it }
        val windowId = id ?: return null
        val root = findViewById<android.widget.FrameLayout>(android.R.id.content) ?: return null
        val edge = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX) ?: 0
        val corner = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getInt(BUNDLE_KEY_CONTENT_CORNER_RADIUS_PX) ?: 0
        return WindowScreenshot(this, windowId, root,
            contentBounds = { android.graphics.Rect(edge, edge, root.width - edge, root.height - edge) },
            cornerRadiusPx = corner, backInputCoordinator = provider.windowHost.backInputCoordinator,
            saveDialog = screenshotSave, copyToGuest = { provider.surfaceSink?.clipboardSetImage(it) }
        ).also { screenshot = it }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val data = intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)
        val raw = data?.getString(BUNDLE_KEY_WINDOW_ID)
        if (raw.isNullOrBlank()) { finish(); return }
        id = WindowId(raw)
        model.directory = savedInstanceState?.getString("directory") ?: data.getString(BUNDLE_KEY_FILE_DIRECTORY) ?: model.repository.homePath
        bindWindowLabel(provider.windowHost.registry, checkNotNull(id))
        provider.windowHost.registry.onContainerOpened(checkNotNull(id))
        spatialDelegate.setSpatialContent()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!provider.windowHost.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) return
                if (screenshot?.platformBack() != true) back()
            }
        })
    }
    private fun back() {
        if (model.busy) return
        when {
            model.dialog != null -> model.dialog = null
            model.multiSelecting -> { model.multiSelecting = false; model.clearSelection() }
            model.directory != model.repository.homePath -> model.navigate(model.repository.parent(model.directory) ?: model.repository.homePath)
            else -> id?.let(provider.windowHost::closeWindow)
        }
    }
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (screenshotController()?.key(event) == true) return true
        // Focused text fields retain text editing, including Delete and clipboard shortcuts.
        if (currentFocus?.onCheckIsTextEditor() != true && !pathEditing && model.fileShortcut(event)) return true
        if (event.keyCode in setOf(android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_ESCAPE)) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                provider.windowHost.backInputCoordinator.claimKeyDelivery(event.eventTime, android.os.SystemClock.uptimeMillis())) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
    override fun onSaveInstanceState(outState: Bundle) { outState.putString("directory", model.directory); super.onSaveInstanceState(outState) }
    override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean =
        if (screenshotController()?.motion(event) == true) true else super.dispatchTouchEvent(event)
    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean =
        if (screenshotController()?.motion(event) == true) true else super.dispatchGenericMotionEvent(event)
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) { keyboard?.connection?.releaseKeys(); screenshot?.focusLost() }
    }
    override fun onDestroy() {
        screenshot?.destroy(); screenshot = null
        if (!isChangingConfigurations) id?.let { provider.windowHost.onHostWindowDestroyed(it) }
        super.onDestroy()
    }
    @OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Composable internal fun FilesContent() {
        val mode by provider.linuxKeyboardMode.collectAsState(LinuxKeyboardMode.HIDDEN)
        val protection by provider.windowHandProtection.collectAsState<Boolean, Boolean?>(null)
        val defaultLocked by provider.windowHandProtectionDefaultLocked.collectAsState<Boolean, Boolean?>(null)
        var handLocked by remember { mutableStateOf(false) }
        val dragScroll = rememberHostDragScrollMode(id?.raw.orEmpty(), "com.zkwz.spatialstudio.files")
        val normalSoftInputMode = remember { window.attributes.softInputMode }
        LaunchedEffect(mode) {
            window.setSoftInputMode(if (mode == LinuxKeyboardMode.FULL)
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN else normalSoftInputMode)
        }
        val controller = remember { HostPcKeyboardController(restoreWindow = { id?.let(provider.windowHost::restoreWindow) }, nonEditingKey = { event -> if (!model.fileShortcut(event) && screenshotController()?.key(event) != true && event.action == android.view.KeyEvent.ACTION_DOWN && event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) back() }) }
        DisposableEffect(controller) { keyboard = controller; onDispose { keyboard = null } }
        WindowSideControls(protection, mode == LinuxKeyboardMode.FULL, controller.expanded, controller::open,
            onCloseKeyboard = controller::close, onKeyboardAttach = { controller.shortcut = it },
            onKeyboardDetach = { if (controller.shortcut === it) controller.shortcut = null }, windowKey = id?.raw.orEmpty(), defaultLocked = defaultLocked, onLockedChanged = { handLocked = it },
            scrollEnabled = dragScroll.enabled.takeIf { dragScroll.available }, onScrollChanged = dragScroll.change,
            translationState = screenshot?.translationState,
            onOpenTranslation = { screenshotController()?.openTranslation() })
        HostPcKeyboardContent(controller, mode == LinuxKeyboardMode.FULL) {
        CompositionLocalProvider(LocalWindowHandLocked provides handLocked, LocalHostDragScrollEnabled provides dragScroll.enabled) {
            val english = LocalConfiguration.current.locales[0].language != "zh"
            fun label(zh: String, en: String) = if (english) en else zh
            val density = LocalDensity.current
            val edge = with(density) { (intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX) ?: 0).toDp() }
            val interactive = model.dialog == null && !model.busy
            val open: (FileEntry) -> Unit = open@{ entry ->
                if (model.dialog != null || model.busy) return@open
                model.open(entry) { target ->
                    if (target.directory) model.navigate(target.path)
                    else provider.openManagedFile(target.path) { success -> model.reportExternalResult(success) }
                }
            }
            val preferences by provider.fileBrowserPreferences.collectAsState(FileBrowserPreferences())
            fun showApplications(entry: FileEntry) {
                model.selected = entry
                model.failed = false
                model.makeDefault = false
                model.selectedApplication = null
                val mode = "open-with"
                model.dialog = mode
                model.applications = null
                model.openWithTarget = entry.path
                provider.managedFileApplications(entry.path) { apps ->
                    if (model.dialog == mode && model.openWithTarget == entry.path) {
                        model.applications = apps ?: emptyList()
                        model.selectedApplication = apps?.firstOrNull { it.isDefault }?.desktopId
                    }
                }
            }
            fun actions(entry: FileEntry?): List<FileContextAction> = buildList {
                val targets = if (entry?.path in model.selection) model.selection.values.toList() else listOfNotNull(entry)
                val single = targets.size == 1
                if (entry != null) {
                    add(FileContextAction(label("打开", "Open"), interactive && single) { open(entry) })
                    add(FileContextAction(label("打开方式…", "Open with…"), interactive && single) { showApplications(entry) })
                    if (entry.directory) add(FileContextAction(label("加入快捷访问", "Add to quick access"), interactive && single && entry.path !in preferences.quickAccess) {
                        provider.editFileQuickAccess(entry.path, true) { model.reportExternalResult(it) }
                    })
                    add(FileContextAction(label("复制", "Copy"), interactive) { model.setClipboard(targets, false) })
                    add(FileContextAction(label("剪切", "Cut"), interactive && model.writable) { model.setClipboard(targets, true) })
                    add(FileContextAction(label("重命名", "Rename"), interactive && single && model.writable) { model.request("rename", targets) })
                    add(FileContextAction(label("删除…", "Delete…"), interactive && model.writable) { model.request("delete", targets) })
                } else {
                    add(FileContextAction(label("新建文件夹…", "New folder…"), interactive && model.writable) { model.request("mkdir") })
                    add(FileContextAction(label("新建文件…", "New file…"), interactive && model.writable) { model.request("create-file") })
                    add(FileContextAction(label("粘贴", "Paste"), interactive && model.canPaste, model::paste))
                    add(FileContextAction(label("刷新", "Refresh"), interactive) { model.revision++ })
                }
            }
            FileManagerPanel(model.repository, FileBrowserRequest(label("文件管理器", "File Manager"), FileBrowserMode.MANAGE),
                model.directory, navigate = { if (interactive) model.navigate(it) },
                choose = { entry -> if (interactive) model.choose(entry) },
                activate = open, clearSelection = { if (interactive) model.clearSelection() },
                close = { id?.let(provider.windowHost::closeWindow) },
                modifier = Modifier.padding(edge).clip(RoundedCornerShape(8.dp)), selectedPath = model.selected?.path, enabled = interactive,
                refresh = model.revision, cornerRadius = 8.dp, contextActions = ::actions, contextSelected = { if (it.path !in model.selection) model.clearSelection(); model.selected = it }, contextPosition = { model.actionAnchor = it },
                visibleEntries = { model.visibleEntries = it }, pathEditingChanged = { pathEditing = it },
                writableChanged = { model.writable = it }, multiSelect = model.multiSelecting, selectedPaths = model.selection.keys, revealPaths = model.pastedPaths, revealRequest = model.pasteRevision, cutPaths = model.clipboard?.takeIf { it.second }?.first.orEmpty().toSet(),
                headerActions = {
                    if (model.multiSelecting) {
                        FileTextAction(label("取消", "Cancel"), interactive) { model.multiSelecting = false; model.clearSelection() }
                        FileTextAction(label("全选", "Select all"), interactive) { model.selection = model.visibleEntries.associateBy { it.path } }
                    } else {
                        FileActionButton(FileActionSymbol.MULTI, label("多选", "Select multiple"), enabled = interactive) { if (interactive) { model.multiSelecting = true; model.clearSelection() } }
                        FileActionButton(FileActionSymbol.NEW_FOLDER, label("新建文件夹", "New folder"), enabled = interactive && model.writable) { model.request("mkdir") }
                        FileActionButton(FileActionSymbol.NEW_FILE, label("新建文件", "New file"), enabled = interactive && model.writable) { model.request("create-file") }
                        FileActionButton(FileActionSymbol.REFRESH, label("刷新", "Refresh"), enabled = interactive) { if (interactive) model.revision++ }
                    }
                }) {
                val message = if (model.completedCount > 0) label("已完成${model.completedCount}项，${model.failedCount}项未完成", "${model.completedCount} completed, ${model.failedCount} failed") else label("操作未完成，请检查权限、名称或目标位置", "Operation failed. Check permissions, name or destination.")
                LaunchedEffect(model.noticeRevision) { if (model.failed) model.notice.show(message) }

            }
            FileSelectionActions(model.writable, english, edge,
                visible = model.multiSelecting && model.selection.isNotEmpty() && interactive,
                duplicate = { model.duplicate(label("副本", "copy")) },
                copy = { model.setClipboard(model.selection.values.toList(), false) },
                cut = { model.setClipboard(model.selection.values.toList(), true) },
                delete = { model.request("delete", model.selection.values.toList()) })
            FileManagerSubwindow(visible = model.dialog == "open-with", persistent = true,
                onDismiss = { if (!model.busy) model.dialog = null }, size = androidx.compose.ui.unit.DpSize(420.dp, 360.dp)) {
                PicoTheme { CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink) {
                    Column(Modifier.fillMaxSize().background(FileManagerColors.Menu, RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(label("打开方式", "Open with"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(model.openWithTarget.substringAfterLast('/'), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = FileManagerColors.Secondary)
                        fun launch(applicationId: String) {
                            val target = model.openWithTarget
                            if (model.busy || model.dialog != "open-with") return
                            model.busy = true
                            fun opened(success: Boolean) { model.busy = false; model.reportExternalResult(success); if (success) model.dialog = null }
                            fun openSelected() = provider.openManagedFileWith(target, applicationId, ::opened)
                            if (model.makeDefault) provider.setManagedFileDefault(target, applicationId) { success ->
                                if (success) openSelected() else opened(false)
                            } else openSelected()
                        }
                        val applications = model.applications
                        var showLookup by remember { mutableStateOf(false) }
                        LaunchedEffect(model.dialog, applications == null) {
                            showLookup = false
                            if (model.dialog == "open-with" && applications == null) { delay(1500); showLookup = true }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when {
                                applications == null -> if (showLookup) Text(label("正在识别已安装应用…", "Finding installed applications…"), fontSize = 13.sp)
                                applications.isEmpty() -> Text(label("没有可用的已安装应用", "No installed applications available"), fontSize = 13.sp)
                                else -> {
                                    val list = rememberLazyListState()
                                    LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp).hostDragScroll(list), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        items(applications, key = { it.desktopId }) { application ->
                                            val chosen = model.selectedApplication == application.desktopId
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                                                .background(if (chosen) FileManagerColors.Selected else androidx.compose.ui.graphics.Color.Transparent)
                                                .spatialHoverEffect(style = SpatialHoverStyle.Highlight)
                                                .semantics { selected = chosen; role = Role.RadioButton }
                                                .combinedClickable(enabled = !model.busy, onDoubleClick = { launch(application.desktopId) },
                                                    onClick = { model.selectedApplication = application.desktopId }).padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                application.icon?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(24.dp), contentScale = ContentScale.Fit) }
                                                Text(application.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                                                if (application.isDefault) Text(label("默认应用", "Default"), fontSize = 11.sp, color = FileManagerColors.Secondary)
                                            }
                                        }
                                    }
                                    BasicScrollIndicator(state = rememberScrollIndicatorState(list), modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(12.dp),
                                        colors = ScrollIndicatorDefaults.scrollIndicatorColors(indicatorColor = FileManagerColors.Secondary))
                                }
                            }
                        }
                        model.notice.Content()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).spatialHoverEffect(style = SpatialHoverStyle.Highlight)
                                .toggleable(value = model.makeDefault, enabled = !model.busy && model.selectedApplication != null, role = Role.Checkbox, onValueChange = { model.makeDefault = it }), verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = model.makeDefault, onCheckedChange = null, enabled = !model.busy && model.selectedApplication != null)
                                Text(label("设置为默认打开应用", "Set as default"), fontSize = 12.sp)
                            }
                            FileButton({ model.dialog = null }, enabled = !model.busy) { Text(label("取消", "Cancel")) }
                            FileButton({ model.selectedApplication?.let(::launch) }, enabled = !model.busy && model.selectedApplication != null) { Text(label("打开", "Open")) }
                        }
                    }
                } }
            }
            screenshot?.ControlsPanel()
            if (model.dialog != "open-with") model.notice.Content()
            screenshotSave.notice.Content()
            ScreenshotSavePanel(screenshotSave)
            val activeDialog = model.dialog?.takeUnless { it == "open-with" }
            var lastDialog by remember { mutableStateOf<String?>(null) }
            if (activeDialog != null) SideEffect { lastDialog = activeDialog }
            (activeDialog ?: lastDialog)?.let { action ->
                FileManagerSubwindow(visible = activeDialog != null, onDismiss = { if (model.dialog == action) model.dialog = null }, size = androidx.compose.ui.unit.DpSize(360.dp, 160.dp), persistent = true, wrapHeight = true, onDetach = { model.dialogButtons.clear() }) {
                    PicoTheme { CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink) {
                        Column(Modifier.fillMaxWidth().background(FileManagerColors.Menu, RoundedCornerShape(12.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(when (action) { "delete" -> label("删除所选项目及其中的文件？此操作不可撤销。", "Delete the selected item and its contents? This cannot be undone.")
                                "mkdir" -> label("新建文件夹", "New folder"); "create-file" -> label("新建文件", "New file"); else -> label("重命名", "Rename") }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            if (action == "delete") Text(if (model.pendingCount == 1) model.pendingName else label("已选择${model.pendingCount}项", "${model.pendingCount} selected items"), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            else FileTextField(model.editName, { model.editName = it }, Modifier.fillMaxWidth().background(FileManagerColors.Ink.copy(alpha = .08f), RoundedCornerShape(10.dp)), "file-manager-name", onSubmit = model::confirm, hint = when(action) { "mkdir" -> label("文件夹名称", "Folder name"); "create-file" -> label("文件名称", "Filename"); else -> label("新名称", "New name") })
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                FileButton({ model.dialog = null }, Modifier.onGloballyPositioned { c -> val r = c.boundsInWindow(); model.dialogButtons["cancel"] = android.graphics.Rect(r.left.toInt(),r.top.toInt(),r.right.toInt(),r.bottom.toInt()) }) { Text(label("取消", "Cancel")) }
                                FileButton(model::confirm, Modifier.onGloballyPositioned { c -> val r = c.boundsInWindow(); model.dialogButtons["confirm"] = android.graphics.Rect(r.left.toInt(),r.top.toInt(),r.right.toInt(),r.bottom.toInt()) }) { Text(label("确认", "Confirm")) }
                            }
                        }
                    } }
                }
            }
        }
        }
    }
}

/** Operations outlive Compose and configuration changes; failures report counts without file contents. */
class FileManagerModel(application: android.app.Application) : AndroidViewModel(application) {
    val repository = androidFileRepository(application)
    var directory by mutableStateOf(repository.homePath)
    var selected by mutableStateOf<FileEntry?>(null)
    var multiSelecting by mutableStateOf(false)
    var selection by mutableStateOf<Map<String, FileEntry>>(emptyMap())
    var dialog by mutableStateOf<String?>(null)
    var editName by mutableStateOf("")
    var clipboard by mutableStateOf<Pair<List<String>, Boolean>?>(null)
    var revision by mutableIntStateOf(0)
    var failed by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var completedCount by mutableIntStateOf(0)
    var failedCount by mutableIntStateOf(0)
    var failureType by mutableStateOf("")
    var writable by mutableStateOf(false)
    var visibleEntries: List<FileEntry> = emptyList()
    var applications by mutableStateOf<List<FileOpenApplication>?>(null)
    var makeDefault by mutableStateOf(false)
    var selectedApplication by mutableStateOf<String?>(null)
    var openWithTarget by mutableStateOf("")
    var actionAnchor by mutableStateOf(IntOffset.Zero)
    private data class Pending(val action: String, val directory: String, val entries: List<FileEntry>)
    private var pending: Pending? = null
    val dialogButtons = mutableMapOf<String,android.graphics.Rect>()
    val pendingPaths get() = pending?.entries?.map { it.path }.orEmpty()
    val pendingName get() = pending?.entries?.firstOrNull()?.name.orEmpty()
    val pendingCount get() = pending?.entries?.size ?: 0
    internal val notice = ScreenshotNotice()
    var noticeRevision by mutableIntStateOf(0)
    fun reportExternalResult(success: Boolean) {
        failed = !success; completedCount = 0; failedCount = 0
        if (!success) noticeRevision++
    }
    var pastedPaths by mutableStateOf<Set<String>>(emptySet())
    var pasteRevision by mutableIntStateOf(0)
    fun clearSelection() { selected = null; selection = emptyMap(); pastedPaths = emptySet() }
    val canPaste get() = writable && clipboard?.let { (paths, move) -> paths.any { source ->
        directory != source && !directory.startsWith("$source/") && (!move || source.substringBeforeLast('/') != directory)
    } } == true
    fun setClipboard(entries: List<FileEntry>, move: Boolean) {
        if (busy || dialog != null || entries.isEmpty() || move && !writable) return
        clipboard = entries.map { it.path }.distinct() to move
        multiSelecting = false; clearSelection(); failed = false
    }
    fun fileShortcut(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == android.view.KeyEvent.KEYCODE_FORWARD_DEL && event.hasNoModifiers()) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                request("delete", if (selection.isNotEmpty()) selection.values.toList() else listOfNotNull(selected))
            }
            return true
        }
        if (!event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.keyCode !in setOf(android.view.KeyEvent.KEYCODE_C, android.view.KeyEvent.KEYCODE_X, android.view.KeyEvent.KEYCODE_V)) return false
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !busy && dialog == null) {
            if (event.keyCode == android.view.KeyEvent.KEYCODE_V) { if (canPaste) paste() }
            else setClipboard(if (selection.isNotEmpty()) selection.values.toList() else listOfNotNull(selected), event.keyCode == android.view.KeyEvent.KEYCODE_X)
        }
        return true
    }
    fun navigate(path: String) { directory = path; clearSelection(); multiSelecting = false }
    fun choose(entry: FileEntry) {
        if (multiSelecting) selection = if (entry.path in selection) selection - entry.path else selection + (entry.path to entry)
        else { clearSelection(); selected = entry }
    }
    fun open(entry: FileEntry, opened: (FileEntry) -> Unit) {
        val folder = directory
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repository.openEntry(entry.path) } }
            if (directory == folder && dialog == null && !busy) {
                result.fold(onSuccess = { target -> opened(if (target.directory) entry.copy(directory = true) else target) }, onFailure = { reportExternalResult(false) })
            }
        }
    }
    fun request(action: String, entries: List<FileEntry> = listOfNotNull(selected)) {
        if (busy || dialog != null || !writable) return
        require(action in setOf("mkdir", "create-file", "rename", "delete"))
        if (action in setOf("rename", "delete") && entries.isEmpty()) return
        dialogButtons.clear()
        pending = Pending(action, directory, entries.toList())
        editName = if (action == "rename") entries.first().name else ""
        dialog = action
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    fun confirm() {
        val request = pending?.takeIf { dialog == it.action } ?: return
        val folder = request.directory
        val name = editName
        dialog = null
        if (request.action == "delete") performBatch(request.entries.map { it.path }, operation = repository::delete)
        else performBatch(listOf(request.entries.firstOrNull()?.path ?: folder), operation = { path -> when (request.action) {
            "mkdir" -> repository.createDirectory(folder, name)
            "create-file" -> repository.createFile(folder, name)
            "rename" -> repository.rename(path, name)
        } })
    }
    fun duplicate(suffix: String) = performBatch(selection.keys.toList(), operation = { repository.duplicate(it, suffix) })
    fun paste() {
        if (busy || dialog != null || !canPaste) return
        val source = clipboard ?: return
        val folder = directory
        val destinations = linkedMapOf<String, FileEntry>()
        performBatch(source.first, operation = { path ->
            val original = repository.openEntry(path)
            val destination = repository.transfer(path, folder, source.second)
            destinations[path] = original.copy(path = destination, name = destination.substringAfterLast('/'))
        }, after = { successes ->
            if (source.second && clipboard == source) clipboard = (source.first - successes.toSet()).takeIf { it.isNotEmpty() }?.let { it to true }
            if (directory == folder && successes.isNotEmpty()) {
                multiSelecting = false
                selected = null
                selection = successes.mapNotNull(destinations::get).associateBy { it.path }
                pastedPaths = selection.keys.toSet()
                pasteRevision++
            }
        })
    }
    private fun performBatch(paths: List<String>, operation: (String) -> Unit, after: (List<String>) -> Unit = {}) {
        if (busy || paths.isEmpty()) return
        busy = true; failed = false; failureType = ""; completedCount = 0; failedCount = 0
        val frozen = paths.distinct()
        scope.launch {
            val results = withContext(Dispatchers.IO) { frozen.map { path -> path to runCatching { operation(path) } } }
            val successes = results.filter { it.second.isSuccess }.map { it.first }
            completedCount = successes.size; failedCount = results.size - successes.size; failed = failedCount > 0
            failureType = results.firstOrNull { it.second.isFailure }?.second?.exceptionOrNull()?.javaClass?.simpleName.orEmpty()
            selection = selection - successes.toSet()
            if (!failed) { multiSelecting = false; clearSelection() }
            if (selected?.path in successes) selected = null
            busy = false; revision++
            after(successes)
            if (failed) noticeRevision++
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST, "file_manager_operation",
                result = if (failed) "failed" else "ok", fields = mapOf("failureType" to failureType, "completed" to completedCount.toString(), "failed" to failedCount.toString()))
        }
    }
    override fun onCleared() { scope.cancel() }
}
