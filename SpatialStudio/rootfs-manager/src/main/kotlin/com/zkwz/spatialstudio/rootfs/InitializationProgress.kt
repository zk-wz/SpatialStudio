package com.zkwz.spatialstudio.rootfs

import org.json.JSONObject

/** Versioned, bounded instrumentation. Identifiers are declared by the APK, never guest output. */
interface InitializationReporter {
    fun forPatch(id: String): InitializationReporter = this
    fun transfer(value: com.zkwz.spatialstudio.download.TransferProgress?, waiting: Boolean) {}
    fun image(bytes: Long, total: Long, complete: Boolean = false) {}
    fun begin(step: String) {}
    fun done(step: String) {}
    fun skip(step: String) {}
    fun bytes(bytes: Long, total: Long) {}
    fun fail() {}

    companion object { val None = object : InitializationReporter {} }
}

enum class InitializationStage { IMAGE, ENVIRONMENT }
enum class SegmentStatus { PENDING, RUNNING, DONE, SKIPPED, FAILED }
data class InitializationSegment(
    val id: String,
    val title: String,
    val status: SegmentStatus = SegmentStatus.PENDING,
    val startedNanos: Long = 0,
    val durationMs: Long = 0,
)
data class InitializationSnapshot(
    val stage: InitializationStage = InitializationStage.IMAGE,
    val imageFraction: Float = 0f,
    val imageBytes: Long = 0,
    val imageTotal: Long = 0,
    val imageDurationMs: Long = 0,
    val startedNanos: Long = 0,
    val segments: List<InitializationSegment> = emptyList(),
    val elapsedMs: Long = 0,
    val bytes: Long = 0,
    val totalBytes: Long = 0,
    val failed: Boolean = false,
    val transfer: com.zkwz.spatialstudio.download.TransferProgress? = null,
    val waitingForDownload: Boolean = false,
    val componentDownloadFraction: Float = 0f,
    val componentUnpackFraction: Float = 0f,
) {
    val completed: Int get() = segments.count { it.status in setOf(SegmentStatus.DONE, SegmentStatus.SKIPPED) }
    val fraction: Float get() = if (stage == InitializationStage.IMAGE) imageFraction
        else if (segments.isEmpty()) 0f else completed.toFloat() / segments.size
    val current: InitializationSegment? get() = segments.firstOrNull { it.status in setOf(SegmentStatus.RUNNING, SegmentStatus.FAILED) }
}

