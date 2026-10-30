package com.zkwz.spatialstudio.catalog

/** Resolve only the exact selected desktop from a coherent, refreshed catalog. */
internal object StoreLaunchResolver {
    fun resolve(
        selection: StoreItemSnapshot,
        store: StoreCatalogSnapshot,
        catalog: CatalogSnapshot,
    ): AppEntry? {
        if (!selection.installed || !selection.launchable || selection.action != StoreAction.OPEN) return null
        val current = (store.installed + store.discover).singleOrNull { it.id == selection.id }
            ?: return null
        if (current.desktopId != selection.desktopId || current.packageNames != selection.packageNames ||
            current.source != selection.source || !current.installed ||
            !current.launchable || current.action != StoreAction.OPEN) return null
        val installed = store.installed.singleOrNull { it.desktopId == current.desktopId }
            ?: return null
        if (!installed.launchable || installed.action != StoreAction.OPEN) return null
        return catalog.installed.singleOrNull { it.desktopId == current.desktopId }
            ?.takeUnless { it.hidden || it.noDisplay || (it.argv.isEmpty() && !(it.source == AppSource.BUILTIN && it.backend in setOf(BackendPolicy.HOST_MEDIA, BackendPolicy.HOST_FILES))) }
    }
}
