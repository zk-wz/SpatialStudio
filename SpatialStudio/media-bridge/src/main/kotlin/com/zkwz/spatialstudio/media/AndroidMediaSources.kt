package com.zkwz.spatialstudio.media

import android.content.Context
import android.os.Environment
import android.os.storage.StorageManager

/** Mounted shared storage only; Android's actual UID permissions still gate every file open. */
fun androidMediaSources(context: Context): MediaSourceAccess {
    val volumes = context.getSystemService(StorageManager::class.java)?.storageVolumes.orEmpty()
        .mapNotNull { it.directory }
    return MediaSourceAccess(context.filesDir, (listOf(Environment.getExternalStorageDirectory()) + volumes).distinct())
}
