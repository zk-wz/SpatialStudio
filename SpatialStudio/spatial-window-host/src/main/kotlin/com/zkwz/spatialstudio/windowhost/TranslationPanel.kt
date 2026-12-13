package com.zkwz.spatialstudio.windowhost

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.zkwz.spatialstudio.windowhost.WorkspaceIconButton as IconButton

import android.content.ClipData
import android.content.ClipboardManager
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.design.windows.rememberSpatialPopupPositionProvider
import com.pico.spatial.ui.design.windows.popup.HorizontalPlacement
import com.pico.spatial.ui.design.windows.popup.VerticalPlacement
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.geometry.Rotation3D
import com.pico.spatial.ui.foundation.geometry.RotationAxis3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.window.WindowSizeBehaviors
import com.pico.spatial.ui.foundation.hover.spatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.SpatialHoverEffectGroup
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.zkwz.spatialstudio.translation.*
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

/** User-supplied Pot reference: white canvas, gray rounded cards and compact icon actions. */
internal object TranslationColors {
    val Canvas = Color(0xFFFFFFFF) // design-style: fixed-figma-color Pot reference canvas
    val Card = Color(0xFFEEEEEE) // design-style: fixed-figma-color Pot reference card
    val Header = Color(0xFFDDDDDD) // design-style: fixed-figma-color Pot reference header
}

