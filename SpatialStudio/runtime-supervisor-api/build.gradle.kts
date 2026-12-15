plugins {
    `java-library`
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
    }
}

if (rootProject.file("development.gradle.kts").isFile) {
    kotlin.sourceSets["main"].kotlin.srcDir(rootProject.layout.buildDirectory.dir("generated/appcenter-client/runtime-supervisor-api"))
    tasks.named("compileKotlin") { dependsOn(rootProject.tasks.named("generateAppCenterClient")) }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    // org.json: platform-provided at runtime on Android; Maven artifact backs tests
    compileOnly(libs.orgjson)
    testImplementation(libs.orgjson)
    testImplementation(libs.junit)
}
