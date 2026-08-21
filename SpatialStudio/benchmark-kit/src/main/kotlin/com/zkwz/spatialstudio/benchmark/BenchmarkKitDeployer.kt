package com.zkwz.spatialstudio.benchmark

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

fun interface BenchmarkAssetOpener {
    fun open(path: String): InputStream
}

fun interface BenchmarkAssetLister {
    fun list(path: String): List<String>
}

data class BenchmarkDeployResult(
    val directory: File,
    val filesWritten: Int,
    val installCommand: String,
)

class BenchmarkKitDeployer(
    private val homeDirectory: File,
    private val listAssets: BenchmarkAssetLister,
    private val openAsset: BenchmarkAssetOpener,
) {
    companion object {
        const val ASSET_ROOT = "benchmark-kit"
        const val DIRECTORY_NAME = "spatial-benchmarks"
        const val INSTALL_COMMAND = "cd /home/spatialdesktop/spatial-benchmarks && su -c './install.sh'"
    }

    fun deploy(): BenchmarkDeployResult {
        val destination = File(homeDirectory, DIRECTORY_NAME)
        destination.mkdirs()
        val canonicalRoot = destination.canonicalFile
        var written = 0

        fun copyTree(assetPath: String, relativePath: String) {
            val children = listAssets.list(assetPath)
            if (children.isNotEmpty()) {
                children.sorted().forEach { child ->
                    require(child != "." && child != ".." && '/' !in child && '\\' !in child) {
                        "invalid benchmark asset name: $child"
                    }
                    val childRelative = if (relativePath.isEmpty()) child else "$relativePath/$child"
                    copyTree("$assetPath/$child", childRelative)
                }
                return
            }

            require(relativePath.isNotEmpty()) { "benchmark asset root is empty" }
            val output = File(canonicalRoot, relativePath).canonicalFile
            require(output.toPath().startsWith(canonicalRoot.toPath())) {
                "benchmark asset escaped destination: $relativePath"
            }
            output.parentFile.mkdirs()
            val temporary = File(output.parentFile, ".${output.name}.part")
            openAsset.open(assetPath).use { input ->
                temporary.outputStream().use { target -> input.copyTo(target) }
            }
            runCatching {
                Files.move(
                    temporary.toPath(), output.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            }.getOrElse {
                Files.move(temporary.toPath(), output.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            // AssetManager temp files are mode 0600 on Android. Explicitly build
            // 0644/0755 so launch uid 1000 can read scripts deployed by the app uid.
            output.setReadable(false, false)
            output.setWritable(false, false)
            output.setExecutable(false, false)
            output.setReadable(true, false)
            output.setWritable(true, true)
            if (output.extension == "sh" || relativePath == "install.sh" || relativePath == "run.sh") {
                output.setExecutable(true, false)
            }
            written++
        }

        copyTree(ASSET_ROOT, "")
        return BenchmarkDeployResult(canonicalRoot, written, INSTALL_COMMAND)
    }
}