/** The attached panel uses 80% of the source height; all content metrics use the same compact scale. */
@Composable
internal fun TranslationPanel(model: TranslationViewModel, state: TranslationUiState, shown: TranslationPanelMotion, shortcut: (KeyEvent) -> Boolean, inputController: TranslationInputController, presentation: TranslationPanelLifecycle, detach: (Float) -> Unit, editorWindow: com.zkwz.spatialstudio.runtime.api.WindowId) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = state.heightDp?.dp ?: maxHeight * .8f
        val desiredSizes = remember(model) { TranslationResizeQueue() }
        DisposableEffect(desiredSizes) { onDispose { desiredSizes.close() } }
        Augment(anchor = NormalizedPoint3D(1f, .5f, 0f), alignment = AugmentContentAlignment.CenterLeft,
            rotation3D = Rotation3D(translationFoldDegrees, -RotationAxis3D.Y, NormalizedPoint3D.Left),
            cornerRadius = 0.dp, enableMaterialBackground = false, focusable = shown.targetState,
            windowSizeBehaviors = WindowSizeBehaviors.Adaptive) {
            val density = LocalDensity.current
            val view = LocalView.current
            val root = view.rootView
            var resizePreview by remember(model) { mutableStateOf<TranslationResizePreview?>(null) }
            var emptyContentApplied by remember(model) { mutableStateOf(false) }
            var emptyFrameReady by remember(model) { mutableStateOf(false) }
            var restoringContent by remember(model) { mutableStateOf(false) }
            val panelSize = resizePreview?.target ?: TranslationPanelSize(state.widthDp, height.value)
            val bodyScroll = rememberScrollState()
            val editorSelection = remember(model) { TranslationEditorSelection() }
            val currentState by rememberUpdatedState(state)
            SideEffect { root.setTag(R.id.translation_resize_phase, resizePreview ?:
                if (restoringContent) TranslationResizePreview(panelSize, phase = TranslationResizePhase.RESTORING) else null) }
            DisposableEffect(root) { onDispose { root.setTag(R.id.translation_resize_phase, null) } }
            val attachment = remember(root, presentation) { TranslationPanelAttachment(root, presentation, state.widthDp, density.density) }
            DisposableEffect(attachment) { attachment.start(); onDispose { attachment.retire() } }
            LaunchedEffect(attachment, state.widthDp) { attachment.width(state.widthDp) }
            DisposableEffect(root, presentation) {
                onDispose { presentation.resizing(root, false) }
            }
            val panelWindow = remember(view) { translationDialogWindow(view) }
            DisposableEffect(panelWindow, state.visible) {
                val flag = android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                val initiallyBlocked = panelWindow.attributes.flags and flag != 0
                if (!state.visible) panelWindow.addFlags(flag)
                onDispose { if (!initiallyBlocked) panelWindow.clearFlags(flag) }
            }
            DisposableEffect(root, shown) {
                shown.ready = false
                root.setTag(R.id.translation_panel_motion, shown)
                onDispose { shown.ready = false; if (root.getTag(R.id.translation_panel_motion) === shown) root.setTag(R.id.translation_panel_motion, null) }
            }
            LaunchedEffect(root, shown) { awaitTranslationContentFrame(root); shown.ready = true }
            LaunchedEffect(shown, shown.ready, shown.targetState) {
                if (shown.ready) shown.fraction.animateTo(if (shown.targetState) 1f else 0f,
                    tween(if (shown.targetState) TranslationMotion.ENTER_MS else TranslationMotion.EXIT_MS, easing = FastOutSlowInEasing))
            }
            val interactive by rememberUpdatedState(shown.isIdle && shown.targetState && resizePreview == null && !restoringContent)
            var resizeInput by remember(model, view, density.density) { mutableStateOf<TranslationResizeInput?>(null) }
            DisposableEffect(model, view, density.density) {
                val input = TranslationResizeInput(panelWindow, root, density.density,
                    enabled = { interactive },
                    started = { size ->
                        inputController.blur()
                        emptyFrameReady = false
                        restoringContent = true
                        desiredSizes.begin()
                        presentation.resizing(root, true)
                        resizePreview = TranslationResizePreview(size)
                    },
                    previewed = { size ->
                        if (currentState.visible) {
                            desiredSizes.publish(size)
                        }
                    },
                    cancelled = { origin ->
                        if (currentState.visible) {
                            desiredSizes.publish(origin, finished = true)
                        } else resizePreview = null
                    },
                    resized = { size ->
                        if (currentState.visible) {
                            desiredSizes.publish(size, finished = true)
                        } else resizePreview = null
                    })
                resizeInput = input
                onDispose { resizeInput = null; input.close() }
            }
            LaunchedEffect(state.visible, resizeInput) {
                if (!state.visible) {
                    resizeInput?.cancelGesture()
                    resizePreview = null
                    restoringContent = false
                    presentation.resizing(root, false)
                    desiredSizes.cancel()
                }
            }
            LaunchedEffect(model, root, density.density, resizeInput, state.visible) {
                val input = resizeInput ?: return@LaunchedEffect
                if (!state.visible) return@LaunchedEffect
                desiredSizes.consume { update ->
                    if (!currentState.visible || resizePreview == null) return@consume false
                    val size = update.size
                    var committed = false
                    try {
                        if (!emptyFrameReady) {
                            // Compose disposal precedes this signal; submit an empty frame before
                            // changing dimensions, rather than drawing white over a live UI tree.
                            val prepared = withTimeoutOrNull(3000) {
                                snapshotFlow { emptyContentApplied }.first { it }
                                awaitSidePanelFrame(root, IntSize(root.width, root.height), awaitVisualState = false)
                            } != null
                            if (!prepared) {
                                model.resize(root.width / density.density, root.height / density.density)
                                input.frameFailed()
                                StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "translation_resize_frame_timeout",
                                    fields = mapOf("stage" to "empty"))
                                return@consume false
                            }
                            emptyFrameReady = true
                        }
                        val pixels = with(density) { IntSize(size.width.dp.roundToPx(), size.height.dp.roundToPx()) }
                        // Change only Compose content size. Augment Adaptive measures it and
                        // owns the native geometry; the app never writes Window width/height.
                        resizePreview = resizePreview?.copy(target = size,
                            phase = if (update.finished) TranslationResizePhase.SETTLING else TranslationResizePhase.DRAGGING)
                        if (update.finished) model.resize(size.width, size.height)
                        // Do not submit another geometry while this native-size frame is in flight.
                        committed = withTimeoutOrNull(3000) { awaitSidePanelFrame(root, pixels, awaitVisualState = false) } != null
                        if (committed) {
                            if (update.finished) input.frameCommitted()
                        } else {
                            val actual = TranslationPanelSize(root.width / density.density, root.height / density.density)
                            model.resize(actual.width, actual.height)
                            input.frameFailed()
                            StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "translation_resize_frame_timeout",
                                fields = mapOf("stage" to "content"))
                        }
                    } finally {
                        if (update.finished || !committed) {
                            resizePreview = null
                        }
                    }
                    committed
                }
            }
            val empty = resizePreview != null
            // SideEffect runs after the conditional UI subtree has actually been disposed.
            SideEffect { emptyContentApplied = empty }
            if (empty) {
                // One leaf, one rounded fill: no editor, controls, glyph, hover or pointer tree.
                Spacer(Modifier.size(panelSize.width.dp, panelSize.height.dp).drawBehind {
                    drawRoundRect(TranslationColors.Canvas, cornerRadius = CornerRadius(10.dp.toPx()))
                })
            } else {
                val opacity = remember { Animatable(if (restoringContent) 0f else 1f) }
                LaunchedEffect(opacity) {
                    if (restoringContent) {
                        awaitTranslationContentFrame(root)
                        opacity.animateTo(1f, tween(TranslationMotion.CONTENT_MS))
                        restoringContent = false
                        presentation.resizing(root, false)
                    }
                }
                Box(Modifier.size(panelSize.width.dp, panelSize.height.dp).drawBehind {
                    if (restoringContent) drawRoundRect(TranslationColors.Canvas, cornerRadius = CornerRadius(10.dp.toPx()))
                }.clipToBounds()) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        translationX = -size.width * (1f - shown.fraction.value)
                        alpha = shown.fraction.value * opacity.value
                    }.pointerInput(interactive) {
                        if (!interactive) awaitPointerEventScope {
                            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                        }
                    }) {
                        TranslationPanelBody(model, state, panelSize.height.dp, shortcut,
                            Modifier.fillMaxSize().semantics { testTag = "translation-panel-surface" },
                            detach = detach, inputController = inputController, scroll = bodyScroll,
                            editorSelection = editorSelection, editorWindow=editorWindow)
                    }
                }
            }
        }
    }
}


