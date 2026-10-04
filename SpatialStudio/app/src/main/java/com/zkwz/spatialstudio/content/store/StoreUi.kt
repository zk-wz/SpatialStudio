package com.zkwz.spatialstudio.content.store

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.zkwz.spatialstudio.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.catalog.ValidationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val StoreCaption = Color(0xFF3A3A3A)
val StoreCardFill = Color(0xF2F7F7F7)
val StoreNavWidth = 144.dp
private val CardShape = RoundedCornerShape(16.dp)

fun validationLabel(status: ValidationStatus): String = when (status) {
    ValidationStatus.VERIFIED -> "已验证"
    ValidationStatus.UNVERIFIED -> "待验证"
    ValidationStatus.INCOMPATIBLE -> "不兼容"
}

fun categoryLabel(category: StoreCategory): String = when (category) {
    StoreCategory.ALL -> "全部分类"
    StoreCategory.OFFICE -> "办公"
    StoreCategory.DEVELOPMENT -> "开发"
    StoreCategory.GRAPHICS -> "图像"
    StoreCategory.MEDIA -> "影音"
    StoreCategory.TOOLS -> "工具"
    StoreCategory.EDUCATION -> "教育"
    StoreCategory.OTHER -> "其它"
}

fun actionLabel(item: StoreItemSnapshot): String = when {
    item.disabledReason != null -> when (item.disabledReason) {
        "incompatible" -> "不兼容"
        "xwayland-required" -> "需要 XWayland"
        "unsupported" -> "不支持"
        else -> "不可用"
    }
    item.action == StoreAction.OPEN -> "打开"
    item.action == StoreAction.INSTALL -> "安装"
    else -> "不可用"
}

@Composable
fun StoreSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    SearchField(
        value = value,
        onValueChange = onValueChange,
        onSearch = onValueChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder, fontSize = 16.sp, color = StoreCaption) },
    )
}

/** Exact APK-owned desktop identities; never resolve a remote icon path to a resource. */
internal fun bundledStoreIcon(desktopId: String?): Int? = when (desktopId) {
    "spatialdesktop-terminal.desktop", "foot.desktop" -> R.drawable.store_foot
    "org.xfce.mousepad.desktop" -> R.drawable.store_mousepad
    "thunar.desktop" -> R.drawable.store_thunar
    "gimp.desktop" -> R.drawable.store_gimp
    "mpv.desktop" -> R.drawable.store_mpv
    "imv.desktop", "imv-dir.desktop" -> R.drawable.store_image
    "libreoffice-writer.desktop" -> R.drawable.store_libreoffice_writer
    "libreoffice-calc.desktop" -> R.drawable.store_libreoffice_calc
    "libreoffice-impress.desktop" -> R.drawable.store_libreoffice_impress
    "chromium.desktop" -> R.drawable.store_chromium
    "vim.desktop" -> R.drawable.store_vim
    else -> null
}

