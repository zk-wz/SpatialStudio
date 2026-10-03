package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.nio.file.Files

/** A compatibility shim must not create an unowned file in a future package's namespace. */
internal fun stagePackageShim(root: File, relative: String, packageName: String, body: String, backup: File): Boolean {
    val target=File(root,relative)
    val db=File(root,"var/lib/pacman/local")
    val owned=db.listFiles().orEmpty().any { dir ->
        if (!dir.isDirectory || !dir.name.startsWith("$packageName-")) return@any false
        val desc=File(dir,"desc");val files=File(dir,"files")
        if (!desc.isFile || !files.isFile || desc.length()>1024*1024 || files.length()>16*1024*1024) return@any false
        val lines=desc.readLines();val index=lines.indexOf("%NAME%")
        index>=0 && lines.getOrNull(index+1)==packageName && files.useLines { it.any { path -> path==relative } }
    }
    if (!owned) {
        // Migrate only our exact legacy shim; arbitrary user files remain intact and cause a real conflict.
        if (target.isFile && !Files.isSymbolicLink(target.toPath()) && target.length()==body.toByteArray().size.toLong() && target.readText()==body) {
            check(target.delete())
        }
        return false
    }
    if (target.isFile && !Files.isSymbolicLink(target.toPath()) && target.length()>4096 && !backup.exists()) {
        backup.parentFile?.mkdirs();target.copyTo(backup,overwrite=false)
    }
    target.parentFile?.mkdirs()
    Files.deleteIfExists(target.toPath())
    target.writeText(body);check(target.setExecutable(true,false))
    return true
}