private fun DrawScope.drawTranslationResizeGlyph() {
    for (n in 1..3) {
        val gap = n * 5.dp.toPx()
        drawLine(FileManagerColors.Secondary, Offset(size.width - gap, size.height - 4.dp.toPx()),
            Offset(size.width - 4.dp.toPx(), size.height - gap), 1.5.dp.toPx())
    }
}

/** Fixed controls in the main panel's top padding: detach left, close right. */
@Composable
private fun TranslationPanelActions(detach: (Float) -> Unit, height: Dp, close: () -> Unit) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().height(32.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        for (isClose in listOf(false, true)) {
            var center by remember(isClose) { mutableStateOf(Offset.Zero) }
            Box(Modifier.requiredSize(24.dp).onGloballyPositioned {
                val position = it.positionInWindow()
                center = Offset(position.x + it.size.width / 2f, position.y + it.size.height / 2f)
            }) {
                IconButton(onClick = { if (isClose) close() else detach(height.value) }, shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.requiredSize(24.dp).semantics {
                        testTag = if (isClose) "translation-close" else "translation-detach"
                        contentDescription = context.getString(if (isClose) R.string.translation_close else R.string.translation_detach)
                    }, size = ButtonDefaults.Small,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = FileManagerColors.Ink)) {
                    if (isClose) Box(Modifier.graphicsLayer { scaleX = .75f; scaleY = .75f }) { PlayerGlyph(PlayerSymbol.CLOSE, FileManagerColors.Ink) }
                    else Icon(painterResource(R.drawable.ic_translation_detach), stringResource(R.string.translation_detach), Modifier.size(16.dp))
                }
                AndroidView(factory = { android.view.View(it).apply {
                    tag = if (isClose) "translation-close-root" else "translation-detach-root"
                    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                } }, modifier = Modifier.size(0.dp), update = { it.setTag(R.id.translation_action_center, floatArrayOf(center.x, center.y)) })
            }
        }
    }
}

fun TranslationAction.translationLabel() = when (this) {
    TranslationAction.SELECTION -> R.string.translation_settings_selection
    TranslationAction.INPUT -> R.string.translation_settings_input
    TranslationAction.OCR -> R.string.translation_settings_ocr
    TranslationAction.SCREENSHOT -> R.string.translation_settings_screenshot
}

