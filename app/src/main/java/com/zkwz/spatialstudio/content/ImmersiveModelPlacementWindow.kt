package com.zkwz.spatialstudio.content

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.graphics.BitmapFactory
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.LinearProgressIndicator
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.CircularProgressIndicator
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.TextFieldDefaults
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.EnvironmentOnboarding
import com.zkwz.spatialstudio.windowhost.EnvironmentLessonStep
import com.zkwz.spatialstudio.windowhost.environmentLessonTarget
import com.zkwz.spatialstudio.windowhost.environmentLessonViewport
import com.zkwz.spatialstudio.windowhost.ModelPlacementState
import com.zkwz.spatialstudio.windowhost.PlacementModel
import com.zkwz.spatialstudio.windowhost.PlacementFileFormat
import com.zkwz.spatialstudio.windowhost.FileBrowserRequest
import com.zkwz.spatialstudio.windowhost.FileManagerPanel
import com.zkwz.spatialstudio.windowhost.FileManagerSubwindow
import com.zkwz.spatialstudio.windowhost.LocalWorkspaceSnackbarHostState
import com.zkwz.spatialstudio.windowhost.WorkspaceSnackbarDuration
import com.zkwz.spatialstudio.windowhost.androidFileRepository
import com.zkwz.spatialstudio.R as AppR
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.PassthroughRegionControlState
import com.zkwz.spatialstudio.windowhost.PassthroughRegionStatus
import com.zkwz.spatialstudio.windowhost.R
import com.zkwz.spatialstudio.windowhost.WorkspaceAlertDialog
import com.zkwz.spatialstudio.windowhost.WorkspaceEnvironmentSource
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoKind
import com.zkwz.spatialstudio.windowhost.nextModelWorldName
import com.zkwz.spatialstudio.windowhost.workspaceEnvironmentThumbnail
import com.zkwz.spatialstudio.windowhost.workspaceCardFeedback
import com.zkwz.spatialstudio.windowhost.workspaceComponentColors
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion
import com.zkwz.spatialstudio.windowhost.workspaceUsesRaster

internal data class EnvironmentCard(
    val title: String,
    @DrawableRes val preview: Int? = null,
    val selected: Boolean = false,
    val deletion: Boolean = false,
    val enabled: Boolean = true,
    val onClick: (() -> Unit)? = null,
    @DrawableRes val actionIcon: Int? = null,
    val actionText: String? = null,
    val nonDeletable: Boolean = false,
    val previewFile: File? = null,
    val previewLabel: String? = null,
    val regionOutline: List<Pair<Float, Float>>? = null,
    val loading: Boolean = false,
    val dangerAction: Boolean = false,
    val lessonTarget: EnvironmentLessonStep? = null,
)

