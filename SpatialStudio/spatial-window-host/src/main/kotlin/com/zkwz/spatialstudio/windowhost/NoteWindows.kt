package com.zkwz.spatialstudio.windowhost

import android.content.Context
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.Ids
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal fun noteWindowSizing(spec: WindowContainerSpec, density: Float): LinuxWindowSizing {
    val fixed = spec != WindowContainerSpecs.NOTE_PAPER
    val initial = if (fixed) expectedPx(spec.widthDp, spec.heightDp, density)
        else WindowContainerSpecs.fullHostInitialPixels(spec, density)
    val minimum = if (fixed) initial else expectedPx(280, 280, density)
    return LinuxWindowSizing(initial.width, initial.height, minimum.width, minimum.height,
        if (fixed) initial.width else 0, if (fixed) initial.height else 0).normalized()
}

internal class NoteDraft {
    val id = UUID.randomUUID().toString()
    val text = TextFieldState()
    val editing = NoteEditingState(text)
    var saving by mutableStateOf(false)
    var failed by mutableStateOf(false)
}

/** Application-owned work survives a Compose endpoint unmount. Stage-only callbacks die with the book binding. */
internal class NoteWindows(private val host: SpatialWindowHost, private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val store by lazy { NoteStore(File(context.noBackupFilesDir, "desk-notes"), scope) }
    private class Editor(val book: String, val scene: ImmersiveScene, draft: NoteDraft, val library: WindowId = Ids.newWindowId()) {
        var draft by mutableStateOf(draft)
    }
    private class Tear(val id: String, val scene: ImmersiveScene)
    private val drafts = mutableMapOf<String, NoteDraft>()
    private val editors = mutableMapOf<WindowId, Editor>()
    private val tearing = mutableMapOf<String, Tear>()

    private fun active(scene: ImmersiveScene) = host.workspace.presenter === scene &&
        host.workspace.state.value.let { it.mode == WorkspaceMode.IMMERSIVE && !it.switching }

    fun setOpen(scene: ImmersiveScene, book: String, open: Boolean): Boolean {
        if (!active(scene) || book in tearing) return false
        editors.entries.firstOrNull { it.value.book == book }?.let { (id, editor) ->
            val state = host.registry.windows.value[id]?.state
            if (open) return state == WindowState.OPEN || state == WindowState.OPENING
            if (editor.draft.saving || state == WindowState.CLOSING) return false
            discardDraft(book)
            closeEditor(id, editor)
            return true
        }
        if (!open) return true
        val id = Ids.newWindowId()
        val editor = Editor(book, scene, drafts.getOrPut(book, ::NoteDraft))
        editors[id] = editor
        val target = WidgetMenuTarget(book, DeskWidgetKind.NOTEBOOK)
        if (host.registerWidgetMenu(id, target, scene) &&
            host.registerWidgetMenu(editor.library, target.copy(libraryFor = id), scene)) return true
        editors.remove(id)
        closeEditor(id, editor)
        notice(R.string.note_editor_unavailable)
        return false
    }

    fun draft(window: WindowId): NoteDraft? = editors[window]?.draft

    fun discardDraft(book: String) {
        val draft = drafts[book] ?: return
        if (!draft.saving && drafts.remove(book, draft)) draft.editing.discard { store.discardDraft(draft.id) }
    }

    private fun closeIfOpen(window: WindowId) {
        if (host.registry.windows.value[window]?.state == WindowState.OPEN) host.closeWindow(window)
    }

    private fun closeEditor(window: WindowId, editor: Editor) {
        closeIfOpen(editor.library)
        closeIfOpen(window)
    }

    fun windowClosed(window: WindowId) {
        val primary = editors.remove(window)
        if (primary != null) closeIfOpen(primary.library)
        else editors.entries.firstOrNull { it.value.library == window }?.key?.let(::closeIfOpen)
    }

    fun bookUnbound(scene: ImmersiveScene, book: String) {
        tearing[book]?.takeIf { it.scene === scene }?.let { tearing.remove(book) }
        val (window, editor) = editors.entries.firstOrNull { it.value.scene === scene && it.value.book == book } ?: return
        closeEditor(window, editor)
    }

    fun confirm(window: WindowId) {
        val editor = editors[window] ?: return
        val draft = editor.draft
        if (host.registry.windows.value[window]?.state != WindowState.OPEN) return
        if (draft.saving || draft.editing.attaching) return
        draft.saving = true
        draft.failed = false
        val body = draft.text.text.toString()
        scope.launch {
            try { store.save(draft.id, body, create = true) }
            catch (_: Exception) {
                draft.failed = true; draft.saving = false
                return@launch
            }
            issueFromStage(editor, window)
        }
    }

    private fun issueFromStage(editor: Editor, window: WindowId) {
        drafts.remove(editor.book, editor.draft)
        val liveEditor = editors.entries.firstOrNull { it.value.draft === editor.draft }
        val issue = liveEditor?.key == window && active(editor.scene) && host.registry.windows.value[window]?.state == WindowState.OPEN
        val keepOpen = issue && editor.scene.modelPlacement.widgetLocked(editor.book)
        if (liveEditor != null && !keepOpen) {
            val currentScene = liveEditor.value.scene
            if (active(currentScene)) currentScene.modelPlacement.rememberWidgetMenu(editor.book, false)
            closeEditor(liveEditor.key, liveEditor.value)
        }
        if (!issue) return  // Stored; recoverable even when the originating Stage disappeared.
        val tear = Tear(editor.draft.id, editor.scene)
        fun resetOpenDraft() {
            if (keepOpen && editors[window] === editor && host.registry.windows.value[window]?.state == WindowState.OPEN) {
                editor.draft = drafts.getOrPut(editor.book, ::NoteDraft)
            }
        }
        tearing[editor.book] = tear
        val started = try {
            editor.scene.modelPlacement.tearDeskNote(editor.book) {
                if (tearing.remove(editor.book, tear) && active(editor.scene) && store.notes.value.any { it.id == tear.id }) {
                    if (paper(tear.id, editor.scene, editor.book) == null) notice(R.string.note_saved_not_shown)
                }
                resetOpenDraft()
            }
        } catch (failure: Exception) {
            StructuredLog.event(LogLevel.ERROR, Component.WINDOW_HOST, "note_tear", windowId = window.raw,
                result = "error", fields = mapOf("reason" to failure.javaClass.simpleName))
            false
        }
        if (!started) {
            if (tearing.remove(editor.book, tear)) notice(R.string.note_saved_not_shown)
            resetOpenDraft()
        }
    }

    fun reopen(entryId: String): WindowId? {
        val scene = host.workspace.presenter as? ImmersiveScene ?: return null
        if (!active(scene) || store.notes.value.none { it.id == entryId }) return null
        if (tearing.values.any { it.id == entryId } || drafts.values.any { it.id == entryId && it.saving }) {
            notice(R.string.note_tearing)
            return null
        }
        return paper(entryId, scene, null)
    }

    private fun paper(entryId: String, scene: ImmersiveScene, book: String?): WindowId? {
        host.registry.windows.value.values.firstOrNull { it.noteEntryId == entryId }?.let {
            return it.windowId.takeIf { id -> it.state != WindowState.CLOSING && host.restoreWindow(id) }
        }
        val id = Ids.newWindowId()
        return id.takeIf { host.registerNotePaper(id, entryId, book, scene) }
    }

    /** Accepted writes are owned by the app, not by a soon-to-be-parked/deleted paper composition. */
    fun change(entryId: String, body: String?, completed: (Boolean) -> Unit) {
        scope.launch {
            try {
                if (body != null) store.save(entryId, body, create = false)
                else {
                    store.delete(entryId)
                    host.registry.windows.value.values.firstOrNull { it.noteEntryId == entryId && it.state == WindowState.OPEN }
                        ?.let { host.closeWindow(it.windowId) }
                    (host.workspace.presenter as? ImmersiveScene)?.propSurfaces?.remove("paper:$entryId")
                }
            } catch (_: Exception) {
                completed(false)
                return@launch
            }
            completed(true)
        }
    }

    private fun notice(message: Int) { host.showSystemNotification(context.getString(message)) }
}