/** Aggregates the selected patch plans. Publishing snapshots does not change installation semantics. */
class InitializationProgress(
    segments: List<InitializationSegment>,
    private val clock: () -> Long = System::nanoTime,
    private val publish: (InitializationSnapshot) -> Unit,
) {
    private val imageStarted = clock()
    private var value = InitializationSnapshot(startedNanos = imageStarted, segments = segments.toList())
    private var closed = false
    private var lastBytePublish = 0L

    init { require(segments.map { it.id }.distinct().size == segments.size) }

    fun reporter(patch: String): InitializationReporter = object : InitializationReporter {
        override fun forPatch(id: String): InitializationReporter = reporter(id)
        override fun transfer(value: com.zkwz.spatialstudio.download.TransferProgress?, waiting: Boolean) = transferProgress(value, waiting)
        override fun image(bytes: Long, total: Long, complete: Boolean) = imageProgress(bytes, total, complete)
        override fun begin(step: String) = transition("$patch/$step", SegmentStatus.RUNNING)
        override fun done(step: String) = transition("$patch/$step", SegmentStatus.DONE)
        override fun skip(step: String) = transition("$patch/$step", SegmentStatus.SKIPPED)
        override fun bytes(bytes: Long, total: Long) = copyBytes(bytes, total)
        override fun fail() = failCurrent()
    }

    @Synchronized private fun transferProgress(transfer: com.zkwz.spatialstudio.download.TransferProgress?, waiting: Boolean) {
        if (closed) return
        if (transfer != null && transfer.stage == value.transfer?.stage && transfer.bytes != transfer.total && clock() - lastBytePublish < 100_000_000) return
        lastBytePublish = clock()
        // During image extraction an overlapping transfer belongs to the component archive.
        // Keep its byte milestones when the UI switches to local operations or a pause.
        val component = transfer?.takeIf { !waiting || value.stage == InitializationStage.ENVIRONMENT }
        val fraction = if (component != null && component.total > 0)
            (component.bytes.toDouble() / component.total).toFloat() else 0f
        value = value.copy(transfer = transfer, waitingForDownload = waiting, elapsedMs = elapsed(imageStarted),
            componentDownloadFraction = when (component?.stage) {
                "Downloading", "Importing", "Downloaded" -> fraction
                "Assembling", "Caching", "Unpacking" -> 1f
                else -> value.componentDownloadFraction
            },
            componentUnpackFraction = if (component?.stage == "Unpacking") fraction else value.componentUnpackFraction)
        publish(value)
    }

    @Synchronized fun snapshot(): InitializationSnapshot = value
    /** Optional capabilities have no base-image phase and must not display a fictitious rootfs download. */
    @Synchronized fun environment() {
        if (closed) return
        value = value.copy(stage = InitializationStage.ENVIRONMENT, elapsedMs = elapsed(imageStarted))
        publish(value)
    }
    @Synchronized fun close() { closed = true }

    @Synchronized private fun imageProgress(bytes: Long, total: Long, complete: Boolean) {
        if (closed || value.stage != InitializationStage.IMAGE) return
        require(bytes >= 0 && total > 0)
        require(!complete || bytes == total)
        // 100% means extraction AND validation succeeded; bytes alone never imply success.
        val fraction = if (complete) 1f else (bytes.toDouble() / total).toFloat().coerceIn(0f, 0.999f)
        value = value.copy(elapsedMs = elapsed(imageStarted), imageBytes = bytes.coerceAtMost(total), imageTotal = total,
            imageFraction = maxOf(value.imageFraction, fraction),
            imageDurationMs = elapsed(imageStarted),
            stage = if (complete) InitializationStage.ENVIRONMENT else InitializationStage.IMAGE)
        publish(value)
    }

    @Synchronized private fun copyBytes(bytes: Long, total: Long) {
        if (closed) return
        require(bytes >= 0 && total >= 0 && bytes <= total)
        if (bytes != total && total == value.totalBytes && clock() - lastBytePublish < 100_000_000) return
        lastBytePublish = clock()
        value = value.copy(elapsedMs = elapsed(imageStarted), bytes = bytes, totalBytes = total)
        publish(value)
    }

    @Synchronized private fun transition(id: String, status: SegmentStatus) {
        if (closed) return
        val index = value.segments.indexOfFirst { it.id == id }
        require(index >= 0) { "Undeclared initialization segment: $id" }
        val old = value.segments[index]
        if (old.status in setOf(SegmentStatus.DONE, SegmentStatus.SKIPPED) || old.status == status) return
        require(value.segments.take(index).all { it.status in setOf(SegmentStatus.DONE, SegmentStatus.SKIPPED) }) {
            "Initialization segment order mismatch: $id"
        }
        require(status != SegmentStatus.DONE || old.status == SegmentStatus.RUNNING)
        val segment = old.copy(status = status,
            startedNanos = if (status == SegmentStatus.RUNNING) clock() else old.startedNanos,
            durationMs = if (old.status == SegmentStatus.RUNNING) elapsed(old.startedNanos) else 0)
        value = value.copy(elapsedMs = elapsed(imageStarted), stage = InitializationStage.ENVIRONMENT, bytes = 0, totalBytes = 0,
            segments = value.segments.toMutableList().also { it[index] = segment })
        publish(value)
    }

    @Synchronized fun failCurrent() {
        if (closed) return
        value = value.copy(elapsedMs = elapsed(imageStarted), failed = true, segments = value.segments.map {
            if (it.status == SegmentStatus.RUNNING) it.copy(status = SegmentStatus.FAILED, durationMs = elapsed(it.startedNanos)) else it
        })
        publish(value)
    }

    private fun elapsed(start: Long): Long = ((clock() - start) / 1_000_000).coerceAtLeast(0)

    companion object {
        fun parsePlan(text: String, english: Boolean): List<InitializationSegment> {
            require(text.length <= 512 * 1024)
            val root = JSONObject(text)
            require(root.getInt("schemaVersion") == 1)
            val patches = root.getJSONArray("patches")
            require(patches.length() in 1..128)
            val result = (0 until patches.length()).flatMap { i ->
                val patch = patches.getJSONObject(i)
                val id = patch.getString("id").also { patchVersion(it) }
                val steps = patch.getJSONArray("steps")
                require(steps.length() in 1..128)
                (0 until steps.length()).map { j ->
                    val step = steps.getJSONObject(j)
                    val key = step.getString("id").also { require(it.matches(Regex("[a-z][a-z0-9-]{0,47}"))) }
                    val title = step.getString(if (english) "en" else "zh").also { require(it.isNotBlank() && it.length <= 96) }
                    InitializationSegment("$id/$key", title)
                }
            }
            require(result.size <= 4096 && result.map { it.id }.distinct().size == result.size)
            return result
        }
    }
}
