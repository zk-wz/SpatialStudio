package com.zkwz.spatialstudio.benchmark

import java.io.ByteArrayInputStream
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BenchmarkKitDeployerTest {
    @Test
    fun `deploys recursively and updates managed files`() {
        val home = testHome()
        val files = mutableMapOf(
            "benchmark-kit/VERSION" to "1\n",
            "benchmark-kit/run.sh" to "#!/bin/sh\necho one\n",
            "benchmark-kit/compute/cpu/run.sh" to "#!/bin/sh\n",
        )
        val deployer = deployer(home, files)

        val first = deployer.deploy()
        assertEquals(3, first.filesWritten)
        assertTrue(first.directory.resolve("run.sh").canExecute())
        assertTrue(first.directory.resolve("run.sh").canRead())
        assertTrue(!first.directory.resolve("VERSION").canExecute())
        assertEquals("1\n", first.directory.resolve("VERSION").readText())

        files["benchmark-kit/VERSION"] = "2\n"
        first.directory.resolve("results/keep.txt").apply {
            parentFile.mkdirs()
            writeText("result")
        }
        deployer.deploy()

        assertEquals("2\n", first.directory.resolve("VERSION").readText())
        assertEquals("result", first.directory.resolve("results/keep.txt").readText())
    }

    @Test
    fun `rejects path traversal from asset listing`() {
        val home = testHome()
        val deployer = BenchmarkKitDeployer(
            homeDirectory = { home },
            listAssets = BenchmarkAssetLister { listOf("../escape") },
            openAsset = BenchmarkAssetOpener { ByteArrayInputStream(byteArrayOf()) },
        )

        try {
            deployer.deploy()
            fail("path traversal should be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        assertTrue(!home.parentFile.resolve("escape").exists())
    }

    private fun deployer(home: java.io.File, files: Map<String, String>): BenchmarkKitDeployer {
        return BenchmarkKitDeployer(
            homeDirectory = { home },
            listAssets = BenchmarkAssetLister { path ->
                val prefix = "$path/"
                files.keys.filter { it.startsWith(prefix) }
                    .map { it.removePrefix(prefix).substringBefore('/') }
                    .distinct()
            },
            openAsset = BenchmarkAssetOpener { path ->
                ByteArrayInputStream(requireNotNull(files[path]).toByteArray())
            },
        )
    }

    private fun testHome(): File = File(
        System.getProperty("user.dir"),
        "build/test-tmp/benchmark-home-${System.nanoTime()}",
    ).apply { mkdirs() }
}
