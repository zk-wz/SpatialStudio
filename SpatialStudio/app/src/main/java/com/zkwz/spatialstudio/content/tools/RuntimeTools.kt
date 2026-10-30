package com.zkwz.spatialstudio.content.tools

import kotlinx.coroutines.CoroutineScope

class RuntimeTools(
    scope: CoroutineScope,
    installRootfs: suspend () -> com.zkwz.spatialstudio.rootfs.InstallOutcome,
    refreshAfterInstall: suspend () -> Unit,
    prepareApplications: suspend () -> Unit = {},
) {
    val rootfsInstall = RootfsInstallWorkflow(scope, installRootfs, refreshAfterInstall, prepare = prepareApplications)
}
