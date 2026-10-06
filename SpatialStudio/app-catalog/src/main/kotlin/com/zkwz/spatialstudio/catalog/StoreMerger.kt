package com.zkwz.spatialstudio.catalog

/**
 * Merges AppStream components with ARM package names, installed launchers and
 * curated compatibility evidence into discover/installed store snapshots.
 *
 * Curated association is exact: packageName first, then launchable desktop-id.
 * Component IDs are not compared as desktop IDs. ARM membership never marks
 * an item verified.
 */
object StoreMerger {
    fun merge(
        components: List<StoreComponent>,
        armNames: Set<String>,
        launchers: List<AppEntry>,
        curated: List<AppEntry>,
        locale: String,
        generation: CatalogGeneration,
        catalogAvailable: Boolean = true,
        catalogError: String? = null,
        presentations: List<StorePresentation> = emptyList(),
        installedVersions: Map<String, String> = emptyMap(),
        clientVersion: String = "",
        recommendationOrder: List<String> = emptyList(),
        openPolicies: List<StoreOpenPolicy> = emptyList(),
    ): StoreCatalogSnapshot {
        val launchersByDesktop = LinkedHashMap<String, AppEntry>()
        for (launcher in launchers) {
            launchersByDesktop[launcher.desktopId] = launcher
        }
        val discover = ArrayList<StoreItemSnapshot>()
        for (component in components) {
            if (component.type != "desktop-application") continue
            val missingArm = component.packageNames.isEmpty() ||
                component.packageNames.any { it !in armNames }
            if (missingArm) continue
            val launchables = launchableIds(component)
            val desktopId = launchables.first()
            val launcher = launchables.firstNotNullOfOrNull { launchersByDesktop[it] }
            val curatedHit = findCurated(curated, launchables, component.packageNames)
            discover += toDiscoverItem(
                component = component,
                locale = locale,
                generation = generation,
                desktopId = desktopId,
                launcher = launcher,
                curated = curatedHit,
            )
        }
        val installed = ArrayList<StoreItemSnapshot>()
        for (launcher in launchers) {
            if (launcher.hidden || launcher.noDisplay) continue
            val component = components.firstOrNull { launcher.desktopId in it.launchableDesktopIds }
            // Suite ownership does not give an unrelated entry another app's policy.
            val curatedHit = curated.firstOrNull { it.desktopId == launcher.desktopId }
            installed += toInstalledItem(
                launcher = launcher,
                component = component,
                curated = curatedHit,
                locale = locale,
                generation = generation,
            )
        }
        val display = presentations.associateBy(StorePresentation::desktopId)
        val policies = openPolicies.associateBy(StoreOpenPolicy::desktopId)
        fun present(item: StoreItemSnapshot): StoreItemSnapshot {
            val openFromCenter = policies[item.desktopId]?.takeIf { it.packageName in item.packageNames }
                ?.openFromCenter ?: true
            val copy = display[item.desktopId]?.takeIf { it.packageName in item.packageNames }
            val actualVersion = if (item.installed) item.packageNames.mapNotNull(installedVersions::get).distinct().singleOrNull() else null
            val validation = if (item.installed && item.validation == ValidationStatus.VERIFIED &&
                copy != null && actualVersion != copy.version &&
                curated.any { it.desktopId == item.desktopId && it.validation == ValidationStatus.VERIFIED }
            ) ValidationStatus.UNVERIFIED else item.validation
            return item.copy(summary = copy?.summary ?: item.summary,
                openFromCenter = openFromCenter,
                launchable = item.launchable && openFromCenter,
                action = if (!openFromCenter && item.action == StoreAction.OPEN) StoreAction.NONE else item.action,
                validation = validation,
                description = copy?.description?.trim() ?: item.description,
                version = actualVersion ?: copy?.version,
                usageInstructions = copy?.usageInstructions?.trim().orEmpty())
        }
        return StoreCatalogSnapshot(
            generation = generation,
            discover = discover.map(::present),
            installed = installed.map(::present),
            catalogAvailable = catalogAvailable,
            catalogError = catalogError,
            clientVersion = clientVersion,
            recommendationOrder = recommendationOrder,
        )
    }

    internal fun findCurated(
        curated: List<AppEntry>,
        launchableDesktopIds: Set<String>,
        packageNames: Set<String>,
    ): AppEntry? {
        if (packageNames.isNotEmpty()) {
            curated.firstOrNull { entry ->
                val pkg = entry.packageName ?: return@firstOrNull false
                pkg in packageNames
            }?.let { return it }
        }
        if (launchableDesktopIds.isEmpty()) return null
        return curated.firstOrNull { it.desktopId in launchableDesktopIds }
    }

