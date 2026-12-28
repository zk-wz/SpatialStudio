package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import com.zkwz.spatialstudio.content.statusText
import android.graphics.Bitmap
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.AppCenterOnboarding
import com.zkwz.spatialstudio.windowhost.AppCenterLessonStep
import com.zkwz.spatialstudio.windowhost.appCenterLessonTarget
import com.zkwz.spatialstudio.windowhost.workspaceCardFeedback
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.zkwz.spatialstudio.windowhost.LessonScrollDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowRecord
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.SearchField
import com.pico.spatial.ui.design.SearchFieldDefaults
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.workspaceControlFeedback
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster
import com.zkwz.spatialstudio.content.ManagementButton
import com.zkwz.spatialstudio.content.ManagementBody
import com.zkwz.spatialstudio.content.ManagementTypography
import com.zkwz.spatialstudio.content.managementScrollbar
import com.zkwz.spatialstudio.content.ManagementButtonTone
import com.zkwz.spatialstudio.content.ManagementCaption
import com.zkwz.spatialstudio.content.managementContentFill
import com.zkwz.spatialstudio.content.managementTitleStyle
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.pico.spatial.ui.foundation.hover.spring
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState as LocalSnackbarHostState
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration as SnackbarDuration
import com.zkwz.spatialstudio.catalog.StoreAction
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.ceil

val StoreNavWidth = 144.dp
private val CardShape = RoundedCornerShape(16.dp)
private val InstalledMarkGreen = Color(0xFF40FF80) // design-style: fixed-figma-color installed-mark
private val UpdateMarkAmber = Color(0xFFFFA000)

@Composable
fun categoryLabel(category: StoreCategory): String = when (category) {
    StoreCategory.ALL -> stringResource(R.string.management_all)
    StoreCategory.OFFICE -> stringResource(R.string.management_office)
    StoreCategory.DEVELOPMENT -> stringResource(R.string.management_development)
    StoreCategory.GRAPHICS -> stringResource(R.string.management_graphics)
    StoreCategory.MEDIA -> stringResource(R.string.management_media)
    StoreCategory.GAMES -> stringResource(R.string.management_games)
    StoreCategory.TOOLS -> stringResource(R.string.management_tools)
    StoreCategory.SOCIAL -> stringResource(R.string.management_social)
    StoreCategory.OTHER -> stringResource(R.string.management_other_apps)
}

@Composable
fun actionLabel(item: StoreItemSnapshot): String = when {
    !item.openFromCenter && item.installed -> stringResource(R.string.management_open)
    item.disabledReason != null -> when (item.disabledReason) {
        "incompatible" -> stringResource(R.string.management_incompatible)
        "xwayland-required" -> stringResource(R.string.management_needs_xwayland)
        "unsupported" -> stringResource(R.string.management_unsupported)
        else -> stringResource(R.string.management_unavailable)
    }
    item.action == StoreAction.OPEN -> stringResource(R.string.management_open)
    item.action == StoreAction.INSTALL -> stringResource(R.string.management_install)
    else -> stringResource(R.string.management_unavailable)
}

@Composable
fun StoreSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val palette=workspaceComponentColors()
    val colors=if(workspaceUsesRaster())SearchFieldDefaults.searchFieldColors(textColor=palette.labelPrimary,backgroundColor=palette.fillTertiary,
        focusedColor=palette.fillSecondary,placeholderColor=palette.labelQuaternary)else SearchFieldDefaults.searchFieldColors()
    SearchField(
        value = value,
        onValueChange = onValueChange,
        onSearch = onValueChange,
        modifier = modifier.fillMaxWidth().workspaceControlFeedback(),
        colors = colors,
        placeholder = { Text(placeholder, fontSize = 16.sp,
            color = if (workspaceUsesRaster()) ManagementCaption else palette.labelQuaternary,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) },
    )
}

