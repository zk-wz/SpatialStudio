package com.zkwz.spatialstudio.runtime.api

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** The passwd database owns user identity. The host uses one account snapshot per session. */
data class GuestAccount(val name: String, val uid: Int, val gid: Int, val home: String, val shell: String) {
    val environment: Map<String, String> get() = mapOf("USER" to name, "LOGNAME" to name, "HOME" to home, "SHELL" to shell)

    fun hostHome(root: File, homes: File): File = when {
        home == "/home" -> homes
        home.startsWith("/home/") -> File(homes, home.removePrefix("/home/"))
        else -> File(root, home.trimStart('/'))
    }

    companion object {
        const val USER_UID = 1000
        const val INITIAL_GID = 1000
        fun read(root: File): GuestAccount? {
            val passwd = File(root, "etc/passwd")
            if (!Files.exists(passwd.toPath(), LinkOption.NOFOLLOW_LINKS)) return null
            check(Files.isRegularFile(passwd.toPath(), LinkOption.NOFOLLOW_LINKS)) { "invalid passwd file" }
            var account: GuestAccount? = null
            var duplicate = false
            passwd.forEachLine { line ->
                val fields = line.split(':')
                if (fields.getOrNull(2)?.toIntOrNull() != USER_UID) return@forEachLine
                check(fields.size == 7) { "invalid ordinary user passwd entry" }
                if (account != null) duplicate = true
                account = GuestAccount(fields[0], USER_UID, fields[3].toInt(), fields[5], fields[6])
            }
            return if (duplicate) null else account
        }
    }
}
