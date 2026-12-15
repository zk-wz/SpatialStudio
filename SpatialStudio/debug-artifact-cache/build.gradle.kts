import groovy.json.JsonSlurper

plugins { id("com.android.application") }

val versions = (JsonSlurper().parse(rootProject.file("../versions/manifest.json")) as Map<*, *>)["android"] as Map<*, *>
android {
    namespace = "com.zkwz.spatialstudio.debugcache"
    compileSdk = (versions["compileSdk"] as Number).toInt()
    defaultConfig {
        applicationId = "com.zkwz.spatialstudio.debugcache"
        minSdk = (versions["minSdk"] as Number).toInt()
        targetSdk = (versions["targetSdk"] as Number).toInt()
        versionCode = 1
        versionName = "1"
        ndk { abiFilters.add("arm64-v8a") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}
androidComponents.beforeVariants(androidComponents.selector().withBuildType("release")) { it.enable = false }