@Composable
fun StoreAppIcon(
    item: StoreItemSnapshot,
    controller: StoreController,
    sizeDp: Int = 64,
) {
    val bundled = bundledStoreIcon(item.desktopId)
    val bitmap by produceState<Bitmap?>(initialValue = null, item.id, item.generation) {
        value = if (bundled != null) null else withContext(Dispatchers.IO) {
            val file = controller.resolveIconFile(item) ?: return@withContext null
            controller.iconDecoder.decodeFile(file, controller.iconCacheKey(item, file))
        }
    }
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFFE8E8E8)),
        contentAlignment = Alignment.Center,
    ) {
        val current = bitmap
        if (bundled != null) {
            Image(painterResource(bundled), contentDescription = item.name,
                modifier = Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
        } else if (current != null) {
            Image(
                bitmap = current.asImageBitmap(),
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
        } else {
            Image(painterResource(R.drawable.store_generic), contentDescription = item.name,
                modifier = Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
fun StoreAppCard(
    item: StoreItemSnapshot,
    controller: StoreController,
    onOpenDetail: () -> Unit,
    runningCount: Int = 0,
    modifier: Modifier = Modifier,
) {
    val startingApps by controller.startingApps.collectAsState()
    val starting = item.action == StoreAction.OPEN && item.desktopId in startingApps
    val enabled = item.action != StoreAction.NONE && item.disabledReason == null && !starting
    Column(
        modifier
            .clip(CardShape)
            .background(StoreCardFill)
            .clickable(onClick = onOpenDetail)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            StoreAppIcon(item, controller)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (item.summary.isNotBlank()) {
                    Text(
                        item.summary,
                        fontSize = 14.sp,
                        color = StoreCaption,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (runningCount > 0) {
                    Text("运行中 $runningCount", fontSize = 14.sp, color = StoreCaption)
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(validationLabel(item.validation), fontSize = 14.sp, color = StoreCaption)
            if (item.installed) {
                Spacer(Modifier.width(8.dp))
                Text("已安装", fontSize = 14.sp, color = StoreCaption)
            }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = {
                    when (item.action) {
                        StoreAction.OPEN -> controller.open(item)
                        StoreAction.INSTALL -> controller.requestInstall(item)
                        StoreAction.NONE -> Unit
                    }
                },
                enabled = enabled,
            ) {
                Text(if (starting) "正在启动…" else actionLabel(item))
            }
        }
    }
}

@Composable
fun StoreAppGrid(
    items: List<StoreItemSnapshot>,
    controller: StoreController,
    runningCounts: Map<String, Int> = emptyMap(),
    onOpenDetail: (StoreItemSnapshot) -> Unit,
    gridState: LazyGridState = rememberLazyGridState(),
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columns = if (maxWidth < 560.dp) 1 else 2
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(items, key = { it.id }) { item ->
                StoreAppCard(
                    item = item,
                    controller = controller,
                    onOpenDetail = { onOpenDetail(item) },
                    runningCount = runningCounts[item.appId] ?: 0,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun StoreTxBar(state: StoreTxState, controller: StoreController) {
    if (state.kind == StoreTxState.Kind.NONE && state.phase == "Idle") return
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(StoreCardFill)
            .padding(16.dp),
    ) {
        val title = when (state.kind) {
            StoreTxState.Kind.INSTALL -> "安装 ${state.item?.name ?: "应用"}"
            StoreTxState.Kind.REMOVE -> "卸载 ${state.item?.name ?: "应用"}"
            StoreTxState.Kind.SYSUPGRADE -> "系统更新"
            StoreTxState.Kind.NONE -> "任务"
        }
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (state.message.isNotBlank()) {
            Text(state.message, fontSize = 14.sp, color = StoreCaption)
        }
        state.error?.let { Text(it, fontSize = 14.sp, color = Color(0xFF8B1A1A)) }
        if (state.awaitingConfirm) {
            state.plan?.let { plan ->
                Spacer(Modifier.height(8.dp))
                if (plan.upgrades.isNotEmpty()) {
                    Text(
                        "还需更新 ${plan.upgrades.size} 个软件包，完整升级链会一并执行。",
                        fontSize = 14.sp,
                        color = StoreCaption,
                    )
                }
                var showPlan by rememberSaveable(plan.tx) { mutableStateOf(false) }
                Button(onClick = { showPlan = !showPlan }) {
                    Text(if (showPlan) "收起计划清单" else "查看完整计划")
                }
                if (showPlan) {
                    if (plan.adds.isEmpty() && plan.upgrades.isEmpty() && plan.removes.isEmpty()) {
                        Text("没有需要更改的软件包", fontSize = 14.sp, color = StoreCaption)
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 220.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            for ((action, packages) in listOf("新增" to plan.adds,
                                "升级" to plan.upgrades, "删除" to plan.removes)) {
                                if (packages.isEmpty()) continue
                                item(key = "header:$action") {
                                    Text("$action · ${packages.size}", fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold)
                                }
                                items(count = packages.size, key = { "$action:$it:${packages[it].name}" }) { index ->
                                    val pkg = packages[index]
                                    Text("${pkg.name} ${pkg.version}", fontSize = 14.sp,
                                        modifier = Modifier.padding(vertical = 3.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row {
                Button(onClick = { controller.confirmPlan() }) { Text("确认") }
                Spacer(Modifier.width(12.dp))
                Button(onClick = { controller.cancelOrDismiss() }) { Text("取消") }
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Row {
                if (state.phase == "RecoveryRequired") {
                    Button(onClick = { controller.checkTransaction() }, enabled = !state.checkingRecovery) {
                        Text(if (state.checkingRecovery) "正在检查…" else "检查事务状态")
                    }
                }
                if (state.canCancel) {
                    Button(onClick = { controller.cancelOrDismiss() }) { Text("取消") }
                    Spacer(Modifier.width(12.dp))
                }
                if (state.phase in StoreTxState.TERMINAL_PHASES) {
                    if (state.reindexFailed) {
                        Button(onClick = { controller.retryReindex() }) { Text("重试更新列表") }
                        Spacer(Modifier.width(12.dp))
                    }
                    Button(onClick = { controller.dismiss() }) { Text("关闭") }
                }
            }
        }
    }
}