    private fun toDiscoverItem(
        component: StoreComponent,
        locale: String,
        generation: CatalogGeneration,
        desktopId: String,
        launcher: AppEntry?,
        curated: AppEntry?,
    ): StoreItemSnapshot {
        val validation = curated?.validation ?: ValidationStatus.UNVERIFIED
        val backend = curated?.backend ?: BackendPolicy.AUTO
        val disabledReason = disabledReason(validation, backend)
        val installed = launcher != null
        val launchable = installed && disabledReason == null
        val installable = !installed && disabledReason == null
        val action = when {
            disabledReason != null -> StoreAction.NONE
            launchable -> StoreAction.OPEN
            installable -> StoreAction.INSTALL
            else -> StoreAction.NONE
        }
        val names = component.names.values.values.toSet()
        val keywords = component.keywordsByLang.values.flatten().toSet()
        val identityFromCurated = curated != null &&
            curated.desktopId in launchableIds(component)
        return StoreItemSnapshot(
            id = discoverId(component),
            componentId = component.componentId,
            appId = if (identityFromCurated) curated!!.appId else component.componentId.removeSuffix(".desktop"),
            desktopId = launcher?.desktopId ?: if (identityFromCurated) curated!!.desktopId else desktopId,
            packageNames = component.packageNames,
            name = component.names.resolve(locale).ifEmpty { component.componentId },
            summary = component.summaries.resolve(locale),
            description = component.descriptionHtml.resolve(locale),
            storeCategory = StoreCategory.map(component.categories),
            iconRefs = component.iconRefs,
            validation = validation,
            backend = backend,
            installed = installed,
            launchable = launchable,
            installable = installable,
            action = action,
            disabledReason = disabledReason,
            availabilityReason = null,
            homepage = component.homepage,
            license = component.license,
            generation = generation,
            localizedNames = names,
            keywords = keywords,
        )
    }

    private fun toInstalledItem(
        launcher: AppEntry,
        component: StoreComponent?,
        curated: AppEntry?,
        locale: String,
        generation: CatalogGeneration,
    ): StoreItemSnapshot {
        val validation = curated?.validation ?: launcher.validation
        val backend = curated?.backend ?: launcher.backend
        val disabledReason = disabledReason(validation, backend)
        val launchable = disabledReason == null
        val packages = component?.packageNames ?: setOfNotNull(launcher.packageName)
        val names = buildSet {
            add(launcher.name)
            if (component != null) addAll(component.names.values.values)
        }
        val keywords = component?.keywordsByLang?.values?.flatten()?.toSet().orEmpty()
        val categories = curated?.takeIf { it.packageName == launcher.packageName }?.categories?.takeIf { it.isNotEmpty() } ?: component?.categories ?: launcher.categories
        return StoreItemSnapshot(
            id = "launcher:${launcher.desktopId}",
            componentId = component?.componentId,
            appId = launcher.appId,
            desktopId = launcher.desktopId,
            packageNames = packages,
            name = launcher.name,
            summary = component?.summaries?.resolve(locale)?.ifEmpty { launcher.comment } ?: launcher.comment,
            description = component?.descriptionHtml?.resolve(locale).orEmpty(),
            storeCategory = StoreCategory.map(categories),
            iconRefs = component?.iconRefs.orEmpty() + listOfNotNull(
                launcher.icon.takeIf { it.isNotBlank() }?.let {
                    IconRef(if (it.startsWith("/")) IconKind.LOCAL else IconKind.STOCK, "", it, 0, 0)
                },
            ),
            validation = validation,
            backend = backend,
            installed = true,
            launchable = launchable,
            installable = false,
            action = if (launchable) StoreAction.OPEN else StoreAction.NONE,
            disabledReason = disabledReason,
            availabilityReason = null,
            homepage = component?.homepage,
            license = component?.license,
            generation = generation,
            localizedNames = names,
            keywords = keywords,
        )
    }

    private fun disabledReason(validation: ValidationStatus, backend: BackendPolicy): String? = when {
        validation == ValidationStatus.INCOMPATIBLE -> "incompatible"
        backend == BackendPolicy.XWAYLAND_REQUIRED -> "xwayland-required"
        backend == BackendPolicy.UNSUPPORTED -> "unsupported"
        else -> null
    }

    internal fun discoverId(component: StoreComponent): String =
        "as:${component.origin}:${component.componentId}:${component.packageNames.sorted().joinToString(",")}"

    private fun launchableIds(component: StoreComponent): Set<String> {
        if (component.launchableDesktopIds.isNotEmpty()) return component.launchableDesktopIds
        return setOf(desktopIdFrom(component.componentId))
    }

    private fun desktopIdFrom(componentId: String): String =
        if (componentId.endsWith(".desktop")) componentId else "$componentId.desktop"
}