@Composable
private fun TranslationShortcutHint(tint: Color) {
    var expanded by remember { mutableStateOf(false) }
    val title = stringResource(R.string.translation_settings_shortcuts)
    Box {
        TranslationIcon(R.drawable.ic_workspace_hint, title, tint = tint,
            modifier = Modifier.semantics { testTag = "translation-shortcuts" }) { expanded = !expanded }
        FileManagerMenu(visible = expanded, onDismissRequest = { expanded = false }, focusable = false, width = 268.dp,
            position = rememberSpatialPopupPositionProvider(horizontalPlacement = HorizontalPlacement.alignEnd(),
                verticalPlacement = VerticalPlacement.below(offset = 4.dp))) {
            val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
            val prefs by provider.translationSettings.collectAsStateWithLifecycle(initialValue = provider.translationPreferences)
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, fontSize = 15.sp)
                for (action in TranslationAction.entries) {
                    val binding = prefs.binding(action)?.let(KeyboardShortcut::parse)
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(action.translationLabel()), Modifier.weight(1f), fontSize = 13.sp)
                        Text(binding?.let(::keyboardShortcutLabel) ?: stringResource(R.string.translation_shortcut_unassigned),
                            Modifier.widthIn(max = 136.dp), fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
internal fun TranslationPanelBody(model: TranslationViewModel, state: TranslationUiState, height: Dp, shortcut: (KeyEvent) -> Boolean,
    modifier: Modifier, reserveResizeSpace: Boolean = true, detach: ((Float) -> Unit)? = null, inputController: TranslationInputController,
    scroll: ScrollState = rememberScrollState(), editorSelection: TranslationEditorSelection = remember { TranslationEditorSelection() }, editorWindow: com.zkwz.spatialstudio.runtime.api.WindowId? = null) {
    val context = LocalContext.current
    val inputKey by rememberUpdatedState(shortcut)
    val provider = context.applicationContext as SpatialWindowHostProvider
    val keyboardMode by provider.linuxKeyboardMode.collectAsState(LinuxKeyboardMode.HIDDEN)
    val inheritedKeyboard = LocalHostKeyboardController.current
    val parentKeyboard = LocalHostEditor.current?.platformSessionOwnedByParent == true
    val sharedOverride by (context.applicationContext as SpatialWindowHostProvider).windowHost.sharedKeyboardInputOverride.collectAsStateWithLifecycle()
    val keyboardTransport=sharedOverride.transport(keyboardMode)
    val ownKeyboard = remember(model) { HostPcKeyboardController(restoreWindow = {}, nonEditingKey = { inputKey(it) }) }
    val keyboard = if(parentKeyboard)null else inheritedKeyboard ?: ownKeyboard
    val speech = remember(model) { TranslationSpeech(context, checkNotNull(provider.translationService)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(keyboardMode, keyboardTransport, inheritedKeyboard, parentKeyboard) {
        if(!parentKeyboard && inheritedKeyboard == null) {ownKeyboard.setMode(keyboardTransport == LinuxKeyboardMode.FULL);ownKeyboard.configureBuiltin(keyboardMode == LinuxKeyboardMode.BUILTIN,(context.applicationContext as SpatialWindowHostProvider).windowHost.sharedKeyboard)}
    }
    LaunchedEffect(state.text, state.source, state.target) { speech.stop() }
    LaunchedEffect(state.visible) { if (!state.visible) speech.stop() }
    DisposableEffect(lifecycle, speech) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) speech.stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); speech.close(); ownKeyboard.close(); ownKeyboard.setMode(false) }
    }
    PicoTheme { CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink,
        LocalHostKeyboardController provides keyboard, LocalHostFullKeyboard provides (!parentKeyboard && keyboardTransport == LinuxKeyboardMode.FULL),
        LocalHostEditorWindow provides (editorWindow?:LocalHostEditorWindow.current)) {
        // design-style: opaque-root — user-specified white canvas; system material is disabled on the container.
        Box(modifier.clip(RoundedCornerShape(10.dp)).background(TranslationColors.Canvas).onPreviewKeyEvent {
            inputKey(it.nativeKeyEvent)
        }) {
            if (detach != null) TranslationPanelActions(detach, height, model::close)
            val controlsHeight = if (detach != null) 32.dp else 0.dp
            val originalDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(originalDensity.density * .8f, originalDensity.fontScale)) {
                Box(Modifier.fillMaxSize().padding(top = controlsHeight / .8f)) {
                    Column(Modifier.fillMaxSize().padding(start = 10.dp, top = 10.dp, end = 10.dp, bottom = if (reserveResizeSpace) 28.dp else 10.dp).workspaceScrollMotion(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val inputHover = remember { SpatialHoverEffectGroup.obtain() }
                        Column(Modifier.fillMaxWidth().semantics { testTag = "translation-input-card" }.clip(RoundedCornerShape(12.dp)).background(TranslationColors.Card)
                            .spatialHoverEffectGroup(inputHover.behavior(SpatialHoverEffectGroup.Behavior.Responder)).spatialHoverEffect().workspaceControlFeedback().padding(8.dp)) {
                            TranslationOptional(state.image?.takeUnless { it.isRecycled }) { preview ->
                                Box(Modifier.fillMaxWidth().height(80.dp)) {
                                    Image(preview.asImageBitmap(), stringResource(R.string.translation_capture), Modifier.fillMaxSize())
                                    val clearImageLabel = stringResource(R.string.translation_clear_image)
                                    IconButton(onClick = model::clearImage, enabled = state.image != null,
                                        modifier = Modifier.align(Alignment.TopEnd).size(24.dp).semantics {
                                            testTag = "translation-clear-image"; contentDescription = clearImageLabel
                                        }, shape = androidx.compose.foundation.shape.CircleShape, size = ButtonDefaults.Small,
                                        colors = ButtonDefaults.buttonColors(containerColor = TranslationColors.Header, contentColor = FileManagerColors.Ink)) {
                                        Box(Modifier.graphicsLayer { scaleX = .7f; scaleY = .7f }) { PlayerGlyph(PlayerSymbol.CLOSE, FileManagerColors.Ink) }
                                    }
                                }
                            }
                            val inputHeight by animateDpAsState(if (height < 288.dp) 64.dp else 100.dp,
                                tween(TranslationMotion.CONTENT_MS), label = "translation-input-height")
                            TranslationInput(state.text, state.inputFocusRequest, { model.state.value.text }, model::edit, inputKey, model::submit, speech, inputController, { model.pasteClipboard { readTranslationClipboard(context) } },
                                Modifier.fillMaxWidth().height(inputHeight)
                                    .spatialHoverEffectGroup(inputHover.behavior(SpatialHoverEffectGroup.Behavior.Trigger)).spatialHoverEffect { alpha(1f) }, editorSelection)
                            TranslationExpand(state.recognizing) { Text(stringResource(R.string.translation_recognizing), Modifier.padding(6.dp), fontSize = 13.sp) }
                            TranslationActions("input", state.text, speech, state.source) { tint ->
                                Spacer(Modifier.weight(1f))
                                TranslationShortcutHint(tint)
                            }
                        }
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TranslationColors.Header), verticalAlignment = Alignment.CenterVertically) {
                            TranslationLanguageButton(state.source, Modifier.weight(1f)) { model.languages(it, state.target) }
                            TranslationIcon(R.drawable.ic_translation_swap, stringResource(R.string.translation_swap)) { model.languages(state.target, state.source) }
                            TranslationLanguageButton(state.target, Modifier.weight(1f), source = false) { model.languages(state.source, it) }
                        }
                        TranslationOptional(state.failure) { Text(stringResource(translationFailureLabel(it)), Modifier.padding(8.dp), color = FileManagerColors.Danger, fontSize = 14.sp) }
                        for (service in TranslationProvider.entries) key(service) {
                            TranslationExpand(service in state.providers) {
                                TranslationCard(service, service in state.expanded, state.results[service], speech, TranslationPolicy.direction(state.text, state.source, state.target).target) { model.toggle(service) }
                            }
                        }
                        TranslationExpand(state.providers.isEmpty()) { Text(stringResource(R.string.translation_no_providers), fontSize = 14.sp) }
                    }
                    // Dedicated white gutter: the interactive mark can no longer cover the cards.
                    Box(Modifier.align(Alignment.CenterEnd).width(10.dp).fillMaxHeight().padding(top = 10.dp, bottom = if (reserveResizeSpace) 28.dp else 10.dp).semantics { testTag = "translation-scroll-gutter" }) {
                        ScrollIndicator(state = scroll, orientation = Orientation.Vertical, modifier = Modifier.fillMaxHeight(),
                            alignment = Alignment.Center, paddingForInteraction = PaddingValues(0.dp),
                            minVisibleSize = Dp.Unspecified, scrollingMarkSize = maxOf(72.dp, height * .3f),
                            colors = ScrollIndicatorDefaults.scrollIndicatorColors(indicatorColor = FileManagerColors.Secondary))
                    }
                }
                HostPcKeyboardAnchor()
                if (reserveResizeSpace) {
                    val resizeLabel = stringResource(R.string.translation_resize)
                    var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
                    Box(Modifier.align(Alignment.BottomEnd).size(28.dp).onGloballyPositioned {
                        bounds = it.boundsInWindow()
                    }.semantics {
                        contentDescription = resizeLabel; testTag = "translation-resize-mark"
                    }.spatialHoverEffect { alpha(1f) }.drawBehind {
                        drawTranslationResizeGlyph()
                    }) {
                        AndroidView(factory = { android.view.View(it).apply {
                            tag = "translation-resize-root"
                            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        } }, modifier = Modifier.size(0.dp), update = {
                            it.setTag(R.id.translation_resize_bounds, android.graphics.RectF(bounds.left, bounds.top, bounds.right, bounds.bottom))
                        })
                    }
                }

            }
        }
    } }
}

