package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipboardManager
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import androidx.compose.foundation.Image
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
import com.pico.spatial.ui.foundation.geometry.NormalizedPoint3D
import com.pico.spatial.ui.foundation.window.Augment
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.foundation.window.WindowSizeBehaviors
import com.pico.spatial.ui.foundation.hover.spatialHoverEffect
import com.zkwz.spatialstudio.translation.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** User-supplied Pot reference: white canvas, gray rounded cards and compact icon actions. */
internal object TranslationColors {
    val Canvas = Color(0xFFFFFFFF) // design-style: fixed-figma-color Pot reference canvas
    val Card = Color(0xFFEEEEEE) // design-style: fixed-figma-color Pot reference card
    val Header = Color(0xFFDDDDDD) // design-style: fixed-figma-color Pot reference header
}

/** Adaptive Augment keeps independent height; its center stays attached to the source center. */
@Composable
internal fun TranslationPanel(model: TranslationViewModel, state: TranslationUiState, shortcut: (KeyEvent) -> Boolean) {
    val context = LocalContext.current
    val inputKey by rememberUpdatedState(shortcut)
    val provider = context.applicationContext as SpatialWindowHostProvider
    val keyboardMode by provider.linuxKeyboardMode.collectAsState(LinuxKeyboardMode.HIDDEN)
    val inheritedKeyboard = LocalHostKeyboardController.current
    val ownKeyboard = remember(model) { HostPcKeyboardController(restoreWindow = {}, nonEditingKey = { inputKey(it) }) }
    val keyboard = inheritedKeyboard ?: ownKeyboard
    val speech = remember(model) { TranslationSpeech(context, checkNotNull(provider.translationService)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(keyboardMode, inheritedKeyboard) { if (inheritedKeyboard == null) ownKeyboard.setMode(keyboardMode == LinuxKeyboardMode.FULL) }
    LaunchedEffect(state.text) { speech.stop() }
    DisposableEffect(lifecycle, speech) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) speech.stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); speech.close(); ownKeyboard.close(); ownKeyboard.setMode(false) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = state.heightDp?.dp ?: maxHeight
        Augment(anchor = NormalizedPoint3D(1f, .5f, 0f), alignment = AugmentContentAlignment.CenterLeft,
            cornerRadius = 12.dp, enableMaterialBackground = false, focusable = true,
            windowSizeBehaviors = WindowSizeBehaviors.Adaptive) {
            val density = LocalDensity.current
            val view = LocalView.current
            val root = view.rootView
            val desiredSizes = remember(model) { Channel<TranslationPanelSize>(Channel.CONFLATED) }
            LaunchedEffect(model, root, density.density) {
                for (size in desiredSizes) {
                    model.resize(size.width, size.height)
                    // Wait for the actual resized surface before consuming the latest pointer target.
                    withTimeoutOrNull(1500) { awaitSidePanelFrame(root, with(density) { IntSize(size.width.dp.roundToPx(), size.height.dp.roundToPx()) }) }
                }
            }
            DisposableEffect(view, density.density, desiredSizes) {
                val input = TranslationResizeInput(translationDialogWindow(view), root, density.density) { desiredSizes.trySend(it) }
                onDispose { input.close() }
            }
            DisposableEffect(desiredSizes) { onDispose { desiredSizes.close() } }
            PicoTheme { CompositionLocalProvider(LocalContentColor provides FileManagerColors.Ink,
                LocalHostKeyboardController provides keyboard, LocalHostFullKeyboard provides (keyboardMode == LinuxKeyboardMode.FULL)) {
                // design-style: opaque-root — Pot reference canvas; Augment glass disabled above.
                Box(Modifier.requiredSize(state.widthDp.dp, height).clip(RoundedCornerShape(12.dp))
                    .background(TranslationColors.Canvas).onPreviewKeyEvent {
                        val event = it.nativeKeyEvent
                        when {
                            inputKey(event) -> true
                            event.keyCode == KeyEvent.KEYCODE_ESCAPE -> { if (event.action == KeyEvent.ACTION_DOWN) model.close(); true }
                            else -> false
                        }
                    }) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 10.dp).padding(bottom = 14.dp)) {
                        Row(Modifier.fillMaxWidth().height(30.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                            FileIcon(PlayerSymbol.CLOSE, stringResource(R.string.translation_close), onClick = model::close)
                        }
                        val scroll = rememberScrollState()
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                            Column(Modifier.fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(TranslationColors.Card).padding(8.dp)) {
                                    if (state.image != null && !state.image.isRecycled)
                                        Image(state.image.asImageBitmap(), stringResource(R.string.translation_capture), Modifier.fillMaxWidth().height(80.dp))
                                    TranslationInput(state.text, model::edit, inputKey, model::translate, speech,
                                        Modifier.fillMaxWidth().height(if (height < 360.dp) 64.dp else 100.dp))
                                    if (state.recognizing) Text(stringResource(R.string.translation_recognizing), Modifier.padding(6.dp), fontSize = 13.sp)
                                    TranslationActions("input", state.text, speech)
                                }
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TranslationColors.Header),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    TranslationLanguageButton(state.source, Modifier.weight(1f)) { model.languages(it, state.target) }
                                    TranslationIcon(R.drawable.ic_translation_swap, stringResource(R.string.translation_swap)) { model.languages(state.target, state.source) }
                                    TranslationLanguageButton(state.target, Modifier.weight(1f)) { model.languages(state.source, it) }
                                }
                                state.failure?.let { Text(stringResource(translationFailureLabel(it)), Modifier.padding(8.dp), color = FileManagerColors.Danger, fontSize = 14.sp) }
                                for (service in TranslationProvider.entries.filter { it in state.providers }) {
                                    TranslationCard(service, service in state.expanded, state.results[service], speech) { model.toggle(service) }
                                }
                                if (state.providers.isEmpty()) Text(stringResource(R.string.translation_no_providers), fontSize = 14.sp)
                            }
                            ScrollIndicator(state = scroll, orientation = Orientation.Vertical, minVisibleSize = Dp.Unspecified,
                                colors = ScrollIndicatorDefaults.scrollIndicatorColors(indicatorColor = FileManagerColors.Secondary))
                        }
                    }
                    HostPcKeyboardAnchor()
                    val resizeLabel = stringResource(R.string.translation_resize)
                    Box(Modifier.align(Alignment.BottomEnd).size(28.dp).semantics { contentDescription = resizeLabel }.spatialHoverEffect().drawBehind {
                            for (n in 1..3) {
                                val gap = n * 5.dp.toPx()
                                drawLine(FileManagerColors.Secondary, Offset(size.width - gap, size.height - 4.dp.toPx()),
                                    Offset(size.width - 4.dp.toPx(), size.height - gap), 1.5.dp.toPx())
                            }
                        })
                }
            } }
        }
    }
}

