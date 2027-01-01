package com.zkwz.spatialstudio.catalog

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Keep an installed version's launch settings across delisting, upgrades and offline restarts. */
internal class DirectoryPolicies(private val file: File?) {
    private var retained = file?.takeIf(File::isFile)?.let { source ->
        val rows = JSONArray(source.readText())
        (0 until rows.length()).map { rows.getJSONObject(it) }
    }.orEmpty()
    private var active = emptyList<JSONObject>()
    private var installedIds = emptySet<String>()
    private var related = emptyMap<Pair<String, String>, List<String>>()
    var environments = JSONArray()
        private set
    var associations = JSONArray()
        private set

    fun select(directory: DownloadDirectory, versions: Map<String, String>?, host: JSONObject): JSONObject? {
        val rows = directory.entries.mapNotNull { it.metadata }.filter { it.has("launch") }
        fun installed(row: JSONObject) = versions?.get(row.getString("packageName")) == row.getString("version")
        val saved = if (versions == null) retained else {
            val previous = rows.mapNotNull { row ->
                val version = versions[row.getString("packageName")] ?: return@mapNotNull null
                val launch = row.optJSONObject("priorLaunches")?.optJSONObject(version) ?: return@mapNotNull null
                if (retained.any { installed(it) && it.getString("desktopId") == row.getString("desktopId") })
                    return@mapNotNull null
                JSONObject(row.toString()).put("version", version).put("launch", launch)
            }
            val matched = (retained + previous + rows).filter(::installed)
                .associateBy { it.getString("desktopId") }.values.toList()
            if (matched != retained && file != null) {
                val temp = File(file.parentFile, file.name + ".tmp")
                temp.writeText(JSONArray(matched).toString())
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            }
            retained = matched
            matched
        }
        val selected = (rows.filter { row ->
            versions?.containsKey(row.getString("packageName")) != true || installed(row)
        } + saved).associateBy { it.getString("desktopId") }.values.toList()
        val installedNow = saved.map { it.getString("desktopId") }.toSet()
        if (selected == active && installedNow == installedIds) return null
        installedIds = installedNow
        active = selected
        val doc = JSONObject(host.toString())
        val commands = doc.getJSONArray("apps")
        val presentations = doc.getJSONArray("presentations")
        val openPolicies = doc.getJSONArray("storeOpenPolicies")
        val order = JSONArray()
        val inherited = mutableMapOf<Pair<String, String>, List<String>>()
        val integration = JSONArray()
        val plain = JSONArray()
        val translations = JSONObject()
        for (row in selected) {
            val id = row.getString("desktopId")
            val pkg = row.getString("packageName")
            val launch = JSONObject(row.getJSONObject("launch").toString())
            val reviewed = host.optJSONObject("reviewedVersions")?.optJSONArray(id)
            val verified = reviewed != null && reviewed.optString(0) == pkg && reviewed.optString(1) == row.getString("version")
            launch.put("validation", if (verified) "verified" else "unverified")
            for (key in listOf("desktopId", "packageName", "appId")) launch.put(key, row.getString(key))
            commands.put(launch)
            presentations.put(row)
            order.put(id)
            if (!row.optBoolean("openFromCenter", true)) openPolicies.put(row)
            row.optJSONObject("translations")?.let { languages ->
                for (language in languages.keys()) {
                    val fields = translations.optJSONObject(language) ?: JSONObject().also { translations.put(language, it) }
                    fields.put(id, languages.getJSONObject(language))
                }
            }
            val args = launch.getJSONArray("execOverride")
            val prefix = if (args.optString(0) == "/usr/bin/env")
                (1 until args.length()).map(args::getString).takeWhile { '=' in it } else emptyList()
            val env = JSONObject()
            for (arg in prefix) env.put(arg.substringBefore('='), arg.substringAfter('='))
            val siblings = launch.optJSONArray("relatedDesktops") ?: JSONArray()
            for (desktop in listOf(id) + (0 until siblings.length()).map(siblings::getString)) {
                val identity = JSONObject().put("desktopId", desktop).put("packageName", pkg)
                    .put("version", row.getString("version"))
                if (prefix.isEmpty()) {
                    if (installed(row)) plain.put(identity)
                } else {
                    if (desktop != id) inherited[pkg to desktop] = listOf("/usr/bin/env") + prefix
                    integration.put(identity.put("environment", env))
                }
            }
        }
        val hostOrder = host.getJSONArray("recommendationOrder")
        for (index in 0 until hostOrder.length()) order.put(hostOrder.getString(index))
        doc.put("recommendationOrder", order)
        CatalogTranslations.directory = translations
        environments = integration
        associations = plain
        related = inherited
        return doc
    }

    fun metadata(desktop: String, packages: Set<String>): JSONObject? =
        active.firstOrNull { it.getString("desktopId") == desktop && it.getString("packageName") in packages }

    fun inheritsEnvironment(entry: AppEntry): Boolean =
        entry.source == AppSource.DISCOVERED && entry.packageName?.let { (it to entry.desktopId) in related } == true

    fun applyEnvironment(entry: AppEntry): AppEntry {
        val prefix = related[(entry.packageName ?: return entry) to entry.desktopId] ?: return entry
        return if (entry.source == AppSource.DISCOVERED) entry.copy(argv = prefix + entry.argv) else entry
    }
}