@Composable
internal fun ImmersiveModelPlacementWindow(
    graph: AppGraph, id: WindowId, state: ModelPlacementState, environments: WorkspaceEnvironmentSource,
    placePracticeCuboid: () -> Unit, placeImported: (PlacementModel.Imported) -> Unit,
    importModel: (File, PlacementFileFormat) -> Unit, deleteModel: (PlacementModel.Imported) -> Unit, clearWorld: () -> Unit, saveWorld: (String) -> Unit, importWorld: (String) -> Unit,
    toggleWorldDeleteMode: () -> Unit, deleteWorld: (String) -> Unit,
    passthroughState: PassthroughRegionControlState, togglePassthrough: () -> Unit,
    identifyPassthrough: (Long) -> Unit, deletePassthrough: (Long) -> Unit,
    onboarding: EnvironmentOnboarding? = null,
) {
    ImmersiveManagementWindow(graph, id, R.string.full_navigation_library, showHeading = false) {
        val scroll = rememberScrollState()
        val environment by environments.state.collectAsStateWithLifecycle()
        val chinese = LocalConfiguration.current.locales[0].language == "zh"
        var sceneDeleteMode by remember { mutableStateOf(false) }
        var objectDeleteMode by remember { mutableStateOf(false) }
        var modelBrowse by remember { mutableStateOf(false) }
        var modelDirectory by remember { mutableStateOf("/mnt/shared") }
        val context = LocalContext.current
        val repository = remember(context) { androidFileRepository(context) }
        val snackbar = LocalWorkspaceSnackbarHostState.current
        val scope = rememberCoroutineScope()
        val modelHint = stringResource(R.string.model_import_hint)
        var draftName by remember { mutableStateOf<TextFieldValue?>(null) }
        var photoPage by remember { mutableStateOf<WorkspacePhotoKind?>(null) }
        var photoQuality by remember { mutableStateOf(PhotoQualityPreset.FINE.longEdge) }
        val lessonStep=onboarding?.step
        fun allow(step:EnvironmentLessonStep)=onboarding==null || onboarding.ready && lessonStep==step
        val visibleRegions=if(onboarding==null)passthroughState else passthroughState.copy(
            entries=passthroughState.entries.filter {onboarding.ownsRegion(it.id)},
            selectedId=passthroughState.selectedId?.takeIf(onboarding::ownsRegion))
        val prefix = stringResource(R.string.model_world_prefix)
        val available = state.worldOperation == null
        ModelPresentationFrame(environment, sceneDeleteMode, objectDeleteMode, state, passthroughState, photoPage, photoQuality, modelBrowse, modelDirectory, lessonStep, onboarding?.ready)

        val backgrounds = buildList {
            add(EnvironmentCard(stringResource(R.string.model_environment_passthrough),
                workspaceEnvironmentThumbnail(null), selected = environment.passthroughCurrent,lessonTarget=EnvironmentLessonStep.DEFAULT,
                enabled = onboarding!=null || environment.canSelect(null) && !sceneDeleteMode, nonDeletable = sceneDeleteMode, onClick = if(onboarding==null)environments::clearSelection else null))
            for (choice in environment.choices.filter { onboarding==null || it.photoDirectory==null }) {
                add(EnvironmentCard(if (chinese) choice.nameZh else choice.nameEn,
                    workspaceEnvironmentThumbnail(choice.id).takeIf { choice.photoDirectory == null }, selected = choice.id == environment.activeId,
                    enabled = if(onboarding!=null)true else if (sceneDeleteMode) choice.photoDirectory != null else environment.canSelect(choice.id),
                    nonDeletable = sceneDeleteMode && choice.photoDirectory == null, deletion = sceneDeleteMode && choice.photoDirectory != null,
                    previewFile = choice.photoDirectory?.let { File(it, "thumb.jpg") },
                    onClick = if(onboarding==null)({ if (sceneDeleteMode) environments.deletePhoto(choice.id) else environments.select(choice.id) }) else null))
            }
            environment.pendingPhoto?.takeIf {onboarding==null}?.let { pending ->
                val label = when {
                    environment.stage == "Downloading" -> R.string.photo_sample_pending
                    pending.kind == WorkspacePhotoKind.PANORAMA -> R.string.panorama_environment_pending
                    else -> R.string.photo_environment_pending
                }
                add(EnvironmentCard(stringResource(label), previewFile = pending.preview,
                    loading = true, onClick = environments::cancel))
            }
            add(EnvironmentCard(stringResource(R.string.environment_add_panorama),
                actionText = "180°", enabled = !sceneDeleteMode,
                lessonTarget=EnvironmentLessonStep.PANORAMA_ENTRY, onClick = if(onboarding==null)({ photoPage=WorkspacePhotoKind.PANORAMA }) else null))
            add(EnvironmentCard(stringResource(R.string.environment_generate_panorama), actionText = "2D",
                enabled = !sceneDeleteMode,lessonTarget=EnvironmentLessonStep.PHOTO_ENTRY,
                onClick = if(onboarding==null)({ photoPage=WorkspacePhotoKind.PHOTO }) else null))
            if (onboarding==null && environment.pendingId != null && environment.pendingPhoto == null) add(EnvironmentCard(stringResource(R.string.model_environment_cancel_loading),
                actionIcon = R.drawable.ic_workspace_close, onClick = environments::cancel))
            add(deleteModeCard(R.string.environment_delete_scene, sceneDeleteMode,enabled=onboarding==null) {
                sceneDeleteMode = !sceneDeleteMode
            })
        }
        val savedDeleteMode=onboarding==null && state.worldDeleteMode
        val saved = state.worlds.takeIf {onboarding==null}.orEmpty().map { world ->
            EnvironmentCard(world.name, workspaceEnvironmentThumbnail(world.environmentId).takeIf { world.environmentId !in environment.photoDirectories },
                previewFile = environment.photoDirectories[world.environmentId]?.let { File(it, "thumb.jpg") },
                deletion = savedDeleteMode, enabled = available && onboarding==null,
                onClick = { if (state.worldDeleteMode) deleteWorld(world.id) else importWorld(world.id) })
        } + EnvironmentCard(stringResource(R.string.model_world_save), actionIcon = R.drawable.ic_environment_plus, enabled = available || onboarding!=null, lessonTarget=EnvironmentLessonStep.SAVE, onClick = if(onboarding==null)({
            val name = nextModelWorldName(prefix, state.worlds.map { it.name })
            draftName = TextFieldValue(name, TextRange(0, name.length))
        }) else null) + deleteModeCard(R.string.model_world_delete, savedDeleteMode, available && onboarding==null, R.drawable.ic_model_delete, toggleWorldDeleteMode) +
            (if (onboarding == null) listOf(EnvironmentCard(stringResource(R.string.model_world_clear),
                actionIcon = R.drawable.ic_environment_minus, enabled = available, onClick = clearWorld)) else emptyList())

        ManagementPageTransition(photoPage, label = "environment-photo-page") { inPhotos ->
            if (inPhotos != null) {
                PhotoImageLibraryPage(environments, environment, inPhotos, photoQuality, { photoQuality = it }, onBack = { photoPage = null })
            } else Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ManagementPageHeading(stringResource(R.string.full_navigation_library))
                if (environment.pendingPhoto != null && environment.stage == "Downloading") {
                    val fraction = environment.downloadFraction ?: 0f
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ManagementBody(stringResource(R.string.photo_sample_downloading, (fraction * 100).toInt()))
                        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().environmentLessonViewport(onboarding)) {
                Column(Modifier.fillMaxSize().workspaceScrollMotion(scroll).verticalScroll(scroll),
                    verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ManagementSectionHeading(stringResource(R.string.model_world_title))
                    EnvironmentCardGrid(saved,onboarding)
                    ManagementSectionHeading(stringResource(R.string.environment_scene_selection))
                    if (environment.pendingPhoto == null) environment.downloadFraction?.let {download ->
                        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                            ManagementBody(stringResource(R.string.system_scene_downloading,(download*100).toInt()))
                            LinearProgressIndicator(progress={download},modifier=Modifier.fillMaxWidth())
                        }
                    }
                    if(environment.error=="network")ManagementBody(stringResource(R.string.model_environment_network_error))
                    EnvironmentCardGrid(backgrounds,onboarding)

                    if (onboarding == null) {
                        ManagementSectionHeading(stringResource(R.string.environment_scene_objects))
                        EnvironmentCardGrid(buildList {
                            for (prop in propShortcuts) {
                                add(EnvironmentCard(stringResource(prop.title), preview = prop.preview,
                                    enabled = !objectDeleteMode, nonDeletable = objectDeleteMode,
                                    onClick = { graph.windowHost.workspace.placeProp(prop.kind) }))
                            }
                            for (model in state.importedModels) {
                                add(EnvironmentCard(model.title, previewLabel = model.format.name, deletion = objectDeleteMode,
                                    onClick = { if (objectDeleteMode) deleteModel(model) else placeImported(model) }))
                            }
                            add(EnvironmentCard(stringResource(R.string.environment_add_object), actionIcon = R.drawable.ic_environment_plus,
                                enabled = !objectDeleteMode, onClick = {
                                    scope.launch { snackbar.show(modelHint, duration = WorkspaceSnackbarDuration.custom(7000)) }
                                    modelBrowse = true
                                }))
                            add(deleteModeCard(R.string.environment_delete_object, objectDeleteMode) { objectDeleteMode = !objectDeleteMode })
                        })
                        ManagementSectionHeading(stringResource(AppR.string.desk_widgets_heading))
                        EnvironmentCardGrid(widgetShortcuts.map { widget ->
                            EnvironmentCard(stringResource(widget.title), preview = widget.preview,
                                onClick = { graph.windowHost.workspace.placeWidget(widget.kind) })
                        })
                    } else if (lessonStep == EnvironmentLessonStep.OBJECT_PLACE) {
                        EnvironmentCardGrid(listOf(EnvironmentCard(stringResource(R.string.full_onboarding_practice_cuboid),
                            R.drawable.model_preview_cuboid, enabled = allow(lessonStep) && !state.loading,
                            lessonTarget = lessonStep, onClick = placePracticeCuboid)), onboarding)
                    }

                    ManagementSectionHeading(stringResource(R.string.environment_passthrough_regions))
                    EnvironmentCardGrid(buildList {
                        add(EnvironmentCard(stringResource(passthroughState.actionLabel),
                            enabled=allow(EnvironmentLessonStep.DRAW_ENTRY),lessonTarget=EnvironmentLessonStep.DRAW_ENTRY,
                            onClick = togglePassthrough, actionIcon = if (passthroughState.drawing) R.drawable.ic_workspace_close else R.drawable.ic_environment_region_draw,
                            selected = passthroughState.drawing))
                        addAll(passthroughRegionCards(visibleRegions,
                            stringResource(R.string.model_environment_passthrough_title),
                            stringResource(R.string.environment_delete_passthrough), identifyPassthrough, deletePassthrough,onboarding))
                    },onboarding)
                    PassthroughRegionStatus(passthroughState)

                    draftName?.let { name ->
                        SaveModelWorldDialog(name, onChange = { draftName = it },
                            onDismiss = { draftName = null }, onSave = {
                                val savedName = name.text.ifBlank { nextModelWorldName(prefix, state.worlds.map { it.name }) }
                                draftName = null
                                saveWorld(savedName)
                            })
                    }
                }
                }
            }
        }
        FileManagerSubwindow(visible = modelBrowse, onDismiss = { modelBrowse = false }, size = DpSize(460.dp, 480.dp)) {
            FileManagerPanel(repository, FileBrowserRequest(stringResource(R.string.model_import_choose), extensions = PlacementFileFormat.extensions),
                directory = modelDirectory, navigate = { modelDirectory = it }, choose = { entry ->
                    val file = repository.resolve(entry.path)
                    val format = PlacementFileFormat.fromName(file.name)
                    if (format != null) {
                        modelBrowse = false
                        importModel(file, format)
                    } else scope.launch { snackbar.show(modelHint, duration = WorkspaceSnackbarDuration.custom(7000)) }
                }, close = { modelBrowse = false })
        }
    }
}

