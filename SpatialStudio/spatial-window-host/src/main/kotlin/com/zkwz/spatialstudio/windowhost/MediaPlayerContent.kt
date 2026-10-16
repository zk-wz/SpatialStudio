package com.zkwz.spatialstudio.windowhost

import android.view.View
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.ui.design.*
import com.pico.spatial.ui.design.menu.Menu
import com.pico.spatial.ui.design.menu.MenuItem
import com.pico.spatial.ui.design.windows.SpatialPopup
import com.pico.spatial.ui.foundation.tooltip
import com.zkwz.spatialstudio.media.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

internal enum class PlayerPanel { NONE, FILES, SETTINGS }
internal enum class PlayerSettingsTab { PICTURE, SUBTITLES, SOUND }
internal const val PLAYER_CHROME_IDLE_MS = 4_000L
internal fun playerChromeCanHide(playing: Boolean, panelOpen: Boolean, seeking: Boolean): Boolean =
    playing && !panelOpen && !seeking

/** Spatial UI owns the panels; AndroidView contains only the existing GPU video consumer. */
@Composable
internal fun MediaPlayerContent(
    filesRoot: File,
    source: File?,
    snapshot: MediaPlaybackSnapshot,
    videoView: () -> View,
    chooseFile: (MediaBrowserEntry, Boolean) -> Unit,
    command: (MediaCommand) -> Unit,
    visibleFiles: (Map<String, () -> Unit>) -> Unit,
    edgePx: Int,
    cornerPx: Int,
) {
    val english = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language != "zh"
    fun label(zh: String, en: String) = if (english) en else zh
    val browser = remember(filesRoot) { MediaBrowser(filesRoot, File(filesRoot, "linux/home")) }
    var panel by rememberSaveable { mutableStateOf(PlayerPanel.NONE) }
    var tab by rememberSaveable { mutableStateOf(PlayerSettingsTab.PICTURE) }
    var subtitlesOnly by rememberSaveable { mutableStateOf(false) }
    var showHidden by rememberSaveable { mutableStateOf(false) }
    var directory by rememberSaveable { mutableStateOf(browser.rootPath) }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var interaction by remember { mutableLongStateOf(0L) }
    var chromeHeightPx by remember { mutableIntStateOf(0) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val contentEdge = with(density) { edgePx.toDp() }
    val contentShape = RoundedCornerShape(with(density) { cornerPx.toDp() })
    val chromeInset = maxOf(PLAYER_CHROME_MARGIN, contentEdge)
    val chromeInnerMargin = (chromeInset - contentEdge).coerceAtLeast(0.dp)
    val outsetPx = with(density) { PLAYER_PANEL_OUTSET.roundToPx() }
    val bottomClearancePx = chromeHeightPx + with(density) { (chromeInset + PLAYER_PANEL_GAP).roundToPx() }
    val panelPosition = remember(outsetPx, bottomClearancePx) { PlayerPanelPositionProvider(outsetPx, bottomClearancePx) }
    var seeking by remember { mutableStateOf(false) }
    var seekValue by remember { mutableFloatStateOf(0f) }
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }
    val showSeekValue = seeking || pendingSeekMs != null
    LaunchedEffect(pendingSeekMs, snapshot.positionMs) {
        pendingSeekMs?.let { if (kotlin.math.abs(snapshot.positionMs - it) < 500) pendingSeekMs = null }
    }
    LaunchedEffect(pendingSeekMs) { if (pendingSeekMs != null) { delay(1500); pendingSeekMs = null } }
    val canHide = playerChromeCanHide(snapshot.state == MediaPlaybackState.PLAYING, panel != PlayerPanel.NONE, seeking)
    fun touched() { interaction++; controlsVisible = true }
    fun send(value: MediaCommand) { touched(); command(value) }
    fun openFiles(subtitles: Boolean) {
        touched()
        subtitlesOnly = subtitles
        directory = source?.parentFile?.canonicalFile?.relativeTo(filesRoot.canonicalFile)?.invariantSeparatorsPath ?: browser.rootPath
        panel = PlayerPanel.FILES
    }
    LaunchedEffect(interaction, canHide, controlsVisible) {
        if (controlsVisible && canHide) { delay(PLAYER_CHROME_IDLE_MS); controlsVisible = false }
    }
    LaunchedEffect(source) { touched() }
    LaunchedEffect(snapshot.state) { if (snapshot.state in setOf(MediaPlaybackState.ERROR, MediaPlaybackState.COMPLETED)) touched() }
    val siblings by produceState<List<MediaBrowserEntry>>(emptyList(), source) {
        value = withContext(Dispatchers.IO) { source?.let { runCatching { browser.siblingSubtitles(it) }.getOrDefault(emptyList()) }.orEmpty() }
    }
    PicoTheme(colorScheme = PicoTheme.colorScheme.copy(labelPrimary = Color.White, labelSecondary = PlayerSecondaryText, labelTertiary = PlayerSecondaryText)) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.changes.any { it.pressed || it.position != it.previousPosition }) interaction++
                }
            }
        }.clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {
            if (source != null && panel == PlayerPanel.NONE) { interaction++; controlsVisible = !controlsVisible }
        }) {
            Box(Modifier.fillMaxSize().padding(with(density) { edgePx.toDp() })
                .background(Color.Black, RoundedCornerShape(with(density) { cornerPx.toDp() })))
            if (source != null) AndroidView(factory = { videoView() }, modifier = Modifier.fillMaxSize())
            else Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("SpatialStudio", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                Text(label("选择视频，开始播放", "Choose a video to start"), color = Color(0xFFBFC8D4), fontSize = 18.sp)
                PlayerButton(onClick = { openFiles(false) }) { PlayerGlyph(PlayerSymbol.FOLDER, Color.White); Spacer(Modifier.width(10.dp)); Text(label("选择文件", "Choose file")) }
            }
            // The bar has square lower corners, bounded by the same frame/radius as the video.
            Box(Modifier.fillMaxSize().padding(contentEdge).clip(contentShape)) {
            AnimatedVisibility(visible = source == null || controlsVisible, enter = fadeIn(tween(180)), exit = fadeOut(tween(300)),
                modifier = Modifier.align(Alignment.BottomCenter).padding(chromeInnerMargin)) {
                Column(Modifier.fillMaxWidth().onSizeChanged { chromeHeightPx = it.height }.background(PlayerChromeBackground, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayerIconButton(if (snapshot.state == MediaPlaybackState.PLAYING) PlayerSymbol.PAUSE else PlayerSymbol.PLAY,
                            if (snapshot.state == MediaPlaybackState.PLAYING) label("暂停", "Pause") else label("播放", "Play"),
                            enabled = snapshot.state in setOf(MediaPlaybackState.PLAYING, MediaPlaybackState.PAUSED, MediaPlaybackState.COMPLETED),
                            onClick = { send(if (snapshot.state == MediaPlaybackState.PLAYING) MediaCommand.Pause else MediaCommand.Play) })
                        Text(source?.name.orEmpty(), Modifier.weight(1f), color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        PlayerIconButton(PlayerSymbol.FOLDER, label("选择文件", "Choose file"), selected = panel == PlayerPanel.FILES, onClick = { openFiles(false) })
                        PlayerIconButton(PlayerSymbol.MORE, label("更多", "More"), selected = panel == PlayerPanel.SETTINGS,
                            onClick = { touched(); panel = if (panel == PlayerPanel.SETTINGS) PlayerPanel.NONE else PlayerPanel.SETTINGS })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(playerTime(if (showSeekValue) (seekValue * snapshot.durationMs).toLong() else snapshot.positionMs), color = Color.White, fontSize = 13.sp)
                        PlayerTimeline(value = if (showSeekValue) seekValue else if (snapshot.durationMs > 0) snapshot.positionMs.toFloat() / snapshot.durationMs else 0f,
                            onValueChange = { touched(); seeking = true; seekValue = it },
                            onValueChangeFinished = { pendingSeekMs = (seekValue * snapshot.durationMs).toLong(); send(MediaCommand.SeekTo(pendingSeekMs!!)); seeking = false },
                            enabled = snapshot.durationMs > 0 && snapshot.state != MediaPlaybackState.ERROR,
                            modifier = Modifier.weight(1f))
                        Text(playerTime(snapshot.durationMs), color = Color.White, fontSize = 13.sp)
                    }
                    if (snapshot.error != null || snapshot.commandError != null) Text(
                        if (snapshot.error != null) label("无法播放此文件，请选择其他视频", "Unable to play this file. Choose another video.")
                        else label("该操作未完成，请重试或选择其他选项", "The operation failed. Try again or choose another option."),
                        color = Color(0xFFFFBBB5), fontSize = 14.sp)
                }
            }
            }
            if (panel != PlayerPanel.NONE) {
                SpatialPopup(onDismissRequest = { touched(); panel = PlayerPanel.NONE },
                    modifier = Modifier.requiredSize(PLAYER_PANEL_WIDTH, PLAYER_PANEL_HEIGHT),
                    popupPositionProvider = panelPosition, cornerRadius = 16.dp,
                    defaultMinWidth = PLAYER_PANEL_WIDTH, defaultMinHeight = PLAYER_PANEL_HEIGHT,
                    properties = PopupProperties(focusable = false, dismissOnClickOutside = false, clippingEnabled = false, usePlatformDefaultWidth = false)) {
                if (panel == PlayerPanel.FILES) {
                    PlayerFileBrowser(browser, directory, subtitlesOnly, english, showHidden,
                        setShowHidden = { showHidden = it },
                        navigate = { directory = it }, close = { touched(); panel = if (subtitlesOnly) PlayerPanel.SETTINGS else PlayerPanel.NONE },
                        visibleFiles = visibleFiles,
                        choose = { entry ->
                            chooseFile(entry, subtitlesOnly)
                            if (subtitlesOnly) { tab = PlayerSettingsTab.SUBTITLES; panel = PlayerPanel.SETTINGS } else panel = PlayerPanel.NONE
                            touched()
                        })
                } else {
                    Column(Modifier.fillMaxSize().background(PlayerPanelBackground).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label("播放设置", "Playback settings"), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            PlayerIconButton(PlayerSymbol.CLOSE, label("关闭", "Close"), onClick = { touched(); panel = PlayerPanel.NONE })
                        }
                        SegmentControl(Modifier.fillMaxWidth(), backgroundColor = Color(0x1AFFFFFF)) {
                            PlayerSettingsTab.entries.forEach { item ->
                                SegmentItem(selected = tab == item, onClick = { touched(); tab = item }, modifier = Modifier.weight(1f),
                                    colors = SegmentControlDefaults.colors(Color.Transparent, PlayerSecondaryText, Color(0x33FFFFFF), Color.White),
                                    title = { Text(when (item) {
                                        PlayerSettingsTab.PICTURE -> label("画面", "Picture")
                                        PlayerSettingsTab.SUBTITLES -> label("字幕", "Subtitles")
                                        PlayerSettingsTab.SOUND -> label("声音", "Sound")
                                    }) })
                            }
                        }
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            when (tab) {
                                PlayerSettingsTab.PICTURE -> {
                                    PlayerChoice(label("倍速", "Speed"), "${snapshot.speed}×", snapshot.capabilities.speed,
                                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { "${it}×" to { send(MediaCommand.SetSpeed(it)) } })
                                    val qualityNames = listOf(label("省电", "Power saving"), label("标准", "Standard"), label("高质量", "High quality"))
                                    PlayerChoice(label("画质", "Rendering quality"), qualityNames[snapshot.qualityPreset.ordinal], snapshot.capabilities.quality,
                                        MediaQualityPreset.entries.map { qualityNames[it.ordinal] to { send(MediaCommand.SetQualityPreset(it)) } })
                                    val decoderNames = listOf(label("自动", "Auto"), label("硬件解码", "Hardware"), label("软件解码", "Software"))
                                    PlayerChoice(label("解码器", "Decoder"), decoderNames[snapshot.decoderMode.ordinal], snapshot.capabilities.decoderSelection,
                                        MediaDecoderMode.entries.map { decoderNames[it.ordinal] to { send(MediaCommand.SetDecoderMode(it)) } })

                                }
                                PlayerSettingsTab.SUBTITLES -> {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(label("显示字幕", "Show subtitles"), Modifier.weight(1f))
                                        Switch(checked = snapshot.subtitlesEnabled, onCheckedChange = { send(MediaCommand.SetSubtitlesEnabled(it)) }, enabled = snapshot.capabilities.subtitles)
                                    }
                                    val tracks = snapshot.tracks.filter { it.type == MediaTrackType.SUBTITLE }
                                    val selected = tracks.firstOrNull { it.selected }
                                    val choices = tracks.map { track ->
                                        (track.title.ifBlank { track.language.ifBlank { label("内嵌字幕 ${track.id}", "Subtitle ${track.id}") } }) to {
                                            send(MediaCommand.SelectSubtitleTrack(track.id)); send(MediaCommand.SetSubtitlesEnabled(true))
                                        }
                                    } + siblings.filter { it.relativePath !in snapshot.externalSubtitles }.map { entry -> entry.name to {
                                        send(MediaCommand.AddExternalSubtitle(entry.relativePath)); send(MediaCommand.SetSubtitlesEnabled(true))
                                    } }
                                    PlayerChoice(label("选择字幕", "Subtitle"), selected?.title?.ifBlank { selected.language.ifBlank { label("字幕 ${selected.id}", "Subtitle ${selected.id}") } }
                                        ?: label("未选择字幕", "No subtitle selected"), snapshot.capabilities.subtitles && choices.isNotEmpty(), choices)
                                }
                                PlayerSettingsTab.SOUND -> {
                                    val tracks = snapshot.tracks.filter { it.type == MediaTrackType.AUDIO }
                                    fun title(t: MediaTrack) = t.title.ifBlank { t.language.ifBlank { label("音轨 ${t.id}", "Track ${t.id}") } }
                                    PlayerChoice(label("音轨", "Audio track"), tracks.firstOrNull { it.selected }?.let(::title) ?: label("无音轨", "No audio track"),
                                        snapshot.capabilities.audioTracks && tracks.isNotEmpty(), tracks.map { title(it) to { send(MediaCommand.SelectAudioTrack(it.id)) } })
                                    Text(label("音量", "Volume"))
                                    Slider(value = snapshot.volume, onValueChange = { send(MediaCommand.SetVolume(it)) },
                                        sliderSpec = SliderDefaults.sliderSpec(thumbAreaSize = 36.dp, thumbSize = 12.dp, thumbPressedSize = 16.dp, thumbHoverSize = 14.dp, trackHeight = 4.dp),
                                        colors = SliderDefaults.sliderColors(trackColor = Color(0x33FFFFFF), progressColor = Color.White, thumbColor = Color.White))
                                    Text(label("音频偏移", "Audio offset"))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        PlayerButton(onClick = { send(MediaCommand.SetAudioDelay(snapshot.audioDelayMs - 100)) }, enabled = snapshot.capabilities.audioDelay && snapshot.audioDelayMs > -10_000) { Text("−100 ms") }
                                        Text(String.format(Locale.US, "%+.1f s", snapshot.audioDelayMs / 1000.0))
                                        PlayerButton(onClick = { send(MediaCommand.SetAudioDelay(snapshot.audioDelayMs + 100)) }, enabled = snapshot.capabilities.audioDelay && snapshot.audioDelayMs < 10_000) { Text("+100 ms") }
                                    }
                                    PlayerButton(onClick = { send(MediaCommand.SetAudioDelay(0)) }, enabled = snapshot.capabilities.audioDelay) { Text(label("重置偏移", "Reset offset")) }
                                }
                            }
                        }
                        if (tab == PlayerSettingsTab.SUBTITLES) PlayerButton(onClick = { openFiles(true) }, enabled = snapshot.capabilities.subtitles, modifier = Modifier.fillMaxWidth()) {
                            Text(label("选择其他字幕", "Choose another subtitle"))
                        }
                    }
                }
            }
            }
        }
        }
    }
}

