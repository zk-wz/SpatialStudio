pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        maven("https://artifact.bytedance.com/repository/Volcengine")
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://artifact.bytedance.com/repository/Volcengine")
    }
}

rootProject.name = "SpatialStudio"
// One release graph for configuration, dependency checks and source export.
val graph = java.util.Properties().apply {
    file("gradle/modules.properties").inputStream().use { load(it) }
    if (file("development.gradle.kts").isFile) {
        setProperty("runtime-lab", "compositor-host,image-decoder")
        setProperty("debug-artifact-cache", "")
    }
}
val boundaries = graph.stringPropertyNames().associateWith { name ->
    graph.getProperty(name).split(',').filter(String::isNotEmpty).toSet()
}
gradle.extra["moduleBoundaries"] = boundaries
include(boundaries.keys.sorted().map { ":$it" })