@Composable
internal fun deleteModeCard(label: Int, active: Boolean, enabled: Boolean = true,
    @DrawableRes inactiveIcon: Int = R.drawable.ic_model_delete, onClick: () -> Unit) =
    EnvironmentCard(stringResource(if (active) R.string.model_world_delete_done else label),
        selected = active, enabled = enabled, onClick = onClick,
        actionIcon = if (active) R.drawable.ic_environment_done else inactiveIcon)

/** Selection controls the final action's target, never the order of the region cards. */
internal fun passthroughRegionCards(state: PassthroughRegionControlState, regionTitle: String, deleteTitle: String,
    identify: (Long) -> Unit, delete: (Long) -> Unit,onboarding:EnvironmentOnboarding?=null): List<EnvironmentCard> = buildList {
    for (entry in state.entries) {
        add(EnvironmentCard(regionTitle, selected = state.selectedId == entry.id, regionOutline = entry.outline,
            enabled=onboarding==null || onboarding.ready && onboarding.step==EnvironmentLessonStep.REGION_SELECT && onboarding.ownsRegion(entry.id),
            lessonTarget=EnvironmentLessonStep.REGION_SELECT.takeIf {onboarding?.ownsRegion(entry.id)==true},
            onClick = { identify(entry.id) }))
    }
    state.selectedId?.let { id ->
        add(EnvironmentCard(deleteTitle, actionIcon = R.drawable.ic_model_delete, dangerAction = true,
            enabled=onboarding==null || onboarding.ready && onboarding.step==EnvironmentLessonStep.REGION_DELETE && onboarding.ownsRegion(id),
            lessonTarget=EnvironmentLessonStep.REGION_DELETE.takeIf {onboarding?.ownsRegion(id)==true},
            onClick = { delete(id) }))
    }
}