@Composable
private fun PlayerFileBrowser(browser: MediaBrowser, directory: String, subtitles: Boolean, english: Boolean, showHidden: Boolean,
    setShowHidden: (Boolean) -> Unit,
    navigate: (String) -> Unit, close: () -> Unit, visibleFiles: (Map<String, () -> Unit>) -> Unit, choose: (MediaBrowserEntry) -> Unit) {
    val listing by produceState<Result<List<MediaBrowserEntry>>?>(null, directory, subtitles, showHidden) {
        value = null
        value = withContext(Dispatchers.IO) { runCatching { browser.list(directory, subtitles, showHidden = showHidden) } }
    }
    val currentListing = listing
    val entries = currentListing?.getOrNull().orEmpty()
    DisposableEffect(currentListing, directory, subtitles, showHidden) {
        visibleFiles(entries.associate { entry ->
            entry.relativePath to { if (entry.directory) navigate(entry.relativePath) else choose(entry) }
        })
        onDispose { visibleFiles(emptyMap()) }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(PlayerPanelBackground)) {
        val listHeight = (maxHeight - 200.dp).coerceAtLeast(96.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (subtitles) { if (english) "Choose subtitle" else "选择字幕" } else if (english) "Choose video" else "选择视频",
                    Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                PlayerIconButton(PlayerSymbol.CLOSE, if (english) "Close" else "关闭", onClick = close)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlayerIconButton(PlayerSymbol.UP, if (english) "Parent folder" else "上级文件夹", enabled = directory != browser.rootPath, onClick = { navigate(File(directory).parent ?: browser.rootPath) })
                Text(if (directory == browser.rootPath) { if (english) "Home" else "主目录" } else directory.removePrefix(browser.rootPath + "/"), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (english) "Show hidden files" else "显示隐藏文件", Modifier.weight(1f), fontSize = 14.sp)
                Switch(checked = showHidden, onCheckedChange = setShowHidden)
            }
            when {
                currentListing == null -> Text(if (english) "Loading…" else "正在读取…")
                currentListing.isFailure -> Text(if (english) "Unable to open this folder" else "无法打开此文件夹")
                entries.isEmpty() -> Text(if (english) "No matching files" else "没有可选文件")
                else -> LazyColumn(Modifier.fillMaxWidth().height(listHeight), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(entries, key = { it.relativePath }) { entry ->
                        PlayerButton(onClick = { if (entry.directory) navigate(entry.relativePath) else choose(entry) }, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PlayerGlyph(if (entry.directory) PlayerSymbol.FOLDER else PlayerSymbol.VIDEO, PlayerSecondaryText)
                                PlayerOverflowLabel(entry.name, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerChoice(label: String, selected: String, enabled: Boolean, choices: List<Pair<String, () -> Unit>>) {
    var expanded by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        Box {
            PlayerButton(onClick = { expanded = !expanded }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayerOverflowLabel(selected, Modifier.weight(1f))
                    Text("⌄")
                }
            }
            if (expanded) Menu(onDismissRequest = { expanded = false }, modifier = Modifier.width(312.dp).heightIn(max = 320.dp).background(PlayerPanelBackground, RoundedCornerShape(12.dp))) {
                choices.forEach { (name, action) -> MenuItem(title = { PlayerOverflowLabel(name) }, onClick = { expanded = false; action() }) }
            }
        }
    }
}

@Composable
private fun PlayerOverflowLabel(label: String, modifier: Modifier = Modifier) {
    var truncated by remember(label) { mutableStateOf(false) }
    Text(label, modifier.then(if (truncated) Modifier.tooltip(text = label) else Modifier), maxLines = 1,
        overflow = TextOverflow.Ellipsis, onTextLayout = { truncated = it.hasVisualOverflow })
}

private fun playerTime(ms: Long): String = "%d:%02d".format(Locale.US, ms.coerceAtLeast(0) / 60_000, ms.coerceAtLeast(0) / 1_000 % 60)