@Composable private fun TranslationLanguageButton(value: TranslationLanguage, modifier: Modifier, change: (TranslationLanguage) -> Unit) {
    var show by remember { mutableStateOf(false) }
    val english = LocalConfiguration.current.locales[0].language != "zh"
    fun label(language: TranslationLanguage) = when (language) {
        TranslationLanguage.AUTO -> if (english) "Auto detect" else "自动检测"
        TranslationLanguage.CHINESE -> if (english) "Chinese" else "简体中文"
        TranslationLanguage.ENGLISH -> if (english) "English" else "英语"
    }
    Box(modifier) {
        FileTextAction(label(value), modifier = Modifier.fillMaxWidth().height(40.dp)) { show = true }
        if (show) FileManagerMenu({ show = false }) {
            TranslationLanguage.entries.forEach { language -> FileMenuRow(label(language)) { show = false; change(language) } }
        }
    }
}

@Composable private fun TranslationCard(provider: TranslationProvider, expanded: Boolean, result: TranslationResult?, speech: TranslationSpeech, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(TranslationColors.Card)) {
        val action = stringResource(if (expanded) R.string.translation_collapse else R.string.translation_expand)
        Row(Modifier.fillMaxWidth().background(TranslationColors.Header).spatialHoverEffect()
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
            Icon(painterResource(if (expanded) R.drawable.ic_translation_up else R.drawable.ic_translation_down), null, Modifier.size(20.dp))
        }
        if (expanded) Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (result) {
                TranslationResult.Loading -> Text(stringResource(R.string.translation_loading), fontSize = 14.sp)
                is TranslationResult.Failed -> Text(stringResource(translationFailureLabel(result.reason)), fontSize = 14.sp, color = FileManagerColors.Danger)
                is TranslationResult.Text -> SelectionContainer { Text(result.value, Modifier.fillMaxWidth(), fontSize = 16.sp) }
                null -> Spacer(Modifier.height(16.dp))
            }
            TranslationActions(provider.name, (result as? TranslationResult.Text)?.value.orEmpty(), speech)
        }
    }
}