@Composable
internal fun NavigationWindowIcon(graph: AppGraph, record: WindowRecord?, requestFrame: () -> Unit) {
    if(record?.contentSource==WindowContentSource.HOST_ONBOARDING_DEMO) {
        val icon=when(record.onboardingDemoKind) {
            com.zkwz.spatialstudio.windowhost.OnboardingDemoKind.PRACTICE_ONE -> R.drawable.store_spatialstudio_files
            com.zkwz.spatialstudio.windowhost.OnboardingDemoKind.PRACTICE_TWO -> R.drawable.store_category_office
            com.zkwz.spatialstudio.windowhost.OnboardingDemoKind.PRACTICE_THREE -> R.drawable.store_spatialstudio_player
            else -> R.drawable.store_adwaita_text_generic
        }
        Image(painterResource(icon),contentDescription=record.title,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Fit)
        return
    }
    val catalog by graph.catalog.store.collectAsStateWithLifecycle()
    val id = when (record?.contentSource) {
        WindowContentSource.HOST_FILES -> "spatialstudio-files"
        WindowContentSource.HOST_MEDIA -> "spatialstudio-player"
        WindowContentSource.HOST_TRANSLATION -> "spatialstudio-translation"
        else -> record?.appId?.removeSuffix(".desktop")
    }
    val item = remember(catalog, id) {
        id?.let {
            val entries = (catalog.installed + catalog.discover).distinctBy { it.desktopId }
            entries.firstOrNull { it.desktopId == "$id.desktop" }
                ?: entries.singleOrNull { it.appId == id }
        }
    }
    if (item != null) {
        StoreAppIcon(item, graph.storeController, sizeDp = 32, requestFrame = requestFrame)
    } else {
        val icon = when {
            record == null -> R.drawable.store_generic
            record.contentSource == WindowContentSource.HOST_APP_CENTER -> R.drawable.ic_tab_apps
            record.contentSource == WindowContentSource.HOST_SETTINGS -> com.zkwz.spatialstudio.windowhost.R.drawable.ic_navigation_settings
            record.contentSource == WindowContentSource.HOST_MODEL_PLACEMENT -> com.zkwz.spatialstudio.windowhost.R.drawable.ic_navigation_environment
            else -> id?.let { bundledStoreIcon("$it.desktop") } ?: R.drawable.store_generic
        }
        LaunchedEffect(icon, requestFrame) { requestFrame() }
        Image(painterResource(icon), contentDescription = null, modifier = Modifier.size(26.dp))
    }
}

@Composable
internal fun TrayAppIcon(graph: AppGraph, app: com.zkwz.spatialstudio.runtime.api.GuestTrayItem, requestFrame: (() -> Unit)? = null) {
    val catalog by graph.catalog.store.collectAsStateWithLifecycle()
    val item = remember(catalog, app) {
        val id = app.identifier.removeSuffix(".desktop")
        catalog.installed.singleOrNull { it.appId == id || it.desktopId == "$id.desktop" }
            ?: catalog.installed.singleOrNull { it.name.equals(app.name, ignoreCase = true) }
    }
    if (item != null) StoreAppIcon(item, graph.storeController, sizeDp = 32, requestFrame = requestFrame)
    else Image(painterResource(R.drawable.store_generic), contentDescription = null, modifier = Modifier.size(26.dp))
}

private fun StoreItemSnapshot.bundledIcon() =
    if (source == com.zkwz.spatialstudio.catalog.StoreSource.LOCAL) null else bundledStoreIcon(desktopId)

internal fun StoreController.storeBitmap(
    resources: android.content.res.Resources,
    item: StoreItemSnapshot,
    targetPx: Int,
    bundled: Int? = item.bundledIcon(),
): Bitmap? {
    item.iconPngBase64?.let { iconDecoder.decodeDirectory(it, targetPx) }?.let { return it }
    if (bundled != null) return iconDecoder.decodeResource(resources, bundled, targetPx)
    val file = resolveIconFile(item) ?: return null
    return iconDecoder.decodeFile(file, iconCacheKey(item, file), targetPx.coerceAtMost(StoreIconDecoder.MAX_DECODE_PX))
}

@Composable
fun StoreAppIcon(
    item: StoreItemSnapshot,
    controller: StoreController,
    sizeDp: Int = 64,
    requestFrame: (() -> Unit)? = null,
) {
    val bundled = item.bundledIcon()
    val decoder = controller.iconDecoder
    val resources = LocalContext.current.resources
    val targetPx = StoreIconDecoder.displaySizeBucket(with(LocalDensity.current) { sizeDp.dp.roundToPx() })
    val cached = remember(bundled, targetPx, decoder) { bundled?.let { decoder.cachedResource(it, targetPx) } }
    val bitmap = cached ?: key(bundled, item.id, item.iconPngBase64, item.generation.takeIf { bundled == null }, targetPx, resources, decoder) {
        val decoded by produceState<Bitmap?>(initialValue = null) {
            value = withContext(decoder.dispatcher) {
                controller.storeBitmap(resources, item, targetPx, bundled)
            }
        }
        decoded
    }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
    if (requestFrame != null) LaunchedEffect(image, requestFrame) { requestFrame() }
    else if (workspaceUsesRaster()) ModelPresentationFrame(image)
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize().then(if (bundled != null) Modifier.padding(4.dp) else Modifier),
                contentScale = ContentScale.Fit,
            )
        } else {
            Image(painterResource(R.drawable.store_generic), contentDescription = item.name,
                modifier = Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit)
        }
    }
}

