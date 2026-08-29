package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.media.MediaCommand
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
    ): MediaCommand? = when (name) {
        "play" -> MediaCommand.Play
        "pause" -> MediaCommand.Pause
        "seek" -> MediaCommand.SeekTo(positionMs)
        "volume" -> MediaCommand.SetVolume(volume)
        "close" -> MediaCommand.Close
        else -> null
    }
}
