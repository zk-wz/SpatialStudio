package com.zkwz.spatialstudio.media

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager

interface GuestMediaHomeProvider { val guestHomeDirectory: java.io.File?; val guestHomePath: String }

/** Mounted shared storage only; Android's actual UID permissions still gate every file open. */
fun androidMediaSources(context: Context): MediaSourceAccess {
    val volumes = context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty()
        .mapNotNull { it.directory }
    val provider = context.applicationContext as? GuestMediaHomeProvider
    val home = provider?.guestHomeDirectory
        ?: java.io.File(context.filesDir, "linux/home")
    return MediaSourceAccess(context.filesDir, (listOf(Environment.getExternalStorageDirectory()) + volumes).distinct(), home, provider?.guestHomePath ?: "/home")
}
