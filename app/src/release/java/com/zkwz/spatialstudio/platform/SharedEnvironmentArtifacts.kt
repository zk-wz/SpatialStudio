package com.zkwz.spatialstudio.platform

import android.content.Context
import com.zkwz.spatialstudio.download.Artifact
import java.io.InputStream

/** Shared writable storage is injected separately; published builds do not consume Debug preload APKs. */
internal object SharedEnvironmentArtifacts {
    const val allowNetwork = true
    @Suppress("UNUSED_PARAMETER")
    fun available(context: Context): Boolean = false
    @Suppress("UNUSED_PARAMETER")
    fun open(context: Context, artifact: Artifact): InputStream? = null
}
