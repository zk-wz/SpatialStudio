package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONObject

/** Host-private verified patch files. The Guest cannot supply an asset path or active index. */
class EnvironmentPayload(private val directory: File) {
    private val index = File(directory, "active.json")
    fun activate(id: String, sha256: String) {
        patchVersion(id); require(sha256.matches(Regex("[a-f0-9]{64}")))
        val name = "$id-$sha256"
        val list = if (index.isFile && index.length() <= 32768) JSONObject(index.readText()).getJSONArray("paths") else JSONArray()
        val paths = (0 until list.length()).map(list::getString).filter { it != name } + name
        directory.mkdirs()
        val temporary = File(directory, "active.json.partial")
        temporary.writeText(JSONObject().put("paths", JSONArray(paths)).toString())
        Files.move(temporary.toPath(), index.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
    fun directory(id: String, sha256: String): File {
        patchVersion(id); require(sha256.matches(Regex("[a-f0-9]{64}")))
        return File(directory, "$id-$sha256")
    }
    fun open(name: String): InputStream = file(name).inputStream()
    fun file(name: String): File {
        require(name.isNotEmpty() && !name.startsWith('/') && name.split('/').none { it in setOf("", ".", "..") })
        if (!index.exists()) throw java.io.FileNotFoundException("Environment payload is not activated")
        require(index.isFile && index.length() <= 32768)
        val paths = JSONObject(index.readText()).getJSONArray("paths")
        require(paths.length() in 1..128)
        for (i in paths.length() - 1 downTo 0) {
            val path = paths.getString(i)
            require(path.matches(Regex("(?:wine-)?[0-9]{6}(?:-[1-9][0-9]*)?-[a-f0-9]{64}")))
            val base = File(directory, "$path/payload")
            val file = File(base, name)
            require(file.canonicalFile.toPath().startsWith(base.canonicalFile.toPath()))
            var parent: File? = file
            while (parent != null && parent != directory) {
                require(!Files.isSymbolicLink(parent.toPath())); parent = parent.parentFile
            }
            if (Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return file
        }
        throw java.io.FileNotFoundException("Environment component unavailable")
    }
}
