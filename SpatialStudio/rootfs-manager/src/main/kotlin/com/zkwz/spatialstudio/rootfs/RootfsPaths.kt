package com.zkwz.spatialstudio.rootfs

import java.io.File

/**
 * On-device data layout. Base system and user data are separated so the
 * immutable rootfs can be rebuilt without touching user files.
 */
data class RootfsPaths(
    /** filesDir/linux */
    val base: File,
) {
    /** sibling staging dir; extraction target before the atomic switch */
    val staging: File get() = File(base, "staging")
    /** runtime sockets/output (bound into the guest as /run/spatialdesktop) */
    val runtime: File get() = File(base, "runtime")
    /** user home, bound into the guest as /home/spatialdesktop */
    val home: File get() = File(base, "home")
    /** persisted rootfs state (atomic writes) */
    val stateFile: File get() = File(base, "rootfs-state.json")

    fun rootfsDir(version: String): File = File(base, "$version/rootfs")

    /** Old version parked here while the staging tree swaps in. */
    fun backupDir(version: String): File = File(base, "backup-$version")
    fun ensureDirs() {
        base.mkdirs()
        runtime.mkdirs()
        home.mkdirs()
    }
}