@Composable private fun TranslationLanguageButton(value: TranslationLanguage, modifier: Modifier, source: Boolean = true, change: (TranslationLanguage) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val english = LocalConfiguration.current.locales[0].language != "zh"
    fun label(language: TranslationLanguage) = if (language == TranslationLanguage.AUTO && !source)
        if (english) "Automatic" else "自动选择" else language.displayName(!english)
    Box(modifier) {
        Box(Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp))
            .spatialHoverEffect().workspaceControlFeedback()
            .clickable { show = true }, contentAlignment = Alignment.Center) {
            Crossfade(value, animationSpec = tween(TranslationMotion.FADE_MS), label = "translation-language") { Text(label(it), fontSize = 13.sp) }
        }
        TranslationLanguageDropdown(show, source, { show = false }, change)
    }
}

@Composable private fun TranslationCard(provider: TranslationProvider, expanded: Boolean, result: TranslationResult?, speech: TranslationSpeech, language: TranslationLanguage, toggle: () -> Unit) {
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, tween(TranslationMotion.CONTENT_MS), label = "translation-arrow")
    ModelPresentationFrame(arrow, result)
    Column(Modifier.fillMaxWidth().semantics { testTag = "translation-card-${provider.name}" }.clip(RoundedCornerShape(10.dp)).background(TranslationColors.Card)) {
        val action = stringResource(if (expanded) R.string.translation_collapse else R.string.translation_expand)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TranslationColors.Header).spatialHoverEffect().workspaceControlFeedback()
            .clickable(onClickLabel = action, onClick = toggle).semantics { contentDescription = "$action ${provider.title}" }
            .padding(horizontal = 12.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val icon = when (provider) {
                TranslationProvider.DEEPSEEK -> R.drawable.ic_translation_deepseek
                TranslationProvider.BING -> R.drawable.ic_translation_bing
                TranslationProvider.GOOGLE -> R.drawable.ic_translation_google
            }
            Image(painterResource(icon), null, Modifier.size(22.dp))
            Text(provider.title, Modifier.weight(1f), fontSize = 14.sp)
            Icon(painterResource(R.drawable.ic_translation_down), null, Modifier.size(20.dp).graphicsLayer { rotationZ = arrow })
        }
        TranslationExpand(expanded) {
            // Visibility owns the fold height. Only real result-size changes inside it animate
            // content size; otherwise every reveal frame would retarget a second size animation.
            Column(Modifier.fillMaxWidth().animateContentSize(tween(TranslationMotion.CONTENT_MS)).padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedContent(result, modifier = Modifier.fillMaxWidth(), label = "translation-result-${provider.name}",
                    transitionSpec = {
                        (fadeIn(tween(TranslationMotion.FADE_MS)) togetherWith fadeOut(tween(TranslationMotion.FADE_MS)))
                            .using(null)
                    }) { displayed ->
                    when (displayed) {
                        TranslationResult.Loading -> Text(stringResource(R.string.translation_loading), fontSize = 14.sp)
                        is TranslationResult.Failed -> Text(stringResource(if (provider == TranslationProvider.DEEPSEEK && displayed.reason == TranslationFailure.AUTH) R.string.translation_deepseek_key_error else translationFailureLabel(displayed.reason)), fontSize = 14.sp, color = FileManagerColors.Danger)
                        is TranslationResult.Text -> SelectionContainer { Text(displayed.value, Modifier.fillMaxWidth(), fontSize = 16.sp) }
                        null -> Spacer(Modifier.height(16.dp))
                    }
                }
                TranslationActions(provider.name, (result as? TranslationResult.Text)?.value.orEmpty(), speech, language)
            }
        }
    }
}

