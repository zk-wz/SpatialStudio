package com.zkwz.spatialstudio.content.environments

import android.content.Context
import com.zkwz.spatialstudio.download.Artifact
import com.zkwz.spatialstudio.download.ArtifactDownloader
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoCapability
import com.zkwz.spatialstudio.windowhost.WorkspacePhotoCapabilityStage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipException
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** The downloaded graph and its relative weights are published together in a private directory. */
internal class PhotoDepthModel(private val context: Context, private val scope: CoroutineScope,
    private val reportFailure: (Exception) -> Unit) {
    private val mutable = MutableStateFlow(WorkspacePhotoCapability())
    val state = mutable.asStateFlow()
    private val descriptor by lazy {
        context.assets.open("photo-depth-model.json").bufferedReader().use { JSONObject(it.readText()) }
    }
    private val artifact by lazy { Artifact.parse(descriptor) }
    private val revision get() = descriptor.getString("version")
    private val directory get() = File(context.filesDir, "photo-depth-da3-$revision")
    private val modelMembers = listOf("model.onnx", "model.onnx_data")
    private val downloader = ArtifactDownloader(File(context.filesDir, "photo-depth-download"))

    init {
        scope.launch(Dispatchers.IO) {
            try {
                val stage = if (installedModel() == null) WorkspacePhotoCapabilityStage.REQUIRED else WorkspacePhotoCapabilityStage.READY
                mutable.value = WorkspacePhotoCapability(stage, artifact.size)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed(failure)
            }
        }
    }

    fun acquire() {
        scope.launch(Dispatchers.Main.immediate) {
            val current = mutable.value
            if (current.stage != WorkspacePhotoCapabilityStage.REQUIRED && current.stage != WorkspacePhotoCapabilityStage.FAILED) return@launch
            mutable.value = current.copy(stage = WorkspacePhotoCapabilityStage.DOWNLOADING, percent = 0)
            try {
                withContext(Dispatchers.IO) {
                    if (installedModel() == null) downloadAndInstall()
                }
                mutable.value = WorkspacePhotoCapability(WorkspacePhotoCapabilityStage.READY, artifact.size)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                failed(failure)
            }
        }
    }

    fun modelFile(): File = checkNotNull(installedModel())

    private fun installedModel(): File? {
        // The previous APK used the first seven characters of this same ONNX revision.
        val legacy = File(context.filesDir, "photo-depth-da3-${revision.take(7)}")
        return sequenceOf(directory, legacy).firstOrNull { root -> modelMembers.all { File(root, it).isFile } }
            ?.let { File(it, modelMembers.first()) }
    }

    private suspend fun downloadAndInstall() {
        val job = currentCoroutineContext()
        val archive = downloader.obtain(artifact, cancelled = { !job.isActive }) { progress ->
            val percent = (progress.bytes * 100 / artifact.size).toInt()
            mutable.value = WorkspacePhotoCapability(WorkspacePhotoCapabilityStage.DOWNLOADING, artifact.size, percent)
        }
        mutable.value = WorkspacePhotoCapability(WorkspacePhotoCapabilityStage.INSTALLING, artifact.size, 100)
        val staging = File(context.filesDir, "${directory.name}.installing")
        try {
            Files.createDirectories(staging.toPath())
            ZipFile(archive).use { zip ->
                for (name in modelMembers) {
                    job.ensureActive()
                    val entry = zip.getEntry(name) ?: throw ZipException("Missing $name")
                    zip.getInputStream(entry).use { input ->
                        File(staging, name).outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
            job.ensureActive()
            Files.move(staging.toPath(), directory.toPath(), StandardCopyOption.ATOMIC_MOVE)
            archive.delete()
        } catch (invalidArchive: ZipException) {
            archive.delete()
            throw invalidArchive
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun failed(failure: Exception) {
        mutable.value = mutable.value.copy(stage = WorkspacePhotoCapabilityStage.FAILED)
        reportFailure(failure)
    }
}
