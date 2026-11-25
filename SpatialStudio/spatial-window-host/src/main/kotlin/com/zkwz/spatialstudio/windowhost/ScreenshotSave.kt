package com.zkwz.spatialstudio.windowhost

import android.app.Application
import android.os.SystemClock
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModelProvider
import java.io.File
import java.lang.ref.WeakReference
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect

/** An in-place SDK popup; never starts another Activity or a system file manager. */
internal class ScreenshotSave(private val activity: ComponentActivity, private val modelKey: String? = null) : DefaultLifecycleObserver {
    val notice = ScreenshotNotice()
    val browser by lazy { ScreenshotSaveBrowser(activity) }
    private val model by lazy {
        if (modelKey == null) ViewModelProvider(activity)[ScreenshotSaveModel::class.java]
        else ViewModelProvider(activity)[modelKey, ScreenshotSaveModel::class.java]
    }
    private val ui = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var observer: Job? = null
    private var finished: ((String) -> Unit)? = null
    var anchor by mutableStateOf<androidx.compose.ui.unit.IntRect?>(null)
    var open by mutableStateOf(false)
        private set
    var directory by mutableStateOf("")
    var filename by mutableStateOf("")
    var canConfirm = false
    private var dismissalKey: Int? = null
    var error by mutableStateOf(false)
    var replacement by mutableStateOf<File?>(null)
    private var rootRef: WeakReference<View>? = null
    val root get() = rootRef?.get()
    val buttonBounds = mutableMapOf<String,android.graphics.Rect>()
    val status get() = model.status.toMap()+mapOf("popupOpen" to open,"popupAttached" to (root?.isAttachedToWindow == true),"canConfirm" to canConfirm,"replacePrompt" to (replacement != null))

    init { activity.lifecycle.addObserver(this) }
    fun attach(view: View) { rootRef = WeakReference(view) }
    fun detach(view: View) { if (root === view) { rootRef = null; buttonBounds.clear() } }
    fun save(prepare: (File) -> Unit,complete: (String) -> Unit = {}): Boolean {
        if (!model.begin(prepare)) return false
        if (directory.isEmpty()) directory = browser.homePath
        finished = complete; error = false; replacement = null
        filename = "Screenshot-${java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))}.png"
        open = true
        return true
    }
    fun navigate(path: String) { directory = browser.normalize(path,directory); error = false; replacement = null }
    fun confirm(overwrite: Boolean = false) {
        if (!open) return
        val file = runCatching { browser.target(directory,filename) }.getOrElse { error = true; return }
        if (file.exists() && !overwrite) { replacement = file; return }
        replacement = null; open = false
        model.destination(file,overwrite)
    }
    fun cancel() { if (!open) return; open = false; replacement = null; model.destination(null,false) }
    fun key(event: android.view.KeyEvent): Boolean {
        if (event.keyCode == dismissalKey) {
            if (event.action == android.view.KeyEvent.ACTION_UP) dismissalKey = null
            return true
        }
        if (!open || event.keyCode !in setOf(android.view.KeyEvent.KEYCODE_ESCAPE,android.view.KeyEvent.KEYCODE_BACK)) return false
        if (event.action == android.view.KeyEvent.ACTION_DOWN) {
            val coordinator = (activity.applicationContext as SpatialWindowHostProvider).windowHost.backInputCoordinator
            if (event.keyCode == android.view.KeyEvent.KEYCODE_BACK && !coordinator.claimKeyDelivery(event.eventTime,SystemClock.uptimeMillis())) return true
            dismissalKey = event.keyCode; cancel()
        }
        return true
    }
    fun platformBack(): Boolean {
        if (!open) return false
        if ((activity.applicationContext as SpatialWindowHostProvider).windowHost.backInputCoordinator.claimPlatformDelivery(SystemClock.uptimeMillis())) cancel()
        return true
    }
    override fun onStart(owner: LifecycleOwner) {
        observer = ui.launch {
            model.outcome.collect { result ->
                if (result == null) return@collect
                model.outcome.value = null; open = false
                when(result) { "saved" -> notice.show(R.string.screenshot_saved); "failed" -> notice.show(R.string.screenshot_failed) }
                val callback = finished; finished = null; callback?.invoke(result)
            }
        }
    }
    override fun onStop(owner: LifecycleOwner) { observer?.cancel(); observer = null }
    override fun onDestroy(owner: LifecycleOwner) { activity.lifecycle.removeObserver(this); model.cancelUnselected(); open = false; finished = null; ui.cancel() }
}

/** Owns immutable PNGs; an accepted write never needs the source Activity to stay alive. */
internal class ScreenshotSaveModel(application: Application) : AndroidViewModel(application) {
    private data class Target(val file: File,val overwrite: Boolean)
    private class Pending(val token: String = UUID.randomUUID().toString(),val target: CompletableDeferred<Target?> = CompletableDeferred())
    private val work = CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private var current: Pending? = null
    private var running = 0
    private var cleared = false
    val outcome = MutableStateFlow<String?>(null)
    var status: Map<String,Any> = mapOf("phase" to "idle")
    fun begin(prepare: (File) -> Unit): Boolean {
        if (cleared || current != null) return false
        val pending = Pending(); current = pending; running++
        status = mapOf("phase" to "choosing","requestedAt" to SystemClock.elapsedRealtime())
        work.launch {
            var encoded: File? = null
            var temporary: File? = null
            var reserved: File? = null
            var result = "failed"
            try {
                val dir = File(getApplication<Application>().cacheDir,"screenshot-save").apply { check(isDirectory || mkdirs()) }
                val png = File(dir,"${pending.token}.png"); encoded = png
                val start = SystemClock.elapsedRealtime(); prepare(png)
                check(png.length() in 1..WindowScreenshot.MAX_PNG_BYTES.toLong())
                withContext(Dispatchers.Main.immediate) { if (current === pending) status = status+("encodeMs" to (SystemClock.elapsedRealtime()-start)) }
                val target = pending.target.await()
                if (target == null) result = "cancelled"
                else {
                    ScreenshotSaveBrowser(getApplication()).validateTarget(target.file)
                    withContext(Dispatchers.Main.immediate) { if (current === pending) status = status+("phase" to "writing") }
                    val temp = File(target.file.parentFile,".SpatialStudio-${pending.token}.part"); temporary = temp
                    check(temp.createNewFile())
                    png.inputStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                    if (!target.overwrite) { check(target.file.createNewFile()); reserved = target.file }
                    Files.move(temp.toPath(),target.file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
                    reserved = null; result = "saved"
                }
            } catch (_: Exception) { result = "failed" }
            finally {
                encoded?.delete(); temporary?.delete(); reserved?.delete()
                withContext(Dispatchers.Main.immediate) {
                    complete(pending,result); running--
                    if (cleared && running == 0) work.cancel()
                }
            }
        }
        return true
    }
    fun destination(file: File?,overwrite: Boolean) {
        current?.let { pending ->
            pending.target.complete(file?.let { Target(it,overwrite) })
            if (file == null) complete(pending,"cancelled")
        }
    }
    fun cancelUnselected() { current?.let { if (!it.target.isCompleted) destination(null,false) } }
    private fun complete(pending: Pending,result: String) {
        if (current !== pending) return
        current = null; status = status+("phase" to result); outcome.value = result
    }
    override fun onCleared() { cleared = true; cancelUnselected(); if (running == 0) work.cancel() }
}
