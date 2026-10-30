package com.zkwz.spatialstudio.catalog

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Where an [AppEntry] came from. AUR is never a source for the store. */
enum class AppSource { BUILTIN, CURATED, DISCOVERED, USER }

enum class BackendPolicy { HOST_MEDIA, HOST_FILES, NATIVE_WAYLAND, XWAYLAND_REQUIRED, AUTO, UNSUPPORTED }

enum class ValidationStatus { VERIFIED, UNVERIFIED, INCOMPATIBLE }

/**
 * How an Android/PICO Back action is routed while this guest application owns
 * the focused Linux window. Wayland has no handled/unhandled reply for input,
 * so application handling must be declared instead of guessed at runtime.
 */
enum class BackBehavior(val wireValue: String) {
    /** No guest Back contract: keep the containing PICO/Android fallback. */
    PICO_SYSTEM("pico-system"),

    /** The application exposes history navigation through Alt+Left. */
    HISTORY_ALT_LEFT("history-alt-left"),

    /** The application consumes the standard Linux Browser Back key. */
    HISTORY_BROWSER_BACK("history-browser-back");

    companion object {
        fun fromWireValue(value: String?): BackBehavior =
            entries.firstOrNull { it.wireValue == value?.lowercase() } ?: PICO_SYSTEM

        /** Preserve absence so a lower-priority capability source can still apply. */
        fun fromOptionalWireValue(value: String?): BackBehavior? =
            entries.firstOrNull { it.wireValue == value?.lowercase() }
    }
}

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
    /** Explicit per-entry override; null lets the shared capability registry decide. */
    val backBehavior: BackBehavior? = null,
    val schemaVersion: Int = 2,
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
