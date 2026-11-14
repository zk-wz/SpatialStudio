package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text

/** Manual workspace acceptance surface: no automatic opening, input injection, or extra Stage. */
@Composable
internal fun ColumnScope.ModelApplicationTestPanel(scene: ImmersiveScene) {
    val apps = scene.modelApplications
    val colors = workspaceComponentColors()
    Text("轻点选择，射线按住模型任意实体拖动；可先拖开 A 再打开 B。", color = colors.labelSecondary)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("A", "B").forEach { slot ->
            WorkspaceButton(onClick = { apps.open("sandbox-duel", slot) }, enabled = scene.presentationReady,
                modifier = Modifier.weight(1f), colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("打开沙盘 $slot") }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("手柄：${apps.title(apps.inputOwnerId) ?: "未接管"}", color = colors.labelPrimary, modifier = Modifier.weight(1f))
        WorkspaceButton(onClick = { apps.pauseInput() }, enabled = apps.inputOwnerId != null,
            colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("释放") }
    }
    val scroll = rememberLazyListState()
    LazyColumn(Modifier.weight(1f).fillMaxWidth().workspaceScrollMotion(scroll), state = scroll,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(apps.instances.values.toList(), key = { it.instanceId.raw }) { app ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                val state = when { !app.visible -> "已最小化"; app.captured -> "正在操控"; app.running -> "AI 巡游"; else -> "已暂停" }
                Text("${app.title} · $state${if (apps.focusedId == app.instanceId) " · 已聚焦" else ""}", color = colors.labelPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WorkspaceButton(onClick = { apps.restore(app.instanceId) }, colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("显示") }
                    WorkspaceButton(onClick = { apps.minimize(app.instanceId) }, enabled = app.visible,
                        colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("最小化") }
                    WorkspaceButton(onClick = { apps.close(app.instanceId) }, colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("关闭") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WorkspaceButton(onClick = { apps.recenter(app.instanceId) }, colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("放到面前") }
                    WorkspaceButton(onClick = { apps.pause(app.instanceId) }, colors = workspaceButtonColors(), size = ButtonDefaults.Small) { Text("暂停") }
                }
            }
        }
    }
}
