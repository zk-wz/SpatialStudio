package com.zkwz.spatialstudio.download

import java.io.File
import java.io.InputStream

/** Optional, untrusted shared storage. Publication failures must not discard a verified download. */
interface WritableArtifactCache {
    /** Covers acquisition and publication, so local maintenance can refuse active transfers. */
    fun beginUse()
    fun endUse()
    fun open(artifact: Artifact, active: () -> Unit): InputStream?
    fun publish(artifact: Artifact, file: File, active: () -> Unit, progress: (TransferProgress) -> Unit)
}
