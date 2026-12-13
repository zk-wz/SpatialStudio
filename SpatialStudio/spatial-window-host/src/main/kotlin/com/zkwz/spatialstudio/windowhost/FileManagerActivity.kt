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
import androidx.core.view.doOnLayout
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
    private lateinit var zoom: SharedNativeZoom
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
        val windowId = WindowId(raw)
        id = windowId
        model.directory = model.repository.normalize(savedInstanceState?.getString("directory") ?: data.getString(BUNDLE_KEY_FILE_DIRECTORY) ?: model.repository.homePath)
        bindWindowLabel(provider.windowHost.registry, windowId)
        provider.windowHost.registry.onContainerOpened(windowId)
        zoom = SharedNativeZoom(this, provider.windowHost, windowId, data.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX))
        spatialDelegate.setSpatialContent()
        val initialFactor = provider.windowHost.windowZoomFactor(windowId)
        if (savedInstanceState == null && initialFactor != 1f) {
            window.decorView.doOnLayout { zoom.resize(1f, initialFactor) }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!provider.windowHost.backInputCoordinator.claimPlatformDelivery(android.os.SystemClock.uptimeMillis())) return
                if (screenshot?.platformBack() != true) back()
            }
        })
    }
    private fun back() {
        if (!model.handleBack()) id?.let(provider.windowHost::closeWindow)
    }
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (provider.windowHost.desktopShortcutPresses.consumeExisting(event.keyCode, event.downTime,
                event.action == android.view.KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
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

        var handLocked by remember { mutableStateOf(false) }
        val dragScroll by provider.windowDragScroll.collectAsState(false)
        val normalSoftInputMode = remember { window.attributes.softInputMode }
        LaunchedEffect(mode) {
            window.setSoftInputMode(if (mode == LinuxKeyboardMode.FULL)
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN else normalSoftInputMode)
        }
        val controller = remember { HostPcKeyboardController(restoreWindow = { id?.let(provider.windowHost::restoreWindow) }, nonEditingKey = { event -> if (!model.fileShortcut(event) && screenshotController()?.key(event) != true && event.action == android.view.KeyEvent.ACTION_DOWN && event.keyCode == android.view.KeyEvent.KEYCODE_ESCAPE) back() }) }
        DisposableEffect(controller) { keyboard = controller; onDispose { keyboard = null } }
        WindowSideControls(protection,beforeOpenBuiltinKeyboard=controller::closeSystemKeyboard, onKeyboardAttach = { controller.shortcut = it },
            onKeyboardDetach = { if (controller.shortcut === it) controller.shortcut = null }, windowKey = id?.raw.orEmpty(), onLockedChanged = { handLocked = it },
            zoomPercent = zoom.percent, onZoom = zoom::select,
            translationState = screenshot?.translationState,
            onOpenTranslation = { screenshotController()?.openTranslation() })
        HostPcKeyboardContent(controller, mode == LinuxKeyboardMode.FULL, owner=id,builtin=mode==LinuxKeyboardMode.BUILTIN) {
        CompositionLocalProvider(LocalWindowHandLocked provides handLocked, LocalHostDragScrollEnabled provides dragScroll,
            LocalDensity provides zoom.bodyDensity()) {
            val density = LocalDensity.current
            val edge = with(density) { (intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getInt(BUNDLE_KEY_TRANSPARENT_EDGE_PX) ?: 0).toDp() }
            FileManagerBody(model, id, provider, edge, pathEditingChanged = { pathEditing = it }) {
                screenshot?.ControlsPanel()
                screenshotSave.notice.Content()
                ScreenshotSavePanel(screenshotSave)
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
    internal fun handleBack(): Boolean {
        if (busy) return true
        when {
            dialog != null -> dialog = null
            multiSelecting -> {
                multiSelecting = false
                clearSelection()
            }
            directory != repository.homePath -> navigate(repository.parent(directory) ?: repository.homePath)
            else -> return false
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
