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

dependencies {
    implementation(project(":runtime-supervisor-api"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.stax.api)
    implementation(libs.stax2.api)
    implementation(libs.woodstox.core)
    compileOnly(libs.orgjson)
    testImplementation(libs.orgjson)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

if (rootProject.file("development.gradle.kts").isFile) {
    sourceSets["main"].resources.srcDir(rootProject.layout.buildDirectory.dir("generated/appcenter-client/app-catalog"))
    tasks.named("processResources") { dependsOn(rootProject.tasks.named("generateAppCenterClient")) }
}
