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
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("https://artifact.bytedance.com/repository/Volcengine")
            name = ""
        }
    }
}

rootProject.name = "SpatialStudio"
include(":app")
include(":artifact-download")
include(":debug-artifact-cache")
include(":diagnostics")
include(":runtime-supervisor-api")
include(":spatial-window-host")
include(":rootfs-manager")
include(":runtime-supervisor")
include(":compositor-host")
include(":app-catalog")
include(":package-manager")
include(":benchmark-kit")
include(":media-bridge")
include(":image-decoder")
include(":codec-bridge")
include(":file-manager")
include(":translation")
include(":runtime-lab")
