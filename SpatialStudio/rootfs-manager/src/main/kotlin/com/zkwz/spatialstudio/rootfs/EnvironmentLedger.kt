package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import org.json.JSONObject

enum class EnvironmentVersionRejection {
    INTERRUPTED, UNSAFE_PATH, HOST_RECORD_MISSING, HOST_RECORD_INVALID,
    GUEST_VERSION_MISSING, GUEST_VERSION_INVALID, VERSION_UNKNOWN, RECORD_MISMATCH,
    IO_FAILURE, TARGET_NOT_REACHED,
}

data class EnvironmentAdmission(val version: String? = null, val rejection: EnvironmentVersionRejection? = null)
class EnvironmentVersionRejected(val reason: EnvironmentVersionRejection) : IllegalStateException(reason.name)

/** A pending transaction is deliberately not replayed or repaired after interruption. */
class EnvironmentLedger(private val host: File, private val root: File,
    private val capability: EnvironmentCapability = EnvironmentCapability.GENERAL) {
    companion object { private val versionFileLock = Any() }
    private var owned: Pair<String, String>? = null
    val interrupted: Boolean get() = pending.exists() && owned == null
    private val guest get() = File(root, "etc/spatialdesktop/.environment-version")
    private val pending get() = File(host.parentFile, host.name + ".pending")
    fun read(known: Set<String>): String? = inspect(known).version

    fun inspect(known: Set<String>? = null): EnvironmentAdmission {
        fun reject(reason: EnvironmentVersionRejection) = EnvironmentAdmission(rejection = reason)
        return try {
            if (interrupted) return reject(EnvironmentVersionRejection.INTERRUPTED)
            if (!safeGuestPath() || Files.isSymbolicLink(host.toPath()))
                return reject(EnvironmentVersionRejection.UNSAFE_PATH)
            if (!Files.isRegularFile(host.toPath(), LinkOption.NOFOLLOW_LINKS))
                return reject(EnvironmentVersionRejection.HOST_RECORD_MISSING)
            if (!Files.isRegularFile(guest.toPath(), LinkOption.NOFOLLOW_LINKS))
                return reject(EnvironmentVersionRejection.GUEST_VERSION_MISSING)
            val version = EnvironmentVersion.parseVersionFile(boundedRead(guest, 512), capability)?.value
                ?: return reject(EnvironmentVersionRejection.GUEST_VERSION_INVALID)
            if (known != null && version !in known) return reject(EnvironmentVersionRejection.VERSION_UNKNOWN)
            val hostBytes = boundedRead(host, 4096)
            if (hostBytes.size > 4096) return reject(EnvironmentVersionRejection.HOST_RECORD_INVALID)
            val recorded = try { JSONObject(hostBytes.toString(Charsets.UTF_8)).getString("version") }
                catch (_: Exception) { return reject(EnvironmentVersionRejection.HOST_RECORD_INVALID) }
            if (recorded != version) return reject(EnvironmentVersionRejection.RECORD_MISMATCH)
            EnvironmentAdmission(version = version)
        } catch (_: java.io.IOException) { reject(EnvironmentVersionRejection.IO_FAILURE)
        } catch (_: SecurityException) { reject(EnvironmentVersionRejection.IO_FAILURE) }
    }

    fun requireVersion(known: Set<String>? = null): String {
        val result = inspect(known)
        return result.version ?: throw EnvironmentVersionRejected(checkNotNull(result.rejection))
    }

    fun requireTarget(known: Set<String>?, target: String): String {
        val version = requireVersion(known)
        if (EnvironmentVersion.parse(version) < EnvironmentVersion.parse(target))
            throw EnvironmentVersionRejected(EnvironmentVersionRejection.TARGET_NOT_REACHED)
        return version
    }

    private fun safeGuestPath(): Boolean {
        // Application ancestors may have platform aliases; Guest components may not redirect.
        var path = root.absoluteFile.toPath().normalize()
        if (Files.isSymbolicLink(path)) return false
        for (part in listOf("etc", "spatialdesktop", ".environment-version")) {
            path = path.resolve(part)
            if (Files.isSymbolicLink(path)) return false
        }
        return guest.canonicalFile.toPath() == root.canonicalFile.toPath()
            .resolve("etc/spatialdesktop/.environment-version")
    }

    private fun boundedRead(file: File, limit: Int): ByteArray =
        Files.newInputStream(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(limit + 1)
            var count = 0
            while (count < buffer.size) {
                val n = input.read(buffer, count, buffer.size - count)
                if (n < 0) break
                count += n
            }
            buffer.copyOf(count)
        }
    fun begin(expected: String, target: String) {
        check(read(setOf(expected)) == expected)
        check(!pending.exists())
        host.parentFile.mkdirs()
        pending.writeText(JSONObject().put("source", expected).put("target", target).toString())
        owned = expected to target
    }
    fun initialize(baseline: String) {
        synchronized(versionFileLock) {
            check(!host.exists() && !pending.exists() && safeGuestPath())
            if (capability == EnvironmentCapability.GENERAL) check(!guest.exists())
            else {
                check(Files.isRegularFile(guest.toPath(), LinkOption.NOFOLLOW_LINKS))
                val text = boundedRead(guest, 512).toString(Charsets.UTF_8)
                check(text.lineSequence().none { it.startsWith(capability.linePrefix) }) { "Existing capability record must not be reset" }
            }
            commit(null, baseline)
            check(requireVersion(setOf(baseline)) == baseline)
        }
    }
    fun commit(expected: String?, target: String, activatePayload: (() -> Unit)? = null): Unit = synchronized(versionFileLock) {
        val value = EnvironmentVersion.parse(target)
        if (expected != null) check(owned == (expected to target)) { "Patch transaction was not admitted" }
        if (expected != null) check(read(setOf(expected)) == expected) { "Environment opted out or interrupted" }
        require(guest.parentFile.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()))
        guest.parentFile.mkdirs(); host.parentFile.mkdirs()
        val source = if (guest.exists()) boundedRead(guest, 512) else null
        val bytes = if (source == null) {
            check(capability == EnvironmentCapability.GENERAL)
            value.versionFileBytes()
        } else EnvironmentVersion.updateVersionLine(source, capability, value, append = expected == null)
        pending.writeText(JSONObject().put("source", expected).put("target", target).toString())
        val temporary = File(guest.parentFile, ".environment-version.${capability.name.lowercase()}.partial")
        Files.newOutputStream(temporary.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE).use { it.write(bytes) }
        if (source != null) check(guest.readBytes().contentEquals(source))
        Files.move(temporary.toPath(), guest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        val next = File(host.path + ".partial")
        next.writeText(JSONObject().put("version", target).toString())
        Files.move(next.toPath(), host.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        // A committed version must never admit the previous driver's metadata
        // or keyboard archive. Leave the interruption guard in place on failure.
        owned = null
        activatePayload?.invoke()
        check(pending.delete())
    }
}
