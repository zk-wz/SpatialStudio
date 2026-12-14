import org.gradle.api.artifacts.ProjectDependency

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

val allowedModuleDeps: Map<String, Set<String>> = mapOf(
@boundaries@
)

tasks.register("checkModuleBoundaries") {
    group = "verification"
    doLast {
        val violations = mutableListOf<String>()
        subprojects.forEach { sub ->
            val allowed = allowedModuleDeps.getValue(sub.name)
            sub.configurations.forEach { config ->
                config.dependencies.withType<ProjectDependency>().forEach { dep ->
                    if (dep.path != sub.path && dep.path.removePrefix(":") !in allowed) {
                        violations += "${sub.path} -> ${dep.path}"
                    }
                }
            }
        }
        if (violations.isNotEmpty()) {
            throw GradleException("Module boundary violations:\n  " + violations.joinToString("\n  "))
        }
    }
}

tasks.register("check") {
    group = "verification"
    dependsOn("checkModuleBoundaries")
}
