package com.zkwz.spatialstudio.files

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.util.Locale

data class FileEntry(val path: String, val name: String, val directory: Boolean, val size: Long = 0, val linkTarget: String? = null)
data class FileListing(val entries: List<FileEntry>, val writable: Boolean, val truncated: Boolean = false)

/** An explicitly authorized namespace, shared by pickers and the standalone file manager. */
class FileRepository(home: File, sharedStorage: List<File> = emptyList(), val homePath: String = "/home") {
    private data class Mount(val path: String, val root: File)
    private val mounts = buildList {
        require(!Files.isSymbolicLink(home.toPath()))
        add(Mount(homePath, home.canonicalFile))
        sharedStorage.map { it.canonicalFile }.distinct().let { shared ->
            shared.firstOrNull()?.let {
                add(Mount("/mnt/shared", it)); add(Mount("/sdcard", it)); add(Mount("/storage/self/primary", it))
            }
            shared.forEach { add(Mount(it.invariantSeparatorsPath, it)) }
        }
    }.distinctBy { it.path }

    fun normalize(input: String, current: String = homePath): String {
        require(input.isNotBlank() && input.length <= 4096 && input.none { it == '\u0000' || it == '\n' || it == '\r' })
        val expanded = when {
            input == "~" -> homePath
            input.startsWith("~/") -> homePath + input.drop(1)
            input.startsWith('/') -> input
            else -> "$current/$input"
        }
        val parts = ArrayList<String>()
        for (part in expanded.split('/')) when (part) {
            "", "." -> Unit
            ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
            else -> parts.add(part)
        }
        return "/" + parts.joinToString("/")
    }

    fun parent(path: String): String? = normalize(path).takeIf { it != "/" }?.substringBeforeLast('/')?.ifEmpty { "/" }
    private fun mount(path: String) = mounts.filter { path == it.path || path.startsWith(it.path + "/") }.maxByOrNull { it.path.length }

    /** Resolve every component without following links, even links back into an authorized root. */
    fun resolve(path: String): File {
        val normalized = normalize(path)
        val mount = requireNotNull(mount(normalized)) { "virtual or unavailable folder" }
        var target = mount.root.toPath()
        require(!Files.isSymbolicLink(target))
        for (part in normalized.removePrefix(mount.path).split('/').filter(String::isNotEmpty)) {
            target = target.resolve(part)
            require(!Files.isSymbolicLink(target)) { "symbolic link refused" }
        }
        val canonical = target.toFile().canonicalFile
        require(canonical.toPath().startsWith(mount.root.toPath()))
        return canonical
    }

    fun directory(path: String): File = resolve(openPath(path)).also { require(it.isDirectory && it.canRead()) }

    /** Follow links only for explicit opening, checking each hop against the authorized namespace. */
    fun openPath(input: String, current: String = homePath): String {
        require(input.isNotBlank() && input.length <= 4096 && input.none { it.isISOControl() })
        val absolute = when { input == "~" -> homePath; input.startsWith("~/") -> homePath + input.drop(1); input.startsWith('/') -> input; else -> "$current/$input" }
        val pending = java.util.ArrayDeque(absolute.split('/'))
        var at = "/"
        var hops = 0
        while (pending.isNotEmpty()) {
            val part = pending.removeFirst()
            if (part.isEmpty() || part == ".") continue
            if (part == "..") { at = parent(at) ?: "/"; continue }
            val candidate = at.trimEnd('/') + "/$part"
            val root = mount(candidate)
            if (root == null) {
                require(mounts.any { it.path.startsWith("$candidate/") }) { "link target outside available roots" }
                at = candidate; continue
            }
            val file = File(root.root, candidate.removePrefix(root.path).trimStart('/'))
            if (!Files.isSymbolicLink(file.toPath())) { at = candidate; continue }
            require(++hops <= 40) { "symbolic link loop" }
            val target = Files.readSymbolicLink(file.toPath()).toString()
            require(target.length <= 4096 && target.none { it.isISOControl() })
            val physicalTarget = target.removePrefix("/mnt/android")
            val physical = mounts.filter { physicalTarget == it.root.path || physicalTarget.startsWith(it.root.path + "/") }.maxByOrNull { it.root.path.length }
            val mapped = if (physical != null) physical.path + physicalTarget.removePrefix(physical.root.path) else target
            if (mapped.startsWith('/')) at = "/"
            mapped.split('/').asReversed().forEach(pending::addFirst)
        }
        if (mount(at) == null && mounts.any { it.path.startsWith(if (at == "/") "/" else "$at/") }) return at
        val file = resolve(at)
        require((file.isFile || file.isDirectory) && file.canRead()) { "unavailable link target" }
        return at
    }

