package com.zkwz.spatialstudio.windowhost

import android.app.Application
import android.content.Context
import android.view.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.zkwz.spatialstudio.media.*
import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * Application-owned business state. A presentation disposal (park/Stage rebuild) only unbinds its
 * own views and frame requests; one real registry close clears the stores.
 */
enum class HostSettingsDestination { ADVANCED, GESTURES }

internal class HostContentSessions(context: Context) {
    private val application = context.applicationContext as Application

    /**
     * Saved values for one business window. Only data lives here: a binding borrows the live
     * composition's registry through a weak reference and never retains the composition tree.
     */
    internal class UiMemory {
        private var values: Map<String, List<Any?>>? = null
        /** The live composition owns its provider tree; a business session must not retain it. */
        private var liveRegistry: java.lang.ref.WeakReference<SaveableStateRegistry>? = null

        /**
         * A new binding captures the still-live previous composition's saved values before it
         * starts, and a late disposal of an older composition can never overwrite the current
         * registry. The registry itself is only weakly held: the composition owns it while it is
         * alive. The effect follows content so reverse-order disposal saves before child providers
         * unregister.
         */
        @Composable
        fun Content(content: @Composable () -> Unit) {
            // Keep the platform's saveability policy; the live composition alone owns this registry.
            val parent = checkNotNull(LocalSaveableStateRegistry.current) {
                "Host content requires a SavedStateRegistryOwner-backed SaveableStateRegistry"
            }
            val registry = remember(this) {
                val restored = liveRegistry?.get()?.performSave() ?: values
                values = restored
                SaveableStateRegistry(restored, parent::canBeSaved).also {
                    liveRegistry = java.lang.ref.WeakReference(it)
                }
            }
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry, content = content)
            DisposableEffect(this, registry) {
                onDispose {
                    if (liveRegistry?.get() === registry) {
                        values = registry.performSave(); liveRegistry = null
                    }
                }
            }
        }
    }

    private val files = mutableMapOf<WindowId, ViewModelStoreOwner>()
    private val media = mutableMapOf<WindowId, HostedMediaSession>()
    private val ui = mutableMapOf<WindowId, UiMemory>()

    fun files(id: WindowId, directory: String): FileManagerModel {
        val owner = files.getOrPut(id) { object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() } }
        val existing = owner.viewModelStore["files"] as? FileManagerModel
        if (existing != null) return existing
        val model = ViewModelProvider(owner, ViewModelProvider.AndroidViewModelFactory.getInstance(application))["files", FileManagerModel::class.java]
        model.directory = model.repository.normalize(directory)
        return model
    }
    private val settingsDestinationHandlers = mutableMapOf<WindowId, (HostSettingsDestination) -> Unit>()
    private val pendingSettingsDestinations = mutableMapOf<WindowId, HostSettingsDestination>()

    fun bindSettingsDestinationHandler(id: WindowId, handler: (HostSettingsDestination) -> Unit): AutoCloseable {
        settingsDestinationHandlers[id] = handler
        pendingSettingsDestinations.remove(id)?.let(handler)
        return AutoCloseable { if (settingsDestinationHandlers[id] === handler) settingsDestinationHandlers.remove(id) }
    }

    fun requestSettingsDestination(id: WindowId, destination: HostSettingsDestination) {
        val handler = settingsDestinationHandlers[id]
        if (handler != null) handler(destination) else pendingSettingsDestinations[id] = destination
    }

    private val backHandlers = mutableMapOf<WindowId, () -> Boolean>()
    fun bindBackHandler(id: WindowId, handler: () -> Boolean): AutoCloseable {
        backHandlers[id] = handler
        return AutoCloseable { if (backHandlers[id] === handler) backHandlers.remove(id) }
    }

    fun handleBack(id: WindowId): Boolean =
        backHandlers[id]?.invoke() == true ||
            (files[id]?.viewModelStore?.get("files") as? FileManagerModel)?.handleBack() == true

    data class Playback(val path: String, val snapshot: MediaPlaybackSnapshot)
    private val transfers = mutableMapOf<WindowId, Playback>()

    fun savePlayback(id: WindowId, file: java.io.File, snapshot: MediaPlaybackSnapshot) {
        val path = file.relativeTo(application.filesDir.canonicalFile).invariantSeparatorsPath
        transfers[id] = Playback(path, snapshot)
    }

    fun takePlayback(id: WindowId) = transfers.remove(id)

    fun leaveStage(id: WindowId) {
        val session = media.remove(id) ?: return
        session.source?.let { savePlayback(id, it, session.playbackForTransfer()) }
        session.close()
    }

    fun media(id: WindowId, path: String?, benchmark: MediaBenchmarkDecode?): HostedMediaSession =
        media.getOrPut(id) {
            val transfer = takePlayback(id)
            HostedMediaSession(application, transfer?.path ?: path, benchmark, transfer?.snapshot)
        }
    fun playing(id: WindowId): Boolean = (media[id]?.snapshot ?: transfers[id]?.snapshot)?.state == MediaPlaybackState.PLAYING
    fun mediaSnapshot(id: WindowId): MediaPlaybackSnapshot? = media[id]?.snapshot
    fun controlMedia(id: WindowId, command: MediaCommand): MediaPlaybackSnapshot? {
        val session = media[id] ?: return null
        session.command(command)
        return session.snapshot
    }
    fun close(id: WindowId) { transfers.remove(id); settingsDestinationHandlers.remove(id); pendingSettingsDestinations.remove(id); backHandlers.remove(id); files.remove(id)?.viewModelStore?.clear(); media.remove(id)?.close(); ui.remove(id) }

    @Composable
    fun Content(id: WindowId, content: @Composable () -> Unit) {
        val memory = remember(id) { ui.getOrPut(id) { UiMemory() } }
        memory.Content(content)
    }
}

