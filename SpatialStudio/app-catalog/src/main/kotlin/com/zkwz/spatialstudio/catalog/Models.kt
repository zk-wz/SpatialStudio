package com.zkwz.spatialstudio.catalog

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Where an [AppEntry] came from. AUR is never a source for the store. */
enum class AppSource { BUILTIN, CURATED, DISCOVERED, USER }

enum class BackendPolicy {
    HOST_MEDIA, HOST_FILES, HOST_TRANSLATION, NATIVE_WAYLAND, XWAYLAND_REQUIRED, AUTO, UNSUPPORTED;

    val isHostApplication get() = this == HOST_MEDIA || this == HOST_FILES || this == HOST_TRANSLATION
}

enum class ValidationStatus { VERIFIED, UNVERIFIED, INCOMPATIBLE }

/**
 * Launchable application card. Distinct from [PackageRecord] (one package may
 * provide zero or more GUI apps) and from [LaunchInstance] (one running try).
 */
data class AppEntry(
    val appId: String,
    val desktopId: String,
    val source: AppSource,
    val name: String,
    val comment: String,
    val icon: String,
    val argv: List<String>,
    val workingDir: String?,
    val env: Map<String, String>,
    val terminal: Boolean,
    val backend: BackendPolicy,
    val validation: ValidationStatus,
    val multiInstance: Boolean,
    val backgroundAllowed: Boolean,
    val packageName: String?,
    val categories: List<String>,
    val noDisplay: Boolean,
    val hidden: Boolean,
    val tryExec: String?,
    val schemaVersion: Int = 2,
    val managedAppImage: Boolean = false,
    val appImageVersion: String? = null,
)

/** ALPM package row. Not a launchable card. */
data class PackageRecord(
    val name: String,
    val version: String,
    val description: String,
    val installed: Boolean,
    val sizeBytes: Long,
    val desktopIds: List<String>,
)

data class LaunchInstance(
    val launchId: LaunchId,
    val appId: String,
    val windowIds: List<WindowId>,
    val guestPid: Int,
    val startedAtMs: Long,
    val backgroundAllowed: Boolean,
    val argv0: String,
)

data class CatalogSnapshot(
    val installed: List<AppEntry>,
    val discover: List<AppEntry>,
    val generation: Long,
)