@Composable private fun TranslationActions(id: String, text: String, speech: TranslationSpeech) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TranslationIcon(R.drawable.ic_translation_speaker, stringResource(R.string.translation_speak), text.isNotBlank(), speech.active == id,
            Modifier.semantics { testTag = "translation-speak-$id" }) { speech.toggle(id, text) }
        TranslationIcon(R.drawable.ic_translation_copy, stringResource(R.string.translation_copy), text.isNotBlank(), modifier = Modifier.semantics { testTag = "translation-copy-$id" }) {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Translation", text))
        }
    }
}

@Composable private fun TranslationIcon(icon: Int, label: String, enabled: Boolean = true, active: Boolean = false, modifier: Modifier = Modifier, click: () -> Unit) {
    IconButton(onClick = click, enabled = enabled, modifier = modifier.size(30.dp), size = ButtonDefaults.Small,
        colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent,
            contentColor = if (active) Color(windowControlActive) else FileManagerColors.Ink)) {
        Icon(painterResource(icon), label, Modifier.size(19.dp))
    }
}

@Composable private fun TranslationInput(value: String, changed: (String) -> Unit, key: (KeyEvent) -> Boolean, submit: () -> Unit, speech: TranslationSpeech, modifier: Modifier) {
    val update by rememberUpdatedState(changed)
    val keyHandler by rememberUpdatedState(key)
    val submitHandler by rememberUpdatedState(submit)
    val keyboard = LocalHostKeyboardController.current
    val full = LocalHostFullKeyboard.current
    val hint = stringResource(R.string.translation_input_hint)
    var synchronizing by remember { mutableStateOf(false) }
    AndroidView(factory = { context -> HostPcEditText(context).apply {
        tag = "translation-input"; textSize = 16f; gravity = android.view.Gravity.TOP or android.view.Gravity.START
        setTextColor(ScreenshotUi.INK); setHintTextColor(0xff767676.toInt()); setPadding(12, 10, 12, 10)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEND or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        filters = arrayOf(android.text.InputFilter.LengthFilter(TranslationPolicy.MAX_TEXT))
        setOnEditorActionListener { _, action, event ->
            if (event == null && action in setOf(android.view.inputmethod.EditorInfo.IME_ACTION_SEND, android.view.inputmethod.EditorInfo.IME_ACTION_DONE)) { submitHandler(); true } else false
        }
        setOnFocusChangeListener { _, focused -> if (focused && keyboard?.fullMode == true) keyboard?.open() }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun afterTextChanged(s: Editable?) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { if (!synchronizing) update(s?.toString().orEmpty()) }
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
    } }, modifier = modifier.spatialHoverEffect(), update = {
        it.setTag(R.id.translation_speech_controller, speech)
        it.keyboard = keyboard; it.showSoftInputOnFocus = !full; it.hint = hint
        if (it.text.toString() != value) { synchronizing = true; it.setText(value); it.setSelection(it.length()); synchronizing = false }
    })
}

internal fun translationFailureLabel(reason: TranslationFailure): Int = when (reason) {
    TranslationFailure.KEY_REQUIRED -> R.string.translation_key_required
    TranslationFailure.AUTH -> R.string.translation_auth_error
    TranslationFailure.RATE_LIMIT -> R.string.translation_rate_error
    TranslationFailure.NETWORK -> R.string.translation_network_error
    TranslationFailure.EMPTY -> R.string.translation_empty
    TranslationFailure.TOO_LONG -> R.string.translation_too_long
    TranslationFailure.OCR -> R.string.translation_ocr_error
    TranslationFailure.NO_SELECTION -> R.string.translation_no_selection
    TranslationFailure.SERVICE -> R.string.translation_service_error
}
