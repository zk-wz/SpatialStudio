package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.media.MediaCommand
import com.zkwz.spatialstudio.media.MediaQualityPreset
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Pure validation shared by the Debug media Service actions and their unit tests. */
internal object RuntimeProbeMediaInput {
    fun mediaPath(value: String?): String? = value?.takeIf { path ->
        path.length <= 512 &&
            path.startsWith("linux/home/") &&
            !path.contains("..") &&
            path.all { it.isLetterOrDigit() || it in "/._- " }
    }

    fun title(value: String?, mediaPath: String): String =
        value?.take(160) ?: mediaPath.substringAfterLast('/')

    fun windowId(value: String?, fallback: WindowId?): WindowId? {
        if (value == null) return fallback
        return value.takeIf {
            it.length in 1..160 && it.all { character ->
                character.isLetterOrDigit() || character in "._-"
            }
        }?.let(::WindowId)
    }

    fun requestId(value: String?): String? = value?.takeIf {
        it.length in 1..96 && it.all { character ->
            character.isLetterOrDigit() || character in "._-"
        }
    }

    fun command(
        name: String?,
        positionMs: Long,
        volume: Float,
        speed: Float = 1f,
        quality: String? = null,
        trackId: Int = -1,
        subtitlePath: String? = null,
        decoder: String? = null,
        audioDelayMs: Long = 0,
        subtitlesEnabled: Boolean = true,
    ): MediaCommand? = when (name) {
        "play" -> MediaCommand.Play
        "pause" -> MediaCommand.Pause
        "seek" -> MediaCommand.SeekTo(positionMs)
        "volume" -> volume.takeIf { it.isFinite() }?.let(MediaCommand::SetVolume)
        "speed" -> speed.takeIf { it.isFinite() && it in 0.25f..4f }?.let(MediaCommand::SetSpeed)
        "quality" -> MediaQualityPreset.entries.firstOrNull { it.name.equals(quality, ignoreCase = true) }
            ?.let(MediaCommand::SetQualityPreset)
        "decoder" -> com.zkwz.spatialstudio.media.MediaDecoderMode.entries.firstOrNull { it.name.equals(decoder, ignoreCase = true) }?.let(MediaCommand::SetDecoderMode)
        "audio-delay" -> audioDelayMs.takeIf { it in -10_000..10_000 }?.let(MediaCommand::SetAudioDelay)
        "subtitles-enabled" -> MediaCommand.SetSubtitlesEnabled(subtitlesEnabled)
        "audio-track" -> trackId.takeIf { it >= 0 }?.let(MediaCommand::SelectAudioTrack)
        "subtitle-track" -> if (trackId >= -1) MediaCommand.SelectSubtitleTrack(trackId.takeIf { it >= 0 }) else null
        "external-subtitle" -> mediaPath(subtitlePath)?.takeIf {
            it.substringAfterLast('.').lowercase() in setOf("srt", "ass", "ssa", "vtt")
        }?.let(MediaCommand::AddExternalSubtitle)
        "close" -> MediaCommand.Close
        else -> null
    }
}
