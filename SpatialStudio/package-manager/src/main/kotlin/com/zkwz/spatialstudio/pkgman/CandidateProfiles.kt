package com.zkwz.spatialstudio.pkgman

import org.json.JSONObject

data class CapabilityRequirement(val capability: String, val minVersion: String)

/** Package management constraints retained for installed and offline applications. */
data class CandidateProfile(
    val appId: String, val desktopId: String, val packageName: String, val version: String,
    val launchProfileId: String, val name: String, val categories: List<String>,
    val homepage: String, val license: String, val extraPackages: List<String> = emptyList(),
    val prerequisites: List<CapabilityRequirement> = emptyList(),
    val minimumSystemVersion: String? = null,
) {
    val installationRequirements: List<CapabilityRequirement> get() =
        listOfNotNull(minimumSystemVersion?.let { CapabilityRequirement("system", it) }) + prerequisites
}

object CandidateProfiles {
    private val body: JSONObject by lazy {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/candidate-apps.json")).use { it.readBytes() }
        JSONObject(bytes.toString(Charsets.UTF_8)).also { check(it.getInt("schemaVersion") == 1) }
    }
    val entryPolicyPackage: String get() = body.getJSONObject("entryPolicy").getString("packageName")
    val entryPolicyVersion: String get() = body.getJSONObject("entryPolicy").getString("version")
    val entryPolicyFilename: String get() = "$entryPolicyPackage-$entryPolicyVersion-any.pkg.tar.xz"
    val desktopIntegration: String get() = body.getJSONObject("desktopIntegration").toString()

    fun installationPackages(profile: CandidateProfile): List<String> =
        listOf(profile.packageName) + profile.extraPackages + entryPolicyPackage

    fun fromDirectory(app: JSONObject): CandidateProfile {
        val categories = app.getJSONArray("categories")
        val extras = app.getJSONArray("extraPackages")
        return CandidateProfile(app.getString("appId"), app.getString("desktopId"), app.getString("packageName"),
            app.getString("version"), app.getString("launchProfileId"), app.optString("name", app.getString("appId")),
            (0 until categories.length()).map(categories::getString), app.getString("homepage"),
            app.getString("license"), (0 until extras.length()).map(extras::getString),
            app.optJSONArray("prerequisites")?.let { requirements ->
                require(requirements.length() <= 4)
                (0 until requirements.length()).map { i ->
                    val row = requirements.getJSONObject(i)
                    val version = row.getString("minVersion")
                    require(version.matches(Regex("[0-9]{6}(?:-[1-9][0-9]*)?")))
                    CapabilityRequirement(row.getString("capability"), version)
                }.also { require(it.map(CapabilityRequirement::capability).distinct().size == it.size) }
            }.orEmpty(), app.optString("minimumSystemVersion").takeIf(String::isNotEmpty))
    }

    val all: List<CandidateProfile> by lazy {
        val apps = body.getJSONArray("apps")
        (0 until apps.length()).map { index ->
            fromDirectory(apps.getJSONObject(index))
        }.also { profiles ->
            check(profiles.isNotEmpty() && profiles.size <= 32)
            check(profiles.map { it.appId }.toSet().size == profiles.size)
            check(profiles.map { it.desktopId }.toSet().size == profiles.size)
            check(profiles.map { it.launchProfileId }.toSet().size == profiles.size)
        }
    }
}
