package com.zkwz.spatialstudio.platform

import android.content.Context
import com.zkwz.spatialstudio.download.Artifact
import java.io.InputStream

/** Published builds do not consume Debug preload APKs. */
internal object SharedEnvironmentArtifacts {
    @Suppress("UNUSED_PARAMETER")
    fun open(context: Context, artifact: Artifact): InputStream? = null
}
