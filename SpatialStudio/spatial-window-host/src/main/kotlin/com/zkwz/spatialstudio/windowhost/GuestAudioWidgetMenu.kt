package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.SliderDefaults
import com.zkwz.spatialstudio.runtime.api.GuestMedia
import com.zkwz.spatialstudio.runtime.api.GuestMediaArtwork
import com.zkwz.spatialstudio.runtime.api.GuestMediaPlayer
import com.zkwz.spatialstudio.runtime.api.GuestPlaybackMode
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Fixed-size business card; navigation transforms content, never its spatial attachment. */
@Composable
internal fun GuestAudioWidgetMenu() {
    val raster = LocalModelHoverRaster.current
    val bodyVisible = raster == null || raster.owner?.let { raster.scene.windows[it]?.hostBodyVisible } == true
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by provider.desktopSettings.collectAsStateWithLifecycle(initialValue = provider.desktopPreferences)
    var settingsPage by rememberSaveable { mutableStateOf(false) }
    val progress by animateFloatAsState(if (settingsPage) 1f else 0f,
        animationSpec = if (preferences.reducedMotion) snap() else tween(240, easing = FastOutSlowInEasing),
        label = "speaker-page")
    ModelPresentationFrame(progress, settingsPage)
    WidgetMenuSurface { surface ->
        BoxWithConstraints(surface.clipToBounds()) {
            val pageWidth = maxWidth
            if (!settingsPage || progress < 1f) {
                DeskWidgetMenuPage(Modifier.offset { IntOffset((-pageWidth.toPx() * progress).roundToInt(), 0) }
                    .fillMaxSize(), {
                    Text(stringResource(R.string.desk_widget_audio), modifier = Modifier.weight(1f),
                        style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
                    WorkspaceIconButton(onClick = { settingsPage = true }, modifier = Modifier.size(44.dp),
                        colors = widgetGlassButtonColors(false)) {
                        Icon(painterResource(R.drawable.ic_navigation_settings), stringResource(R.string.audio_widget_settings), Modifier.size(20.dp))
                    }
                }) {
                    if (bodyVisible) {
                        val scroll = rememberScrollState()
                        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center) {
                            Column(Modifier.fillMaxWidth().workspaceScrollMotion(scroll).verticalScroll(scroll)) {
                                AudioPlaybackControls(provider.guestMedia)
                            }
                        }
                    }
                }
            }
            if (settingsPage || progress > 0f) {
                DeskWidgetMenuPage(Modifier.offset { IntOffset((pageWidth.toPx() * (1f - progress)).roundToInt(), 0) }
                    .fillMaxSize(), {
                    WorkspaceIconButton(onClick = { settingsPage = false }, modifier = Modifier.size(44.dp),
                        colors = widgetGlassButtonColors(false)) {
                        Icon(painterResource(R.drawable.ic_workspace_back), stringResource(R.string.desktop_selection_back), Modifier.size(20.dp))
                    }
                    Text(stringResource(R.string.audio_widget_settings), modifier = Modifier.weight(1f),
                        style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
                }) {
                    if (bodyVisible) {
                        val scroll = rememberScrollState()
                        Column(Modifier.fillMaxSize().workspaceScrollMotion(scroll).verticalScroll(scroll)
                            .padding(horizontal = 16.dp, vertical = 6.dp)) {
                            AudioDiscSettingsControls(provider.windowHost.audioDiscSettings)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioPlaybackControls(media: GuestMedia) {
    val state by media.state.collectAsStateWithLifecycle()
    val player = state.selected
    val sampled = playbackPosition(player)
    val duration = player?.durationUs?.takeIf { it > 0L }
    val track = player?.trackId
    val canSeek = player?.canSeek == true && track != null && duration != null
    val modes = player?.supportedModes.orEmpty()
    val nextMode = player?.let { source ->
        val order = GuestPlaybackMode.entries
        (1 until order.size).firstNotNullOfOrNull { offset ->
            order[(source.mode.ordinal + offset) % order.size].takeIf { it in modes }
        }
    }
    val controllable = player != null && (player.canPlayPause || player.canPrevious || player.canNext || canSeek || nextMode != null)
    key(player?.source?.id, track) {
        var scrub by remember { mutableStateOf<Float?>(null) }
        var awaitingSample by remember { mutableStateOf<Long?>(null) }
        LaunchedEffect(canSeek) {
            if (!canSeek) { scrub = null; awaitingSample = null }
        }
        LaunchedEffect(awaitingSample, player?.sampledAtElapsedMs) {
            val sentAt = awaitingSample ?: return@LaunchedEffect
            if (player?.sampledAtElapsedMs == sentAt) delay(1500L)
            if (awaitingSample == sentAt) {
                scrub = null
                awaitingSample = null
            }
        }
        val position = scrub?.let { fraction -> duration?.let { (fraction.toDouble() * it).toLong() } } ?: sampled
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AlbumArtwork(player?.artwork)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(if (player == null) stringResource(R.string.audio_widget_no_player) else player.title.ifBlank { stringResource(R.string.audio_widget_no_title) },
                        style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (player == null) stringResource(R.string.audio_widget_no_player_hint) else player.artist.ifBlank { stringResource(R.string.audio_widget_no_artist) },
                        style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption, maxLines = if (player == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                    if (player != null) {
                        val source = player.source.name.ifBlank { player.source.id }
                        val label = if (controllable) source else stringResource(R.string.audio_widget_read_only, source)
                        val players = state.players
                        if (players.size > 1) {
                            val description = stringResource(R.string.audio_widget_change_player, label)
                            WorkspaceButton(onClick = {
                                // The displayed choice belongs to this snapshot, not a later owner list.
                                media.selectPlayer(players[(players.indexOfFirst { it.id == player.source.id } + 1) % players.size].id)
                            }, modifier = Modifier.semantics { contentDescription = description }, size = ButtonDefaults.Small,
                                contentPadding = PaddingValues(horizontal = 8.dp)) {
                                Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else Text(label, style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val unknown = stringResource(R.string.audio_widget_unknown_time)
                    Text(stringResource(R.string.audio_widget_time_pair, mediaTime(position, unknown), mediaTime(duration, unknown)),
                        style = PicoTheme.typography.bodyMedium.onWidgetGlass().copy(fontFeatureSettings = "'tnum'"), color = WidgetGlass.ink)
                }
            }
            val seekLabel = stringResource(R.string.audio_widget_seek)
            val seekFraction = scrub ?: (if (sampled != null && duration != null) sampled.toFloat() / duration else 0f).coerceIn(0f, 1f)
            val seekSemantics = if (canSeek) Modifier.semantics { contentDescription = seekLabel } else Modifier.clearAndSetSemantics {
                contentDescription = seekLabel
                progressBarRangeInfo = ProgressBarRangeInfo(seekFraction, 0f..1f)
                disabled()
            }
            WorkspaceSlider(value = seekFraction, onValueChange = { awaitingSample = null; scrub = it }, modifier = Modifier.fillMaxWidth().then(seekSemantics),
                colors = widgetGlassSliderColors(),
                enabled = canSeek, sliderSpec = seekSpec, onValueChangeFinished = {
                    val fraction = scrub
                    if (canSeek && fraction != null && track != null && duration != null) {
                        awaitingSample = player?.sampledAtElapsedMs
                        media.setPosition(track, (fraction.toDouble() * duration).toLong())
                    } else scrub = null
                })
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val modeLabel = stringResource(when (player?.mode?.takeIf { modes.isNotEmpty() }) {
                    GuestPlaybackMode.LIST -> R.string.audio_widget_mode_list
                    GuestPlaybackMode.TRACK -> R.string.audio_widget_mode_track
                    GuestPlaybackMode.PLAYLIST -> R.string.audio_widget_mode_playlist
                    GuestPlaybackMode.SHUFFLE -> R.string.audio_widget_mode_shuffle
                    null -> R.string.audio_widget_mode_unavailable
                })
                val modeDescription = stringResource(R.string.audio_widget_change_mode, modeLabel)
                WorkspaceButton(onClick = { nextMode?.let(media::setMode) }, enabled = nextMode != null,
                    modifier = Modifier.weight(1f).semantics { contentDescription = modeDescription }, size = ButtonDefaults.Small,
                    contentPadding = PaddingValues(horizontal = 6.dp)) { Text(modeLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                WorkspaceToolbarIconButton(painterResource(R.drawable.audio_widget_previous), stringResource(R.string.audio_widget_previous), media::previous, player?.canPrevious == true)
                val playing = player?.playing == true
                WorkspaceToolbarIconButton(painterResource(if (playing) R.drawable.audio_widget_pause else R.drawable.audio_widget_play),
                    stringResource(if (playing) R.string.audio_widget_pause else R.string.audio_widget_play), media::playPause, player?.canPlayPause == true)
                WorkspaceToolbarIconButton(painterResource(R.drawable.audio_widget_next), stringResource(R.string.audio_widget_next), media::next, player?.canNext == true)
            }
            ModelPresentationFrame(state, sampled, scrub)
        }
    }
}

private val seekSpec = SliderDefaults.sliderSpec(thumbAreaSize = 32.dp, thumbSize = 18.dp,
    thumbPressedSize = 18.dp, thumbHoverSize = 18.dp, trackHeight = 8.dp)

private val ringCounts = listOf(8, 12, 16)
private val segmentCounts = listOf(8, 16, 32)

@Composable
private fun AudioDiscSettingsControls(settings: AudioDiscSettings) {
    val style by settings.state.collectAsStateWithLifecycle()
    var editingStart by rememberSaveable { mutableStateOf(true) }
    val stop = if (editingStart) style.startHsv else style.endHsv
    fun changeStop(edit: (DiscHsv) -> DiscHsv) {
        val current = settings.state.value
        settings.update(if (editingStart) current.copy(startHsv = edit(current.startHsv))
            else current.copy(endHsv = edit(current.endHsv)))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            DiscStopChip(stringResource(R.string.audio_widget_start_color), style.startColor, editingStart, Modifier.weight(1f)) { editingStart = true }
            DiscStopChip(stringResource(R.string.audio_widget_end_color), style.endColor, !editingStart, Modifier.weight(1f)) { editingStart = false }
        }
        DiscValueControl(stringResource(R.string.audio_widget_hue), stringResource(R.string.audio_widget_hue_value, stop.hue.roundToInt()),
            stop.hue, 0f..360f) { hue -> changeStop { it.copy(hue = hue.roundToInt().toFloat()) } }
        DiscValueControl(stringResource(R.string.audio_widget_saturation), stringResource(R.string.audio_widget_percent, (stop.saturation * 100).roundToInt()),
            stop.saturation, 0f..1f) { saturation -> changeStop { it.copy(saturation = (saturation * 100).roundToInt() / 100f) } }
        DiscValueControl(stringResource(R.string.audio_widget_value), stringResource(R.string.audio_widget_percent, (stop.value * 100).roundToInt()),
            stop.value, 0f..1f) { value -> changeStop { it.copy(value = (value * 100).roundToInt() / 100f) } }
        val percent = stringResource(R.string.audio_widget_percent, (style.amplitude * 100).roundToInt())
        DiscValueControl(stringResource(R.string.audio_widget_amplitude), percent, style.amplitude, 0.6f..1.8f) {
            settings.update(settings.state.value.copy(amplitude = (it * 100).roundToInt() / 100f))
        }
        DiscCountControl(stringResource(R.string.audio_widget_rings), style.rings, ringCounts) {
            settings.update(settings.state.value.copy(rings = it))
        }
        DiscCountControl(stringResource(R.string.audio_widget_segments), style.segments, segmentCounts) {
            settings.update(settings.state.value.copy(segments = it))
        }
        ModelPresentationFrame(style, editingStart)
    }
}

@Composable
private fun DiscStopChip(label: String, argb: Int, active: Boolean, modifier: Modifier, select: () -> Unit) {
    WorkspaceButton(onClick = select, modifier = modifier.semantics { contentDescription = label; selected = active },
        size = ButtonDefaults.Small, colors = widgetGlassButtonColors(active), contentPadding = PaddingValues(horizontal = 8.dp)) {
        Spacer(Modifier.size(16.dp).background(Color(argb), CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(label, maxLines = 1)
    }
}

@Composable
private fun DiscValueControl(label: String, displayValue: String, value: Float, range: ClosedFloatingPointRange<Float>,
    change: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        DiscSettingLabel(label)
        WorkspaceSlider(value, change, Modifier.weight(1f).semantics { contentDescription = label; stateDescription = displayValue },
            valueRange = range, sliderSpec = SliderDefaults.Small, colors = widgetGlassSliderColors())
        Box(Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
            Text(displayValue, style = PicoTheme.typography.bodyMedium.onWidgetGlass(), color = WidgetGlass.ink)
        }
    }
}

@Composable
private fun DiscCountControl(label: String, current: Int, choices: List<Int>, change: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        DiscSettingLabel(label)
        choices.forEach { count ->
            val description = stringResource(R.string.audio_widget_count_choice, label, count)
            WorkspaceButton(onClick = { change(count) }, modifier = Modifier.weight(1f).semantics {
                contentDescription = description
                selected = count == current
            }, size = ButtonDefaults.Small, colors = widgetGlassButtonColors(count == current),
                contentPadding = PaddingValues(horizontal = 8.dp)) { Text(count.toString()) }
        }
    }
}

@Composable
private fun DiscSettingLabel(label: String) {
    Text(label, modifier = Modifier.width(96.dp), style = PicoTheme.typography.bodyMedium.onWidgetGlass(), color = WidgetGlass.ink)
}

@Composable
private fun AlbumArtwork(artwork: GuestMediaArtwork?) {
    val bitmap = remember(artwork) { artwork?.let { Bitmap.createBitmap(it.argb, it.width, it.height, Bitmap.Config.ARGB_8888).asImageBitmap() } }
    val tile = Modifier.size(92.dp).clip(RoundedCornerShape(16.dp))
    if (bitmap != null) Image(bitmap, contentDescription = null, modifier = tile, contentScale = ContentScale.Crop)
    else {
        Box(tile.background(WidgetGlass.track), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.audio_widget_music), null, modifier = Modifier.size(36.dp), tint = WidgetGlass.ink)
        }
    }
}

@Composable
private fun playbackPosition(player: GuestMediaPlayer?): Long? {
    if (player?.positionUs == null) return null
    if (!player.playing || player.rate == 0.0) return player.positionUs
    val owner = LocalLifecycleOwner.current
    return key(player) {
        val position by produceState(player.positionAt(SystemClock.elapsedRealtime()), owner) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = player.positionAt(SystemClock.elapsedRealtime())
                    delay(500L)
                }
            }
        }
        position
    }
}

private fun mediaTime(us: Long?, unknown: String): String {
    if (us == null) return unknown
    val s = us / 1_000_000L
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
}
