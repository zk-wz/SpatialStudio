package com.zkwz.spatialstudio.platform

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.AssetManager
import com.zkwz.spatialstudio.download.Artifact
import java.io.IOException
import java.io.InputStream
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.diagnostics.Events

/** Read installed public assets in our own process; never start the cache package. */
internal object SharedEnvironmentArtifacts {
    const val allowNetwork = true

    fun available(context: Context): Boolean = try {
        context.packageManager.getApplicationInfo("com.zkwz.spatialstudio.debugcache", 0)
        true
    } catch (_: PackageManager.NameNotFoundException) { false }

    fun open(context: Context, artifact: Artifact): InputStream? = try {
        context.packageManager.getResourcesForApplication("com.zkwz.spatialstudio.debugcache").assets
            .open("archives/" + artifact.sha256 + ".artifact", AssetManager.ACCESS_STREAMING)
    } catch (_: PackageManager.NameNotFoundException) { unavailable(artifact, "package_unavailable")
    } catch (_: IOException) { unavailable(artifact, "archive_unavailable")
    } catch (_: SecurityException) { unavailable(artifact, "read_denied")
    } catch (_: IllegalArgumentException) { unavailable(artifact, "resource_unavailable") }

    private fun unavailable(artifact: Artifact, reason: String): InputStream? {
        StructuredLog.event(LogLevel.DEBUG, Component.ROOTFS_MANAGER, Events.ENVIRONMENT_SHARED_CACHE,
            result = "unavailable", fields = mapOf("reason" to reason, "artifact_sha256" to artifact.sha256))
        return null
    }
}
