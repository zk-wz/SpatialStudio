package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.media.MediaSourceAccess
import java.io.File

/** Translate only the session's known filesystem bindings; actual source policy is checked next. */
internal fun guestMediaSource(path: String, sources: MediaSourceAccess): File {
    require(path.startsWith('/') && path.length <= 4096 && '\u0000' !in path)
    require(File(path).toPath().normalize().toString() == path) { "noncanonical guest media path" }
    val home = sources.guestHomePath.trimEnd('/') + "/"
    val androidPrefix = "/mnt/android/"
    val shared = "/mnt/shared/"
    val source = when {
        path.startsWith(home) -> File(sources.homeRoot, path.removePrefix(home))
        path.startsWith(androidPrefix) -> File("/", path.removePrefix(androidPrefix))
        path.startsWith(shared) -> File(android.os.Environment.getExternalStorageDirectory(), path.removePrefix(shared))
        else -> File(path)
    }
    return sources.validate(source)
}