/** Every section uses the same adaptive grid and 16:9 preview geometry. */
@Composable
internal fun EnvironmentCardGrid(cards: List<EnvironmentCard>,onboarding:EnvironmentOnboarding?=null) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = (maxWidth / 174.dp).toInt().coerceIn(2, 4)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for (row in cards.chunked(columns)) {
                Row(Modifier.fillMaxWidth().then(if(row.any {it.lessonTarget==EnvironmentLessonStep.DEFAULT})
                    Modifier.environmentLessonTarget(onboarding,EnvironmentLessonStep.DEFAULT) else Modifier),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (card in row) EnvironmentCardTile(card, Modifier.weight(1f),onboarding)
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun EnvironmentCardTile(card: EnvironmentCard, modifier: Modifier = Modifier,onboarding:EnvironmentOnboarding?=null) {
    val shape = RoundedCornerShape(12.dp)
    val click = card.onClick
    val interactions = remember { MutableInteractionSource() }
    val interactive = if (click != null) Modifier.clickable(interactionSource = interactions,
        indication = null, enabled = card.enabled, role = Role.Button, onClick = click) else Modifier
    Column(modifier.then(interactive).padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).then(if(card.lessonTarget!=null && card.lessonTarget!=EnvironmentLessonStep.DEFAULT)Modifier.environmentLessonTarget(onboarding,card.lessonTarget)else Modifier).workspaceCardFeedback(interactions).clip(shape)) {
            val preview = card.preview
            val photo by produceState<ImageBitmap?>(null, card.previewFile) {
                value = card.previewFile?.let { file -> withContext(Dispatchers.IO) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    val sample = Integer.highestOneBit((maxOf(bounds.outWidth, bounds.outHeight) / 320).coerceAtLeast(1))
                    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                } }
            }
            ModelPresentationFrame(photo)
            if (card.dangerAction && card.actionIcon != null) {
                Box(Modifier.fillMaxSize().background(ManagementDangerSurface), contentAlignment = Alignment.Center) {
                    Icon(painterResource(card.actionIcon), contentDescription = card.title,
                        modifier = Modifier.size(36.dp), tint = ManagementDangerInk)
                }
            } else if (card.actionIcon != null || card.actionText != null) {
                val ink = if (card.selected) ManagementInk else ManagementCaption
                val color = if (!card.enabled) ink.copy(alpha = .45f) else ink
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 1.5.dp.toPx()
                    drawRoundRect(color, topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius(12.dp.toPx()),
                        style = Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
                }
                if (card.actionText != null) {
                    Text(card.actionText, modifier = Modifier.align(Alignment.Center),
                        style = ManagementTypography.PageHeading.copy(color = color))
                } else if (card.actionIcon != null) {
                    Icon(painterResource(card.actionIcon), contentDescription = null,
                        modifier = Modifier.align(Alignment.Center).size(36.dp), tint = color)
                }
            } else {
                val outline = card.regionOutline
                if (outline != null) {
                    PassthroughRegionPreview(outline, card.selected)
                } else if (photo != null) Image(photo!!, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else if (preview != null) Image(painterResource(preview), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else if (card.previewLabel != null) {
                    Box(Modifier.fillMaxSize().background(ManagementSurface), contentAlignment = Alignment.Center) {
                        Text(card.previewLabel, style = ManagementTypography.PageHeading.copy(color = ManagementCaption))
                    }
                }
                if (card.selected && !card.nonDeletable) {
                    Text(stringResource(if (card.regionOutline != null) R.string.environment_passthrough_selected else R.string.model_environment_current),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                            .clip(RoundedCornerShape(8.dp)).background(ManagementSelected).padding(horizontal = 8.dp, vertical = 2.dp),
                        style = ManagementTypography.Body.copy(color = ManagementInk))
                }
                if (card.loading) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .52f)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp)
                    }
                } else if (card.nonDeletable) {
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .52f)),
                        contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.environment_cannot_delete),
                            style = ManagementTypography.Body.copy(color = Color.White), textAlign = TextAlign.Center)
                    }
                } else if (card.deletion) {
                    Canvas(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .52f))) {
                        val arm = 13.dp.toPx()
                        drawLine(Color.White, center - Offset(arm, arm), center + Offset(arm, arm), 3.dp.toPx(), StrokeCap.Round)
                        drawLine(Color.White, center + Offset(arm, -arm), center + Offset(-arm, arm), 3.dp.toPx(), StrokeCap.Round)
                    }
                }
            }
        }
        if (!card.dangerAction) Text(card.title, style = ManagementTypography.Body.copy(color = ManagementInk),
            textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** The preview uses the real aperture silhouette, in its own aspect ratio, not a stock scene image. */
@Composable
private fun PassthroughRegionPreview(outline: List<Pair<Float, Float>>, selected: Boolean) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(ManagementSurface)
        val width = outline.maxOf { kotlin.math.abs(it.first) }
        val height = outline.maxOf { kotlin.math.abs(it.second) }
        val scale = minOf(size.width * .36f / width, size.height * .34f / height)
        val path = androidx.compose.ui.graphics.Path().apply {
            outline.forEachIndexed { index, (x, y) ->
                if (index == 0) moveTo(center.x + x * scale, center.y - y * scale)
                else lineTo(center.x + x * scale, center.y - y * scale)
            }
            close()
        }
        drawPath(path, ManagementSelected)
        // A light checker pattern represents the see-through opening without pretending to show camera pixels.
        clipPath(path) {
            val cell = 10.dp.toPx()
            for (row in 0..(size.height / cell).toInt()) {
                for (column in 0..(size.width / cell).toInt()) {
                    if ((row + column) % 2 == 0) drawRect(ManagementCaption.copy(alpha = .12f),
                        topLeft = Offset(column * cell, row * cell), size = Size(cell, cell))
                }
            }
        }
        drawPath(path, if (selected) ManagementInk else ManagementCaption,
            style = Stroke((if (selected) 2.5 else 1.5).dp.toPx()))
    }
}

@Composable
private fun SaveModelWorldDialog(name: TextFieldValue, onChange: (TextFieldValue) -> Unit,
    onDismiss: () -> Unit, onSave: () -> Unit) {
    val colors = if (workspaceUsesRaster()) {
        val palette = workspaceComponentColors()
        TextFieldDefaults.textFieldColors(textColor = palette.labelPrimary,
            backgroundColor = palette.fillTertiary, focusedColor = palette.fillSecondary,
            placeholderColor = palette.labelQuaternary, errorColor = palette.error)
    } else TextFieldDefaults.textFieldColors()
    WorkspaceAlertDialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            ManagementSubheading(stringResource(R.string.model_world_save))
            ManagementBody(stringResource(R.string.model_world_name))
            TextField(value = name, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
                singleLine = true, clearable = false, textStyle = ManagementTypography.Body, colors = colors)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                ManagementButton(onClick = onDismiss, modifier = Modifier.padding(end = 12.dp)) {
                    ManagementControlText(stringResource(R.string.model_world_cancel))
                }
                ManagementButton(onClick = onSave, tone = ManagementButtonTone.PRIMARY) {
                    ManagementControlText(stringResource(R.string.model_world_confirm))
                }
            }
        }
    }
}
