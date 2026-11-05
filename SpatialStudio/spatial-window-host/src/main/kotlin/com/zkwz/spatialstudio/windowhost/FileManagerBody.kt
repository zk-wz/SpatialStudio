package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceCheckbox as Checkbox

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.*
import com.zkwz.spatialstudio.files.FileEntry
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.*

/** Shared browser business UI, independent of an Activity or spatial container. */
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun FileManagerBody(model: FileManagerModel, id: com.zkwz.spatialstudio.runtime.api.WindowId?,
    provider: SpatialWindowHostProvider, edge: androidx.compose.ui.unit.Dp = 0.dp,
    pathEditingChanged: (Boolean) -> Unit = {}, extraContent: @Composable () -> Unit = {}) {
            val english = LocalConfiguration.current.locales[0].language != "zh"
            fun label(zh: String, en: String) = if (english) en else zh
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
                visibleEntries = { model.visibleEntries = it }, pathEditingChanged = pathEditingChanged,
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
                                    LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp).workspaceScrollMotion(list).hostDragScroll(list), state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        items(applications, key = { it.desktopId }) { application ->
                                            val chosen = model.selectedApplication == application.desktopId
                                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                                                .background(if (chosen) FileManagerColors.Selected else androidx.compose.ui.graphics.Color.Transparent)
                                                .spatialHoverEffect(style = SpatialHoverStyle.Highlight).workspaceControlFeedback()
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
                            Row(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).spatialHoverEffect(style = SpatialHoverStyle.Highlight).workspaceControlFeedback()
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
            extraContent()
            if (model.dialog != "open-with") model.notice.Content()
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
