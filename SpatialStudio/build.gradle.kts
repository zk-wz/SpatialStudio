import org.gradle.api.artifacts.ProjectDependency
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

// VibeLab requires AGP 8.13; Kotlin 2.4 metadata needs a newer D8/R8.
buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("com.android.tools:r8:9.5.39") }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

subprojects {
    pluginManager.withPlugin("org.jetbrains.kotlin.android") {
        tasks.withType<KotlinJvmCompile>().configureEach {
            compilerOptions.jvmTarget.set(JvmTarget.JVM_11)
        }
    }
}

val moduleBoundaries: Map<String, Set<String>> by gradle.extra
val checkModuleBoundaries by tasks.registering {
    group = "verification"
    description = "Fails if any module dependency is outside the allow-list DAG"
    doLast {
        val violations = mutableListOf<String>()
        subprojects.forEach { sub ->
            val allowed = moduleBoundaries.getValue(sub.name)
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
    dependsOn(checkModuleBoundaries)
}

if (file("development.gradle.kts").isFile) apply(from = "development.gradle.kts")
