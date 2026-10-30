@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.layout.*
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
        when {
            model.dialog != null -> model.dialog = null
            model.multiSelecting -> { model.multiSelecting = false; model.clearSelection() }
            model.directory != model.repository.homePath -> model.navigate(model.repository.parent(model.directory) ?: model.repository.homePath)
            else -> id?.let(provider.windowHost::closeWindow)
        }
    }
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (screenshotController()?.key(event) == true) return true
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
        val controller = remember { HostPcKeyboardController(restoreWindow = { id?.let(provider.windowHost::restoreWindow) }, nonEditingKey = { event -> if (screenshotController()?.key(event) != true && event.action == android.view.KeyEvent.ACTION_DOWN && event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) back() }) }
        DisposableEffect(controller) { keyboard = controller; onDispose { keyboard = null } }
        WindowSideControls(protection, mode == LinuxKeyboardMode.FULL, controller.expanded, controller::open,
            onCloseKeyboard = controller::close, onKeyboardAttach = { controller.shortcut = it },
            onKeyboardDetach = { if (controller.shortcut === it) controller.shortcut = null }, windowKey = id?.raw.orEmpty(), defaultLocked = defaultLocked, onLockedChanged = { handLocked = it },
            scrollEnabled = dragScroll.enabled.takeIf { dragScroll.available }, onScrollChanged = dragScroll.change)
        HostPcKeyboardContent(controller, mode == LinuxKeyboardMode.FULL) {
        CompositionLocalProvider(LocalWindowHandLocked provides handLocked, LocalHostDragScrollEnabled provides dragScroll.enabled) {
            val english = LocalConfiguration.current.locales[0].language != "zh"
            fun label(zh: String, en: String) = if (english) en else zh
            val density = LocalDensity.current
            val edge = with(density) { (intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX) ?: 0).toDp() }
            val interactive = model.dialog == null && !model.busy
            val open: (FileEntry) -> Unit = open@{ entry ->
                if (model.dialog != null || model.busy) return@open
                if (entry.directory) model.navigate(entry.path)
                else provider.openManagedFile(entry.path) { success -> model.reportExternalResult(success) }
            }
            val preferences by provider.fileBrowserPreferences.collectAsState(FileBrowserPreferences())
            fun actions(entry: FileEntry?): List<FileContextAction> = buildList {
                if (!interactive || model.multiSelecting) return@buildList
                if (entry != null) {
                    add(FileContextAction(label("打开", "Open")) { open(entry) })
                    if (!entry.directory) add(FileContextAction(label("打开方式…", "Open with…")) {
                        model.selected = entry
                        model.dialog = "open-with"
                        model.applications = null
                        model.openWithTarget = entry.path
                        provider.managedFileApplications { apps -> if (model.dialog == "open-with" && model.openWithTarget == entry.path) model.applications = apps ?: emptyList() }
                    })
                    if (entry.directory && entry.path !in preferences.quickAccess) add(FileContextAction(label("加入快捷访问", "Add to quick access")) {
                        provider.editFileQuickAccess(entry.path, true) { model.reportExternalResult(it) }
                    })
                    add(FileContextAction(label("复制", "Copy")) { model.clipboard = listOf(entry.path) to false })
                    if (model.writable) {
                        add(FileContextAction(label("剪切", "Cut")) { model.clipboard = listOf(entry.path) to true })
                        add(FileContextAction(label("重命名", "Rename")) { model.selected = entry; model.request("rename") })
                        add(FileContextAction(label("删除…", "Delete…")) { model.selected = entry; model.request("delete") })
                    }
                } else {
                    if (model.writable) {
                        add(FileContextAction(label("新建文件夹…", "New folder…")) { model.request("mkdir") })
                        add(FileContextAction(label("新建文件…", "New file…")) { model.request("create-file") })
                        if (model.clipboard != null) add(FileContextAction(label("粘贴", "Paste"), model::paste))
                    }
                    add(FileContextAction(label("刷新", "Refresh")) { model.revision++ })
                }
            }
            FileManagerPanel(model.repository, FileBrowserRequest(label("文件管理器", "File Manager"), FileBrowserMode.MANAGE),
                model.directory, navigate = { if (interactive) model.navigate(it) },
                choose = { entry -> if (interactive) model.choose(entry) },
                activate = open, clearSelection = { if (interactive) model.clearSelection() },
                close = { id?.let(provider.windowHost::closeWindow) },
                modifier = Modifier.padding(edge).clip(RoundedCornerShape(8.dp)), selectedPath = model.selected?.path, enabled = interactive,
                refresh = model.revision, cornerRadius = 8.dp, contextActions = ::actions, contextSelected = { model.selected = it }, contextPosition = { model.actionAnchor = it },
                visibleEntries = { model.visibleEntries = it },
                writableChanged = { model.writable = it }, multiSelect = model.multiSelecting, selectedPaths = model.selection.keys,
                headerActions = {
                    if (model.multiSelecting) {
                        FileTextAction(label("完成", "Done"), interactive) { model.multiSelecting = false; model.clearSelection() }
                        FileTextAction(label("全选", "Select all"), interactive) { model.selection = model.visibleEntries.associateBy { it.path } }
                    } else {
                        FileActionButton(FileActionSymbol.MULTI, label("多选", "Select multiple")) { if (interactive) { model.multiSelecting = true; model.clearSelection() } }
                        if (model.writable) {
                            FileActionButton(FileActionSymbol.NEW_FOLDER, label("新建文件夹", "New folder")) { model.request("mkdir") }
                            FileActionButton(FileActionSymbol.NEW_FILE, label("新建文件", "New file")) { model.request("create-file") }
                        }
                        FileActionButton(FileActionSymbol.REFRESH, label("刷新", "Refresh")) { if (interactive) model.revision++ }
                    }
                }) {
                if (model.failed) Text(if (model.completedCount > 0) label("已完成${model.completedCount}项，${model.failedCount}项未完成", "${model.completedCount} completed, ${model.failedCount} failed") else label("操作未完成，请检查权限、名称或目标位置", "Operation failed. Check permissions, name or destination."), color = PicoTheme.colorScheme.error, fontSize = 12.sp)
                if (model.busy) Text(label("正在处理…", "Working…"), fontSize = 12.sp)
                if (model.clipboard != null) Text(label("已复制或剪切，可在目标文件夹菜单中粘贴", "Use the destination folder menu to paste"), fontSize = 12.sp)

            }
            FileSelectionActions(model.writable, english, edge,
                visible = model.multiSelecting && model.selection.isNotEmpty() && interactive,
                duplicate = { model.duplicate(label("副本", "copy")) },
                copy = { model.clipboard = model.selection.keys.toList() to false },
                cut = { model.clipboard = model.selection.keys.toList() to true },
                delete = { model.request("delete", model.selection.values.toList()) })
            FileManagerMenu(visible = model.dialog == "open-with", onDismissRequest = { if (model.dialog == "open-with") model.dialog = null },
                position = FileMenuPointPosition(model.actionAnchor), width = 280.dp, height = 360.dp) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label("打开方式", "Open with"), Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    FileIcon(PlayerSymbol.CLOSE, label("关闭", "Close"), onClick = { model.dialog = null })
                }
                Text(model.openWithTarget.substringAfterLast('/'), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = FileManagerColors.Secondary)
                val applications = model.applications
                when {
                    applications == null -> Text(label("正在识别已安装应用…", "Finding installed applications…"), Modifier.padding(8.dp), fontSize = 13.sp)
                    applications.isEmpty() -> Text(label("没有可用的已安装应用", "No installed applications available"), Modifier.padding(8.dp), fontSize = 13.sp)
                    else -> applications.forEach { application ->
                        FileMenuRow(application.name, leadingIcon = {
                            application.icon?.let { icon -> Image(icon.asImageBitmap(), contentDescription = null,
                                modifier = Modifier.size(24.dp), contentScale = ContentScale.Fit) }
                        }, onClick = {
                            val target = model.openWithTarget
                            model.dialog = null
                            provider.openManagedFileWith(target, application.desktopId) { model.reportExternalResult(it) }
                        })
                    }
                }
            }
            screenshot?.ControlsPanel()
            screenshotSave.notice.Content()
            ScreenshotSavePanel(screenshotSave)
            val activeDialog = model.dialog?.takeUnless { it == "open-with" }
            var lastDialog by remember { mutableStateOf<String?>(null) }
            if (activeDialog != null) SideEffect { lastDialog = activeDialog }
            (activeDialog ?: lastDialog)?.let { action ->
                FileManagerSubwindow(visible = activeDialog != null, onDismiss = { if (model.dialog == action) model.dialog = null }, size = androidx.compose.ui.unit.DpSize(320.dp, 220.dp), onDetach = { model.dialogButtons.clear() }) {
                    PicoTheme { CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink) {
                        Column(Modifier.fillMaxSize().background(FileManagerColors.Menu, RoundedCornerShape(16.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text(when (action) { "delete" -> label("删除所选项目及其中的文件？此操作不可撤销。", "Delete the selected item and its contents? This cannot be undone.")
                                "mkdir" -> label("新建文件夹", "New folder"); "create-file" -> label("新建文件", "New file"); else -> label("重命名", "Rename") })
                            if (action == "delete") Text(if (model.pendingCount == 1) model.pendingName else label("已选择${model.pendingCount}项", "${model.pendingCount} selected items"))
                            else FileTextField(model.editName, { model.editName = it }, Modifier.fillMaxWidth().background(FileManagerColors.Ink.copy(alpha = .08f), RoundedCornerShape(10.dp)), "file-manager-name", onSubmit = model::confirm, hint = when(action) { "mkdir" -> label("文件夹名称", "Folder name"); "create-file" -> label("文件名称", "Filename"); else -> label("新名称", "New name") })
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
    var openWithTarget by mutableStateOf("")
    var actionAnchor by mutableStateOf(IntOffset.Zero)
    private data class Pending(val action: String, val directory: String, val entries: List<FileEntry>)
    private var pending: Pending? = null
    val dialogButtons = mutableMapOf<String,android.graphics.Rect>()
    val pendingPaths get() = pending?.entries?.map { it.path }.orEmpty()
    val pendingName get() = pending?.entries?.firstOrNull()?.name.orEmpty()
    val pendingCount get() = pending?.entries?.size ?: 0
    fun reportExternalResult(success: Boolean) { failed = !success; completedCount = 0; failedCount = 0 }
    fun clearSelection() { selected = null; selection = emptyMap() }
    fun navigate(path: String) { directory = path; clearSelection(); multiSelecting = false }
    fun choose(entry: FileEntry) {
        if (multiSelecting) selection = if (entry.path in selection) selection - entry.path else selection + (entry.path to entry)
        else selected = entry
    }
    fun request(action: String, entries: List<FileEntry> = listOfNotNull(selected)) {
        if (busy || dialog != null) return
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
        val source = clipboard ?: return
        val folder = directory
        performBatch(source.first, operation = { repository.transfer(it, folder, source.second) }, after = { successes ->
            if (source.second && clipboard == source) clipboard = (source.first - successes.toSet()).takeIf { it.isNotEmpty() }?.let { it to true }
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
            if (selected?.path in successes) selected = null
            busy = false; revision++
            after(successes)
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(com.zkwz.spatialstudio.diagnostics.LogLevel.INFO,
                com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST, "file_manager_operation",
                result = if (failed) "failed" else "ok", fields = mapOf("failureType" to failureType, "completed" to completedCount.toString(), "failed" to failedCount.toString()))
        }
    }
    override fun onCleared() { scope.cancel() }
}
