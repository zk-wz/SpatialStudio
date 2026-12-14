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
include(":app")
include(":artifact-download")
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