/**
 * Business media session: source, controller and snapshot outlive every Surface. Outputs are
 * per-attach tokens; a Surface/Texture is released only by its own backend detach callback, and a
 * stale callback can never stop a newer producer. No Activity, View or Compose tree is retained.
 */
internal class HostedMediaSession(private val context: Context, path: String?, private val benchmark: MediaBenchmarkDecode?, restored: MediaPlaybackSnapshot? = null) : AutoCloseable {
    private val access = androidMediaSources(context)
    var source by mutableStateOf(path?.let { runCatching { access.resolve(it) }.getOrNull() }); private set
    var snapshot by mutableStateOf(if (path != null && source == null) MediaPlaybackSnapshot(MediaPlaybackState.ERROR, error = "media-source-unavailable")
        else restored ?: MediaPlaybackSnapshot(MediaPlaybackState.IDLE)); private set
    private var controller: HostMediaController? = null
    private var releasing: HostMediaController? = null
    private var generation = 0L
    private var owner = 0L
    private var nextOutput = 0L
    private class Output(val token: Long, val epoch: Long, val surface: Surface) {
        val releases = mutableListOf<() -> Unit>()
        var attached = false
        var stopped = false
        fun stop() { if (stopped) return; stopped = true; releases.forEach { it() }; releases.clear() }
    }
    private var active: Output? = null
    private val outputs = mutableMapOf<Long, Output>()
    private var closed = false
    private var switching = false
    private var lifecycleResume = false

    fun playbackForTransfer(): MediaPlaybackSnapshot {
        val current = controller?.snapshot() ?: snapshot
        return if (lifecycleResume) current.copy(state = MediaPlaybackState.PLAYING) else current
    }

    fun bind(): Long = ++owner

    /** Returns the token this exact Surface must later pass to [detach]. */
    fun attach(epoch: Long, surface: Surface): Long {
        val output = Output(++nextOutput, epoch, surface)
        outputs[output.token] = output
        if (closed || epoch != owner) return output.token
        val previous = active
        active = output
        output.attached = true
        val current = controller
        if (current != null) {
            current.attachSurface(surface) {
                previous?.takeIf { it !== output }?.let { retire(it) }
            }
        } else {
            // A controller still releasing owns its old Surface until it reports completion.
            val pendingRelease = releasing
            if (pendingRelease != null) pendingRelease.release { previous?.takeIf { it !== output }?.let(::retire) }
            else previous?.takeIf { it !== output }?.let(::retire)
            start()
        }
        return output.token
    }

    fun detach(token: Long, release: () -> Unit) {
        val output = outputs[token] ?: run { release(); return }
        if (output.stopped) { outputs.remove(token); return }
        output.releases += release
        if (output !== active) {
            // A newer attach already requested this output's backend detach; that callback retires it.
            // An output that was never attached (stale epoch/closed) has no producer to wait for.
            if (!output.attached) retire(output)
            return
        }
        active = null
        val current = controller ?: releasing
        if (current == null) retire(output) else current.attachSurface(null) { retire(output) }
    }

    private fun retire(output: Output) {
        outputs.remove(output.token)
        output.stop()
    }

    private fun start() {
        if (closed || switching || controller != null) return
        val surface = active?.surface ?: return
        val file = source ?: return
        val token = ++generation
        controller = HostMediaControllerFactory.create(context, file, surface, benchmark, snapshot.let {
            if (it.state == MediaPlaybackState.IDLE) it.copy(state = MediaPlaybackState.PREPARING) else it
        }) { value -> if (!closed && token == generation) snapshot = value }
    }

    fun command(command: MediaCommand) {
        if (closed) return
        if (command == MediaCommand.Pause || command == MediaCommand.Play) lifecycleResume = false
        controller?.execute(command)
    }

    /**
     * Stage/Activity pause: the only path that may pause playing media; park never calls it.
     * [epoch] is the binding's own producer epoch, so a stale Activity can never pause a newer one.
     */
    fun pauseForLifecycle(epoch: Long) {
        if (closed || epoch != owner || snapshot.state != MediaPlaybackState.PLAYING) return
        lifecycleResume = true
        controller?.execute(MediaCommand.Pause)
    }
    fun resumeFromLifecycle(epoch: Long) {
        if (closed || epoch != owner || !lifecycleResume) return
        lifecycleResume = false
        controller?.execute(MediaCommand.Play)
    }

    fun choose(entry: MediaBrowserEntry, subtitle: Boolean) {
        if (closed || switching) return
        val file = runCatching { access.resolve(entry.relativePath, subtitle) }.getOrNull() ?: return
        if (subtitle) { command(MediaCommand.AddExternalSubtitle(entry.relativePath)); return }
        switching = true; generation++; lifecycleResume = false
        val previous = controller; controller = null; releasing = previous
        fun next() {
            if (releasing === previous) releasing = null
            if (!closed) { source = file; snapshot = MediaPlaybackSnapshot(MediaPlaybackState.PREPARING); switching = false; start() }
        }
        if (previous == null) next() else previous.release(::next)
    }

    override fun close() {
        if (closed) return
        closed = true; generation++
        val current = controller ?: releasing
        controller = null; releasing = null
        active = null
        val pending = outputs.values.toList()
        fun released() { pending.forEach { retire(it) } }
        if (current == null) released() else current.release(::released)
    }
}
