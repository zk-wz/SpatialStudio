package com.zkwz.spatialstudio.content.tools

import kotlinx.coroutines.CoroutineScope

class RuntimeTools(
    scope: CoroutineScope,
    downloadImage: (com.zkwz.spatialstudio.rootfs.InitializationReporter) -> Unit,
    installRootfs: suspend (com.zkwz.spatialstudio.rootfs.InitializationReporter) -> com.zkwz.spatialstudio.rootfs.InstallOutcome,
    refreshAfterInstall: suspend () -> Unit,
    prepareApplications: suspend (com.zkwz.spatialstudio.rootfs.InitializationReporter) -> Unit = {},
    progressPlan: () -> List<com.zkwz.spatialstudio.rootfs.InitializationSegment> = { emptyList() },
    clearApplicationData: () -> Boolean,
    prepareOwnsOverlay: Boolean = false,
    validateEnvironment: suspend () -> Unit = {},
    checkEnvironmentUpdate: suspend () -> PendingEnvironmentUpdate? = { null },
    validateExistingEnvironment: suspend (String) -> Unit = {},
) {
    val rootfsInstall = RootfsInstallWorkflow(scope, installRootfs, refreshAfterInstall, prepare = prepareApplications,
        progressPlan = progressPlan, prepareOwnsOverlay = prepareOwnsOverlay, validateCompletion = validateEnvironment,
        checkForUpdate = checkEnvironmentUpdate, validateExisting = validateExistingEnvironment, downloadImage = downloadImage)
    val environmentRecovery = EnvironmentRecoveryWorkflow(scope, rootfsInstall, clearApplicationData)
}