/** Shared launch cards use exactly the catalog surface and pointer feedback, without a synthetic store item. */
@Composable
internal fun Modifier.managementCatalogCard(enabled: Boolean = true, onClick: () -> Unit): Modifier {
    val raster = workspaceUsesRaster()
    val hover = if (raster) Modifier else Modifier.spatialHoverEffect { context ->
        animation(spring(dampingRatio = 0.65f, stiffness = 400f)) {
            scale(if (context.isActive) 1.015f else 1f)
            offset(x = 0.dp, y = if (context.isActive) (-2).dp else 0.dp)
        }
    }
    val feedback = if (raster) {
        val interaction = remember { MutableInteractionSource() }
        Modifier.workspaceCardFeedback(interaction, scaleContent = false)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
    } else Modifier.clickable(enabled = enabled, onClick = onClick)
    return clip(CardShape).background(managementContentFill()).then(hover).then(feedback).padding(16.dp)
}

internal val StoreItemSnapshot.availableUpdate: String?
    get() = updateVersion?.takeUnless { packageNames.any(StoreController.PROTECTED_PACKAGES::contains) }

@Composable
internal fun StoreAppCard(
    item: StoreItemSnapshot,
    controller: StoreController,
    onOpenDetail: () -> Unit,
    runningCount: Int = 0,
    starting: Boolean = false,
    modifier: Modifier = Modifier,
    onboarding: AppCenterOnboarding?=null,
) {
    val fileTarget=item.desktopId=="spatialstudio-files.desktop" && item.source==com.zkwz.spatialstudio.catalog.StoreSource.BUILTIN
    val enabled = item.action != StoreAction.NONE && item.disabledReason == null && !starting &&
        (onboarding==null || fileTarget && onboarding.ready && onboarding.step==AppCenterLessonStep.OPEN)
    Column(modifier.managementCatalogCard(enabled = onboarding == null, onClick = onOpenDetail)) {
        Row(verticalAlignment = Alignment.Top) {
            StoreAppIcon(item, controller)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.name, style = managementTitleStyle(ManagementTypography.Subheading), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.summary.isNotBlank()) {
                    ManagementBody(
                        item.summary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (runningCount > 0) {
                    ManagementBody(stringResource(R.string.management_running_count, runningCount))
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StoreCardTag(categoryLabel(item.storeCategory))
                    val version = item.softwareVersion ?: item.version
                    if (!version.isNullOrBlank()) {
                        StoreCardTag(version, modifier = Modifier.weight(1f, fill = false))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.installed) {
                val hasUpdate = item.availableUpdate != null
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(painterResource(if (hasUpdate) R.drawable.ic_store_update else R.drawable.ic_store_installed), contentDescription = null,
                        modifier = Modifier.size(18.dp), tint = if (hasUpdate) UpdateMarkAmber else InstalledMarkGreen)
                    ManagementBody(stringResource(if (hasUpdate) R.string.management_app_update_available else R.string.management_installed))
                }
            }
            Spacer(Modifier.weight(1f))
            if (!item.openFromCenter && !item.installed) {
                ManagementButton(onClick = {}, enabled = false) { Text(stringResource(R.string.management_open)) }
                Spacer(Modifier.width(8.dp))
            }
            ManagementButton(
                onClick = {
                    if(onboarding!=null)onboarding.openFiles(item.name)
                    else when (item.action) {
                        StoreAction.OPEN -> controller.open(item)
                        StoreAction.INSTALL -> controller.requestInstall(item)
                        StoreAction.NONE -> Unit
                    }
                },
                modifier=if(fileTarget)Modifier.appCenterLessonTarget(onboarding,AppCenterLessonStep.OPEN) else Modifier,
                enabled = enabled,
                tone = ManagementButtonTone.PRIMARY,
            ) {
                Text(if (starting) stringResource(R.string.management_starting) else actionLabel(item))
            }
        }
    }
}

@Composable
private fun StoreCardTag(text: String, modifier: Modifier = Modifier) {
    val palette = workspaceComponentColors()
    Text(text,
        modifier = modifier.background(palette.fillSecondary, CircleShape).padding(horizontal = 8.dp, vertical = 3.dp),
        color = palette.labelPrimary, fontSize = 13.sp, lineHeight = 16.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun StoreAppGrid(
    items: List<StoreItemSnapshot>,
    controller: StoreController,
    runningCounts: Map<String, Int> = emptyMap(),
    onOpenDetail: (StoreItemSnapshot) -> Unit,
    gridState: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    onboarding: AppCenterOnboarding?=null,
) {
    if(onboarding!=null) {
        val step=onboarding.step
        val targetIndex=items.indexOfFirst {it.desktopId=="spatialstudio-files.desktop" && it.source==com.zkwz.spatialstudio.catalog.StoreSource.BUILTIN}
        LaunchedEffect(onboarding,step,targetIndex,gridState) {
            if(step!=AppCenterLessonStep.OPEN || targetIndex<0) {
                onboarding.reportScrollDirection(null)
                return@LaunchedEffect
            }
            snapshotFlow {
                val layout=gridState.layoutInfo
                val visible=layout.visibleItemsInfo
                val target=visible.firstOrNull {it.index==targetIndex}
                when {
                    visible.isEmpty() -> null
                    targetIndex<visible.minOf {it.index} -> LessonScrollDirection.UP
                    targetIndex>visible.maxOf {it.index} -> LessonScrollDirection.DOWN
                    target!=null && target.offset.y+target.size.height>layout.viewportEndOffset -> LessonScrollDirection.DOWN
                    else -> null
                }
            }.collect {onboarding.reportScrollDirection(it)}
        }
    }
    val startingApps by controller.startingApps.collectAsStateWithLifecycle()
    ModelPresentationFrame(startingApps)
    ManagementCatalogGrid(gridState) {
        items(items, key = { it.libraryKey }) { item ->
            StoreAppCard(
                item = item,
                controller = controller,
                onOpenDetail = { onOpenDetail(item) },
                runningCount = runningCounts[item.appId] ?: 0,
                starting = item.action == StoreAction.OPEN && item.desktopId in startingApps,
                modifier = Modifier.fillMaxWidth(),
                onboarding = onboarding,
            )
        }
    }
}

@Composable
internal fun ManagementCatalogGrid(
    state: LazyStaggeredGridState = rememberLazyStaggeredGridState(),
    content: LazyStaggeredGridScope.() -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxCardWidth = 360.dp
        val spacing = 16.dp
        val endPadding = 12.dp
        val columns = ceil((maxWidth - endPadding + spacing) / (maxCardWidth + spacing)).toInt().coerceAtLeast(1)
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Fixed(columns),
            state = state,
            modifier = Modifier.fillMaxSize().workspaceScrollMotion(state).managementScrollbar(state, columns),
            contentPadding = PaddingValues(end = endPadding, bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalItemSpacing = spacing,
            content = content,
        )
    }
}

/** Timers affect presentation only; active package and launch work stays Application-owned. */
@Composable
fun StoreSnackbar(state: StoreTxState, feedback: StoreLaunchFeedback?, controller: StoreController) {
    val repairDialog = when (state.phase) {
        "LockRepairConfirmation", "RepairingLock", "LockRepairFailed" -> {
            StoreLockRepairPrompt(state, controller)
            true
        }
        "InstallRepairConfirmation" -> {
            StoreInstallRepairPrompt(state, controller)
            true
        }
        "DownloadRepairConfirmation" -> {
            StoreDownloadRepairPrompt(state, controller)
            true
        }
        else -> false
    }
    val host = LocalSnackbarHostState.current
    LaunchedEffect(feedback?.request, feedback?.running) {
        val dismissAfterMillis = feedback?.dismissAfterMillis
        if (feedback != null && !feedback.running && dismissAfterMillis != null) {
            delay(dismissAfterMillis)
            controller.dismissLaunchFeedback(feedback.request)
        }
    }
    LaunchedEffect(state.requestToken, state.phase) {
        if (state.kind != StoreTxState.Kind.NONE && state.phase in StoreTxState.TERMINAL_PHASES &&
            state.phase != "Failed" && !state.reindexFailed && state.retryAction == StoreRetryAction.NONE) {
            delay(4500)
            if (controller.tx.value.requestToken == state.requestToken && controller.tx.value.phase == state.phase) controller.dismiss()
        }
    }
    val currentState by rememberUpdatedState(state)
    val currentFeedback by rememberUpdatedState(feedback)
    val transactionNotice = state.inFlight || feedback == null &&
        state.kind != StoreTxState.Kind.NONE && state.phase in StoreTxState.TERMINAL_PHASES
    val request = if (transactionNotice) state.requestToken else feedback?.request
    // One visible message belongs to one request. Progress and completion update its slots;
    // only changing the owner/request (or clearing it) cancels the host's show coroutine.
    LaunchedEffect(host, controller, transactionNotice, request, repairDialog) {
        if (repairDialog) {
            host.dismiss()
            return@LaunchedEffect
        }
        if (transactionNotice || feedback != null) host.dismiss()
        when {
            transactionNotice -> host.show(
                message = { Text(transactionTitle(currentState), fontSize = 15.sp) },
                description = {
                    Column {
                        if (currentState.phase == "PostProcessingFailed") Text(stringResource(R.string.management_postprocessing_failed), fontSize = 13.sp)
                        val body = currentState.error ?: currentState.message
                        if (currentState.phase != "PostProcessingFailed" || body != "应用已安装，收尾未完成")
                            Text(statusText(body), fontSize = 13.sp)
                        if (currentState.lockRepairFailure != null) {
                            Text(stringResource(currentState.lockRepairFailure.messageResource()), fontSize = 12.sp)
                        } else {
                            currentState.failureDetail?.takeIf { it != currentState.error }?.let {
                                Text(statusText(it), fontSize = 12.sp)
                            }
                        }
                    }
                },
                leadingIcon = { if (currentState.inFlight && currentState.phase !in setOf("RecoveryRequired", "PostProcessingFailed")) CircularProgressIndicator() },
                trailingActions = {
                    val current = currentState
                    if (current.inFlight) {
                        if (current.phase == "RecoveryRequired") {
                            Button(onClick = { controller.checkTransaction() },
                                enabled = !current.checkingRecovery, size = ButtonDefaults.Small) {
                                Text(if (current.checkingRecovery) stringResource(R.string.management_checking) else stringResource(R.string.management_check_status))
                            }
                        }
                        if (current.canRetryPlanRelease) {
                            Button(onClick = { controller.retryPlanRelease(current.requestToken) },
                                size = ButtonDefaults.Small) { Text(stringResource(R.string.management_capability_retry)) }
                        }
                        if (current.canCancelDownload) {
                            Button(onClick = { controller.cancelDownload(current.requestToken) },
                                size = ButtonDefaults.Small) { Text(stringResource(R.string.management_cancel)) }
                        }
                    }
                    if (current.reindexFailed && current.phase == "Completed") Button(onClick = { controller.retryReindex() },
                        size = ButtonDefaults.Small) { Text(stringResource(R.string.management_retry_refresh)) }
                    if (current.phase == "PostProcessingFailed") Button(onClick = { controller.retryPostprocessing(current.requestToken) },
                        size = ButtonDefaults.Small) { Text(stringResource(R.string.management_retry_postprocessing)) }
                    if (current.phase == "Failed" && current.retryAction != StoreRetryAction.NONE) {
                        Button(onClick = { controller.retryTransaction(current.requestToken) }, size = ButtonDefaults.Small) {
                            Text(stringResource(when (current.retryAction) {
                                StoreRetryAction.RECONNECT -> R.string.management_reconnect
                                StoreRetryAction.REPLAN -> R.string.management_replan
                                StoreRetryAction.REDOWNLOAD -> R.string.management_redownload
                                else -> R.string.management_capability_retry
                            }))
                        }
                    }
                    if (current.phase in setOf("Failed", "PostProcessingFailed") || current.reindexFailed)
                        Button(onClick = { controller.dismissTransaction(current.requestToken) }, size = ButtonDefaults.Small) {
                            Text(stringResource(R.string.management_close))
                        }
                },
                // The existing request-scoped timers above dismiss terminal/launch feedback.
                duration = SnackbarDuration.custom(Long.MAX_VALUE),
            )
            feedback != null -> host.show(
                message = { Text(statusText(currentFeedback?.message.orEmpty()), fontSize = 15.sp) },
                leadingIcon = { if (currentFeedback?.running == true) CircularProgressIndicator() },
                duration = SnackbarDuration.custom(Long.MAX_VALUE),
            )
        }
    }
}

@Composable
private fun transactionTitle(state: StoreTxState): String {
    val itemName = state.item?.let { item -> com.zkwz.spatialstudio.catalog.catalogDisplayText(
        item.desktopId, "name", androidx.compose.ui.platform.LocalConfiguration.current.locales[0].toLanguageTag(), item.name)
    } ?: stringResource(R.string.management_apps)
    return when (state.kind) {
        StoreTxState.Kind.INSTALL -> stringResource(R.string.management_install_app, itemName)
        StoreTxState.Kind.REMOVE -> stringResource(R.string.management_remove_app, itemName)
        StoreTxState.Kind.SYSUPGRADE -> stringResource(R.string.management_system_update)
        StoreTxState.Kind.NONE -> stringResource(R.string.management_task)
    }
}
