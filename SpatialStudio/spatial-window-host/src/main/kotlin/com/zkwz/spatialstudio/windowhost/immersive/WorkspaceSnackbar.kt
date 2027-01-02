package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.windows.*
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/** The SDK's opaque duration cannot be read through public APIs; keep duration in our own contract. */
data class WorkspaceSnackbarDuration private constructor(val milliseconds: Long,internal val nativeDefault: Boolean=false) {
    companion object {
        val Default=WorkspaceSnackbarDuration(4000,true)
        fun custom(durationMs: Long)=WorkspaceSnackbarDuration(durationMs.coerceAtLeast(1))
    }
}
private const val NOTICE_REPEAT_INTERVAL_MS = 3_000L

abstract class WorkspaceSnackbarHostState {
    private class Notice(val message: String, val description: String, var lastRequest: Long) {
        var pending = true
    }
    private val notices = mutableListOf<Notice>()

    abstract fun dismiss()
    abstract suspend fun show(message: @Composable () -> Unit,description: (@Composable () -> Unit)?=null,
        leadingIcon: (@Composable () -> Unit)?=null,trailingActions: (@Composable SnackbarAction.() -> Unit)?=null,
        duration: WorkspaceSnackbarDuration=WorkspaceSnackbarDuration.Default,enableBackgroundMaterial: Boolean=true,backgroundColor: Color?=null): SnackbarResult
    suspend fun show(message: String,description: String="",leadingIcon: (@Composable () -> Unit)?=null,action: String="",
        duration: WorkspaceSnackbarDuration=WorkspaceSnackbarDuration.Default,enableBackgroundMaterial: Boolean=true,backgroundColor: Color?=null): SnackbarResult {
        // Reserve the text before either host can suspend waiting for its display queue.
        val notice = if (action.isEmpty() && leadingIcon == null) {
            val now = SystemClock.elapsedRealtime()
            notices.removeAll { !it.pending && now - it.lastRequest >= NOTICE_REPEAT_INTERVAL_MS }
            notices.firstOrNull { it.message == message && it.description == description }?.let {
                it.lastRequest = now
                return SnackbarResult.Dismissed
            }
            Notice(message, description, now).also { notices.add(it) }
        } else null
        try {
            return show(message={Text(message)},description=description.takeIf {it.isNotEmpty()}?.let {{Text(it)}},leadingIcon=leadingIcon,
                trailingActions=action.takeIf {it.isNotEmpty()}?.let {{Button(onClick={performAction()}) {Text(it)}}},
                duration=duration,enableBackgroundMaterial=enableBackgroundMaterial,backgroundColor=backgroundColor)
        } finally {
            notice?.pending = false
        }
    }
}
val LocalWorkspaceSnackbarHostState=staticCompositionLocalOf<WorkspaceSnackbarHostState> {error("WorkspaceSnackbarHost is required")}
private class SharedSnackbar(private val native: SnackbarHostState): WorkspaceSnackbarHostState() {
    override fun dismiss()=native.dismiss()
    override suspend fun show(message: @Composable () -> Unit,description: (@Composable () -> Unit)?,leadingIcon: (@Composable () -> Unit)?,
        trailingActions: (@Composable SnackbarAction.() -> Unit)?,duration: WorkspaceSnackbarDuration,enableBackgroundMaterial: Boolean,backgroundColor: Color?)=
        native.show(message,description,leadingIcon,trailingActions,if(duration.nativeDefault)SnackbarDuration.Default else SnackbarDuration.custom(duration.milliseconds),enableBackgroundMaterial,backgroundColor)
}
private class ModelSnackbar: WorkspaceSnackbarHostState() {
    data class Message(val message: @Composable () -> Unit,val description: (@Composable () -> Unit)?,val icon: (@Composable () -> Unit)?,
        val actions: (@Composable SnackbarAction.() -> Unit)?,val background: Color?,val material: Boolean,val result: CompletableDeferred<SnackbarResult>)
    var current by mutableStateOf<Message?>(null)
    private val queue=Mutex()
    override fun dismiss() {current?.result?.complete(SnackbarResult.Dismissed)}
    override suspend fun show(message: @Composable () -> Unit,description: (@Composable () -> Unit)?,leadingIcon: (@Composable () -> Unit)?,
        trailingActions: (@Composable SnackbarAction.() -> Unit)?,duration: WorkspaceSnackbarDuration,enableBackgroundMaterial: Boolean,backgroundColor: Color?): SnackbarResult = queue.withLock {
        val item=Message(message,description,leadingIcon,trailingActions,backgroundColor,enableBackgroundMaterial,CompletableDeferred())
        current=item
        try {withTimeoutOrNull(duration.milliseconds) {item.result.await()}?:SnackbarResult.Dismissed}
        finally {if(current===item)current=null}
    }
}

/** Queue and action semantics are shared; Full feedback is attached to the requesting model. */
@Composable
fun WorkspaceSnackbarHost(content: @Composable () -> Unit) {
    if(LocalModelPanelContext.current==null) {
        val native=LocalSnackbarHostState.current
        val state=remember(native) {SharedSnackbar(native)}
        CompositionLocalProvider(LocalWorkspaceSnackbarHostState provides state,content=content)
    } else {
        val state=remember {ModelSnackbar()}
        DisposableEffect(state) {onDispose {state.dismiss()}}
        CompositionLocalProvider(LocalWorkspaceSnackbarHostState provides state) {
            content()
            state.current?.let {item ->
                key(item) {
                    // Match the window-local Snackbar: its bottom stays inside the owner's bottom.
                    val placement=ModelPanelPlacement(NormalizedPoint3D.Bottom,AugmentContentAlignment.BottomCenter,
                        Vector3(0f,with(LocalDensity.current) {(-16).dp.toPx()},0f),null)
                    ModelPanel(ModelPanelAnchor.CENTER,widthM=null,placement=placement) {
                        val actions=remember(item) {object: SnackbarAction {
                            override fun dismiss() {item.result.complete(SnackbarResult.Dismissed)}
                            override fun performAction() {item.result.complete(SnackbarResult.ActionPerformed)}
                        }}
                        val shape=RoundedCornerShape(16.dp)
                        val background=item.background?.let {Modifier.background(it,shape)}
                            ?:if(item.material)Modifier.workspacePanelBackground(shape)else Modifier
                        Row(Modifier.widthIn(max=600.dp).then(background).padding(16.dp),
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            item.icon?.invoke()
                            Column(Modifier.weight(1f,fill=false)) {item.message();item.description?.invoke()}
                            item.actions?.invoke(actions)
                        }
                    }
                }
            }
        }
    }
}
