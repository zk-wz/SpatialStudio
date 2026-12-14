package com.zkwz.spatialstudio.rootfs

import com.zkwz.spatialstudio.runtime.api.GuestAccount
import org.apache.commons.codec.digest.Sha2Crypt
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption

/** Only salted hashes are retained across the asynchronous first install. */
class NewGuestAccount private constructor(val name: String, private val userHash: String, private val rootHash: String) {
    companion object {
        fun validName(name: String) = name.matches(Regex("[A-Za-z0-9]+"))
        fun create(name: String, password: String): NewGuestAccount {
            require(validName(name))
            fun hash() = Sha2Crypt.sha512Crypt(password.toByteArray(Charsets.UTF_8))
            return NewGuestAccount(name, hash(), hash())
        }
    }

    internal fun install(root: File, homes: File) {
        val etc = File(root, "etc")
        val passwd = File(etc, "passwd")
        val fields = passwd.readLines().filter(String::isNotEmpty).map { it.split(':') }
        val old = fields.filter { it.getOrNull(2) == GuestAccount.USER_UID.toString() }.map { it.first() }.toSet()
        check(fields.none { it.first() == name && it.first() !in old }) { "Username already exists in the system" }
        val account = GuestAccount(name, GuestAccount.USER_UID, GuestAccount.INITIAL_GID, "/home/$name", "/bin/bash")
        rewrite(passwd, fields.filterNot { it.first() in old }.map { it.joinToString(":") } +
            "$name:x:${account.uid}:${account.gid}::${account.home}:${account.shell}")
        val group = File(etc, "group")
        val oldGroups = group.readLines().filter(String::isNotEmpty).map { it.split(':') }
        val primary = oldGroups.filter { it.getOrNull(2) == account.gid.toString() }.map { it.first() }.toSet()
        check(oldGroups.none { it.first() == name && it.first() !in primary }) { "Username conflicts with a system group" }
        val device = setOf("video", "render", "input", "audio")
        rewrite(group, oldGroups.filterNot { it.first() in primary }.map { row ->
            val existingMembers = row.getOrElse(3) { "" }.split(',')
            val members = existingMembers.filter { it.isNotEmpty() && it !in old }.toMutableSet()
            if (row.first() in device || existingMembers.any { it in old }) members.add(name)
            row.take(3).joinToString(":") + ":" + members.joinToString(",")
        } + "$name:x:${account.gid}:")
        val shadow = File(etc, "shadow")
        rewrite(shadow, shadow.readLines().filter { it.isNotEmpty() && it.substringBefore(':') !in (old + "root") } +
            listOf("root:$rootHash::0:99999:7:::\n", "$name:$userHash::0:99999:7:::").map(String::trimEnd))
        val gshadow = File(etc, "gshadow")
        if (gshadow.isFile) rewrite(gshadow, gshadow.readLines().filter { it.isNotEmpty() && it.substringBefore(':') !in primary }.map { line ->
            val row = line.split(':')
            if (row.size != 4) line else {
                val existingMembers = row[3].split(',')
                val members = existingMembers.filter { it.isNotEmpty() && it !in old }.toMutableSet()
                if (row[0] in device || existingMembers.any { it in old }) members.add(name)
                val admins = row[2].split(',').map { if (it in old) name else it }.distinct().joinToString(",")
                listOf(row[0], row[1], admins, members.joinToString(",")).joinToString(":")
            }
        } + "$name:!::")
        for (database in listOf("subuid", "subgid")) {
            val file = File(etc, database)
            if (file.isFile) rewrite(file, file.readLines().filter(String::isNotEmpty).map { line ->
                if (line.substringBefore(':') in old) name + ":" + line.substringAfter(':') else line
            })
        }
        val home = account.hostHome(root, homes)
        home.mkdirs()
        File(etc, "skel").takeIf(File::isDirectory)?.copyRecursively(home, overwrite = false)
        for (directory in listOf("Desktop", "Documents", "Downloads", "Music", "Pictures", "Videos", "Projects"))
            File(home, directory).mkdirs()
    }

    private fun rewrite(file: File, lines: List<String>) {
        check(Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) { "invalid account database" }
        val temporary = Files.createTempFile(requireNotNull(file.parentFile).toPath(), ".spatialstudio-account-", ".tmp")
        try {
            Files.copy(file.toPath(), temporary, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES)
            Files.write(temporary, lines.joinToString("\n", postfix = "\n").toByteArray(Charsets.UTF_8))
            Files.move(temporary, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(temporary) }
    }
}