    fun openEntry(path: String): FileEntry {
        val resolved = openPath(path)
        if (mount(resolved) == null) return FileEntry(resolved, resolved.substringAfterLast('/').ifEmpty { "/" }, true)
        val file = resolve(resolved)
        return FileEntry(resolved, file.name, file.isDirectory, if (file.isFile) file.length() else 0)
    }
    fun pathFor(file: File): String {
        val nominal = file.absoluteFile.toPath().normalize()
        val canonical = file.canonicalFile
        val mount = mounts.firstOrNull { nominal.startsWith(it.root.toPath()) }
            ?: throw IllegalArgumentException("outside available roots")
        val suffix = nominal.toFile().relativeTo(mount.root).invariantSeparatorsPath
        val path = mount.path + if (suffix.isEmpty()) "" else "/$suffix"
        require(resolve(path) == canonical)
        return path
    }

    /** Transport metadata only; consumers must resolve and validate before actual access. No filesystem I/O. */
    fun relativeTransport(path: String, base: File): String {
        val normalized = normalize(path)
        val source = requireNotNull(mount(normalized))
        return File(source.root, normalized.removePrefix(source.path).trimStart('/')).relativeTo(base).invariantSeparatorsPath
    }

    fun list(path: String, extensions: Set<String>? = null, showHidden: Boolean = false, limit: Int = 1000): FileListing {
        require(limit in 1..5000)
        val normalized = normalize(path)
        if (mount(normalized) == null) {
            val prefix = if (normalized == "/") "/" else "$normalized/"
            val children = mounts.filter { it.path.startsWith(prefix) }.map { it.path.removePrefix(prefix).substringBefore('/') }.distinct()
            require(children.isNotEmpty()) { "unavailable folder" }
            return FileListing(children.sortedWith(String.CASE_INSENSITIVE_ORDER).map { FileEntry(prefix + it, it, true) }, false)
        }
        val folder = directory(normalized)
        val entries = ArrayList<FileEntry>()
        var truncated = false
        Files.newDirectoryStream(folder.toPath()).use { paths ->
            for (child in paths) {
                val name = child.fileName.toString()
                if (!showHidden && name.startsWith('.')) continue
                if (Files.isSymbolicLink(child)) {
                    val entryPath = "${normalized.trimEnd('/')}/$name"
                    val target = runCatching { Files.readSymbolicLink(child).toString() }.getOrDefault("?")
                    val opened = runCatching { openEntry(entryPath) }.getOrNull()
                    if (extensions != null && opened?.directory != true && (opened == null || opened.name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in extensions)) continue
                    if (entries.size == limit) { truncated = true; break }
                    entries += FileEntry(entryPath, name, opened?.directory == true, linkTarget = target)
                    continue
                }
                val dir = Files.isDirectory(child, NOFOLLOW_LINKS)
                if (!dir && (!Files.isRegularFile(child, NOFOLLOW_LINKS) || (extensions != null && name.substringAfterLast('.', "").lowercase(Locale.ROOT) !in extensions))) continue
                if (entries.size == limit) { truncated = true; break }
                entries += FileEntry("${normalized.trimEnd('/')}/$name", name, dir, if (dir) 0 else Files.size(child))
            }
        }
        entries.sortWith(compareBy<FileEntry> { !it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        return FileListing(entries, folder.canWrite(), truncated)
    }

    fun target(path: String, name: String, extension: String? = null): File {
        require(name.none { it.isISOControl() })
        var value = name.trim()
        require(value.isNotEmpty() && value !in setOf(".", "..") && value.none { it == '/' || it == '\\' || it.isISOControl() })
        if (extension != null && !value.endsWith(".$extension", true)) value += ".$extension"
        require(value.toByteArray(Charsets.UTF_8).size <= 255)
        val parent = directory(path).also { require(it.canWrite()) }
        return File(parent, value).also(::validateTarget)
    }

    fun validateTarget(file: File) {
        require(resolve(pathFor(file.parentFile!!)) == file.parentFile!!.canonicalFile)
        val parent = file.parentFile!!.canonicalFile
        require(parent.isDirectory && parent.canWrite())
        require(!Files.isSymbolicLink(file.toPath()) && file.canonicalFile.parentFile == parent)
        require(!file.exists() || file.isFile || file.isDirectory)
    }

    private fun entryFile(path: String): File {
        val logical = normalize(path)
        val file = File(directory(checkNotNull(parent(logical))), logical.substringAfterLast('/'))
        require(mounts.none { it.root == file }) { "mount root is immutable" }
        return file
    }

    private fun mutableEntry(path: String, allowLink: Boolean = false): File = entryFile(path).also { file ->
        require(allowLink && Files.isSymbolicLink(file.toPath()) ||
            Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS) || Files.isDirectory(file.toPath(), NOFOLLOW_LINKS))
        require(file.parentFile!!.canWrite())
    }

    fun createFile(path: String, name: String) { Files.createFile(target(path, name).toPath()) }
    fun createDirectory(path: String, name: String) { Files.createDirectory(target(path, name).toPath()) }
    fun rename(path: String, name: String) {
        val source = mutableEntry(path)
        val destination = target(checkNotNull(parent(path)), name)
        require(!Files.exists(destination.toPath(), NOFOLLOW_LINKS))
        move(source, destination)
    }

    /** Confirmation belongs to the caller. Unlink links without traversing their targets. */
    fun delete(path: String) {
        val source = mutableEntry(path, allowLink = true)
        tree(source, allowLinks = true) // Check the whole bounded tree before the first mutation.
        val mount = requireNotNull(mounts.filter { source.toPath().startsWith(it.root.toPath()) }.maxByOrNull { it.root.path.length })
        val opened = ArrayList<SecureDirectoryStream<Path>>()
        Files.newDirectoryStream(checkNotNull(mount.root.toPath().parent)).use { stream ->
            val anchor = stream as? SecureDirectoryStream<Path> ?: error("secure directory operations unavailable")
            try {
                var parent = anchor.newDirectoryStream(mount.root.toPath().fileName, NOFOLLOW_LINKS).also(opened::add)
                val parts = mount.root.toPath().relativize(source.toPath()).toList()
                for (part in parts.dropLast(1)) parent = parent.newDirectoryStream(part, NOFOLLOW_LINKS).also(opened::add)
                var count = 0
                fun remove(directory: SecureDirectoryStream<Path>, name: Path, depth: Int) {
                    require(++count <= 10000 && depth < 32)
                    val attrs = requireNotNull(directory.getFileAttributeView(name, BasicFileAttributeView::class.java, NOFOLLOW_LINKS)).readAttributes()
                    require(attrs.isSymbolicLink || attrs.isDirectory || attrs.isRegularFile)
                    if (attrs.isDirectory) {
                        directory.newDirectoryStream(name, NOFOLLOW_LINKS).use { child ->
                            for (entry in child) remove(child, entry.fileName, depth + 1)
                        }
                        directory.deleteDirectory(name)
                    } else directory.deleteFile(name)
                }
                remove(parent, parts.last(), 0)
            } finally { opened.asReversed().forEach { it.close() } }
        }
    }

    fun transfer(path: String, directory: String, move: Boolean): String {
        val source = if (move) mutableEntry(path) else entryFile(path).also { require(!Files.isSymbolicLink(it.toPath())) }
        val folder = this.directory(directory)
        require(!folder.toPath().startsWith(source.toPath()))
        val destination = if (!move && Files.exists(File(folder, source.name).toPath(), NOFOLLOW_LINKS))
            copyTarget(source, directory, "Copy") else target(directory, source.name)
        require(!destination.toPath().startsWith(source.toPath()))
        require(!Files.exists(destination.toPath(), NOFOLLOW_LINKS))
        val tree = tree(source)
        if (move) {
            // A cross-filesystem move must be explicit failure, never a half-deleted source.
            move(source, destination)
            return normalize(directory).trimEnd('/') + "/" + destination.name
        }
        copyTree(source, destination, tree)
        return normalize(directory).trimEnd('/') + "/" + destination.name
    }

    /** Exclusive sibling copies preserve extensions and never replace an existing entry. */
    fun duplicate(path: String, suffix: String = "副本"): String {
        require(suffix.isNotBlank() && suffix.none { it == '/' || it == '\\' || it.isISOControl() })
        val source = mutableEntry(path)
        val folder = checkNotNull(parent(path))
        val destination = copyTarget(source, folder, suffix)
        copyTree(source, destination, tree(source))
        return folder.trimEnd('/') + "/" + destination.name
    }

    private fun copyTarget(source: File, folder: String, suffix: String): File {
        val dot = if (source.isFile) source.name.lastIndexOf('.').takeIf { it > 0 } ?: source.name.length else source.name.length
        val base = source.name.take(dot)
        val extension = source.name.drop(dot)
        val parent = directory(folder)
        val destination = (1..1000).asSequence().map { index ->
            File(parent, "$base - $suffix${if (index == 1) "" else " ($index)"}$extension")
        }.firstOrNull { !Files.exists(it.toPath(), NOFOLLOW_LINKS) } ?: error("copy names exhausted")
        return target(folder, destination.name)
    }

    private fun copyTree(source: File, destination: File, tree: List<File>) {
        val created = ArrayList<File>()
        try {
            for (file in tree) {
                val out = if (file == source) destination else File(destination, file.relativeTo(source).path)
                if (file.isDirectory) Files.createDirectory(out.toPath()) else Files.copy(file.toPath(), out.toPath())
                created += out
            }
        } catch (failure: Exception) {
            created.asReversed().forEach { runCatching { Files.deleteIfExists(it.toPath()) } }
            throw failure
        }
    }

    /** Android forbids getFileStore. renameat via secure streams is atomic and reports EXDEV itself. */
    private fun move(source: File, destination: File) {
        val opened = ArrayList<SecureDirectoryStream<Path>>()
        fun parent(file: File): SecureDirectoryStream<Path> {
            val root = requireNotNull(mounts.map { it.root }.filter { file.toPath().startsWith(it.toPath()) }.maxByOrNull { it.path.length })
            val stream = Files.newDirectoryStream(checkNotNull(root.toPath().parent))
            val anchor = stream as? SecureDirectoryStream<Path> ?: run { stream.close(); error("secure directory operations unavailable") }
            opened += anchor
            var directory = anchor.newDirectoryStream(root.toPath().fileName, NOFOLLOW_LINKS).also(opened::add)
            for (part in root.toPath().relativize(file.toPath()).toList().dropLast(1))
                directory = directory.newDirectoryStream(part, NOFOLLOW_LINKS).also(opened::add)
            return directory
        }
        try {
            val from = parent(source)
            val to = parent(destination)
            val target = destination.toPath().fileName
            val existing = try { to.getFileAttributeView(target, BasicFileAttributeView::class.java, NOFOLLOW_LINKS)?.readAttributes() }
                catch (_: java.nio.file.NoSuchFileException) { null }
            require(existing == null)
            from.move(source.toPath().fileName, to, target)
        } finally { opened.asReversed().forEach { it.close() } }
    }

    private fun tree(source: File, allowLinks: Boolean = false): List<File> {
        val entries = ArrayList<File>()
        Files.walk(source.toPath(), 32).use { paths ->
            val iterator = paths.iterator()
            while (iterator.hasNext()) {
                val path = iterator.next()
                val link = Files.isSymbolicLink(path)
                require(entries.size < 10000 && (allowLinks || !link))
                require(allowLinks && link || Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.isDirectory(path, NOFOLLOW_LINKS))
                require(source == path.toFile() || source.isDirectory && path.startsWith(source.toPath()))
                // Refuse a truncated traversal before any mutation.
                require(!Files.isDirectory(path, NOFOLLOW_LINKS) || path.nameCount - source.toPath().nameCount < 32)
                entries += path.toFile()
            }
        }
        return entries
    }
}