@Composable private fun TranslationActions(id: String, text: String, speech: TranslationSpeech, language: TranslationLanguage,
    trailing: @Composable RowScope.(Color) -> Unit = {}) {
    val context = LocalContext.current
    val hasText = text.isNotBlank()
    val tint = if (hasText) FileManagerColors.Ink else FileManagerColors.Ink.copy(alpha = .45f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TranslationIcon(R.drawable.ic_translation_speaker, stringResource(R.string.translation_speak), enabled = hasText,
            tint = if (speech.active == id) Color(windowControlActive) else tint,
            modifier = Modifier.semantics { testTag = "translation-speak-$id" }) { speech.toggle(id, text, language) }
        TranslationIcon(R.drawable.ic_translation_copy, stringResource(R.string.translation_copy), enabled = hasText, tint = tint,
            modifier = Modifier.semantics { testTag = "translation-copy-$id" }) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Translation", text))
        }
        trailing(tint)
    }
}

@Composable private fun TranslationIcon(icon: Int, label: String, enabled: Boolean = true, tint: Color = FileManagerColors.Ink,
    modifier: Modifier = Modifier, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled, modifier = modifier.size(30.dp), size = ButtonDefaults.Small,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent,
            contentColor = tint)) {
        Icon(painterResource(icon), label, Modifier.size(19.dp), tint = tint)
    }
}

