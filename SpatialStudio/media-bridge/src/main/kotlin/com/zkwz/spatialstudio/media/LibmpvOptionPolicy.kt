package com.zkwz.spatialstudio.media

/** Product-owned presets. Arbitrary user scripts and raw mpv options are intentionally excluded. */
object LibmpvOptionPolicy {
    val baseOptions: Map<String, String> = linkedMapOf(
        "config" to "no",
        // Script-related options do not exist in the build with Lua/JS/C plugins disabled.
        "access-references" to "no",
        "autoload-files" to "no",
        "terminal" to "no",
        "msg-level" to "all=no",
        "vo" to "gpu",
        "gpu-api" to "opengl",
        "gpu-context" to "android",
        "hwdec" to "mediacodec",
        "ao" to "audiotrack,opensles",
        "keep-open" to "yes",
        "idle" to "yes",
        "force-window" to "no",
        "audio-display" to "no",
    )

    fun qualityOptions(preset: MediaQualityPreset): Map<String, String> = when (preset) {
        MediaQualityPreset.PERFORMANCE -> mapOf(
            "scale" to "bilinear",
            "cscale" to "bilinear",
            "dscale" to "bilinear",
            "deband" to "no",
            "interpolation" to "no",
        )
        MediaQualityPreset.BALANCED -> mapOf(
            "scale" to "spline36",
            "cscale" to "bilinear",
            "dscale" to "mitchell",
            "deband" to "no",
            "interpolation" to "no",
        )
        MediaQualityPreset.QUALITY -> mapOf(
            "scale" to "ewa_lanczos",
            "cscale" to "ewa_lanczos",
            "dscale" to "mitchell",
            "deband" to "yes",
            "interpolation" to "no",
        )
    }
}
