// FileRepositoryTest compiles its Linux fixture outside the JVM classpath.
// Let Gradle invalidate the test when the code behind the fixture changes.
tasks.withType<Test>().configureEach {
    dependsOn(":app:prepareUsvg")
    val native = rootProject.file("../native")
    val runtime = native.resolve("crates/spatial-runtime")
    inputs.files(
        native.resolve("Cargo.toml"), native.resolve("Cargo.lock"), native.resolve("rust-toolchain.toml"),
        runtime.resolve("Cargo.toml"), runtime.resolve("examples/home_links.rs"),
        runtime.resolve("src/kernel.rs"), runtime.resolve("src/vfs.rs"), runtime.resolve("src/links.rs"),
    ).withPathSensitivity(PathSensitivity.RELATIVE)
}