/** Only cursor offsets survive content removal; text remains owned by the model. */
internal class TranslationEditorSelection(var start: Int = -1, var end: Int = -1)

private class TranslationTextBinding {
    var synchronizing = false
    var modelText: String? = null
}

@Composable private fun TranslationInput(value: String, focusRequest: Long, currentText: () -> String, changed: (String) -> Unit, key: (KeyEvent) -> Boolean, submit: () -> Unit, speech: TranslationSpeech, controller: TranslationInputController, paste: () -> Unit, modifier: Modifier, selection: TranslationEditorSelection) {
    SharedHostEditorContent {
    val update by rememberUpdatedState(changed)
    val modelText by rememberUpdatedState(currentText)
    val keyHandler by rememberUpdatedState(key)
    val submitHandler by rememberUpdatedState(submit)
    val pasteHandler by rememberUpdatedState(paste)
    val keyboard = LocalHostKeyboardController.current
    val full = LocalHostFullKeyboard.current
    val hint = stringResource(R.string.translation_input_hint)
    val hostEditor=LocalHostEditor.current
    // Not Compose state: publishing a local edit must not itself invalidate the field.
    val binding = remember { TranslationTextBinding() }
    fun publish(text: String) {
        if (binding.synchronizing) return
        if (modelText() != text) update(text)
        binding.modelText = modelText()
    }
    AndroidView(factory = { context -> TranslationEditText(context).apply {
        pasteImage = { controller.allowFocus(); pasteHandler() }
        tag = "translation-input"; textSize = 12.8f; gravity = android.view.Gravity.TOP or android.view.Gravity.START
        setTag(R.id.translation_input_focus, TranslationInputFocus(this).also(controller::bind))
        setTextColor(ScreenshotUi.INK); setHintTextColor(0xff767676.toInt()); setPadding(12, 10, 12, 10)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        filters = arrayOf(android.text.InputFilter.LengthFilter(TranslationPolicy.MAX_TEXT))
        setOnEditorActionListener { _, action, event ->
            if (event == null && action in setOf(android.view.inputmethod.EditorInfo.IME_ACTION_SEND, android.view.inputmethod.EditorInfo.IME_ACTION_DONE)) { submitHandler(); true } else false
        }
        setOnFocusChangeListener { _, focused ->
            isCursorVisible = focused && (hasWindowFocus() || this.hostEditor?.preserveWindowFocus==true)
            if (focused && keyboard?.fullMode == true) keyboard?.open()
        }
        // Pinyin preedit belongs to the real field. Business state only receives committed edits.
        onHostCommittedEdit = { publish(committedHostText()) }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: Editable?) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (!applyingHostImeBatch && !hostCompositionActive) publish(s?.toString().orEmpty())
            }
        })
        setOnKeyListener { _, _, event ->
            if (keyHandler(event)) true else when (translationEnterAction(event.keyCode, event.isCtrlPressed, event.isAltPressed, event.isMetaPressed)) {
                TranslationEnterAction.SUBMIT -> { if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) submitHandler(); true }
                TranslationEnterAction.NEWLINE -> {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        val start = selectionStart.coerceAtLeast(0); val end = selectionEnd.coerceAtLeast(0)
                        text.replace(minOf(start, end), maxOf(start, end), "\n")
                    }
                    true
                }
                TranslationEnterAction.NONE -> false
            }
        }
    } }, modifier = modifier, onReset = null, onRelease = {
        selection.start = it.selectionStart; selection.end = it.selectionEnd
        it.onHostCommittedEdit = null
        (it.getTag(R.id.translation_input_focus) as TranslationInputFocus).let { focus -> controller.unbind(focus); focus.dispose() }
    }, update = {
        it.setTag(R.id.translation_speech_controller, speech)
        it.hostEditor=hostEditor; it.keyboard = keyboard; it.showSoftInputOnFocus = !full && (hostEditor==null || (!hostEditor.appManaged && hostEditor.autoShowKeyboard)); it.hint = hint
        // A recomposition can hold an earlier model snapshot while native edits are already
        // committed. Use the model's current text and only replace on a real external change.
        val latest = modelText().let { if (it == value) value else it }
        if (binding.modelText == null || binding.modelText != latest) {
            val first = binding.modelText == null
            binding.synchronizing = true
            try {
                val rebind = it.retireHostComposition()
                if (it.text.toString() != latest || first) {
                    it.setText(latest)
                    if (first && selection.start >= 0 && selection.end >= 0)
                        it.setSelection(selection.start.coerceAtMost(it.length()), selection.end.coerceAtMost(it.length()))
                    else it.setSelection(it.length())
                }
                binding.modelText = latest
                if (rebind) it.restoreHostEditor()
            } finally { binding.synchronizing = false }
        }
        controller.request(it.getTag(R.id.translation_input_focus) as TranslationInputFocus, focusRequest)
    })
    }
}

internal fun translationFailureLabel(reason: TranslationFailure): Int = when (reason) {
    TranslationFailure.KEY_REQUIRED -> R.string.translation_key_required
    TranslationFailure.AUTH -> R.string.translation_auth_error
    TranslationFailure.RATE_LIMIT -> R.string.translation_rate_error
    TranslationFailure.NETWORK -> R.string.translation_network_error
    TranslationFailure.EMPTY -> R.string.translation_empty
    TranslationFailure.TOO_LONG -> R.string.translation_too_long
    TranslationFailure.OCR -> R.string.translation_ocr_error
    TranslationFailure.OCR_EMPTY -> R.string.translation_ocr_empty
    TranslationFailure.IMAGE_PASTE -> R.string.translation_image_paste_error
    TranslationFailure.SERVICE -> R.string.translation_service_error
}
