package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.files.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Immutable directory snapshots; cancelling navigation cannot publish an older listing. */
data class FileBrowserState(val path: String = "", val listing: FileListing? = null, val loading: Boolean = true, val failed: Boolean = false)

class FileBrowserModel(private val repository: FileRepository, private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val mutable = MutableStateFlow(FileBrowserState())
    val state: StateFlow<FileBrowserState> = mutable
    private var job: Job? = null
    private var revision = 0L
    fun load(path: String, extensions: Set<String>?, hidden: Boolean) {
        val request = ++revision
        job?.cancel()
        mutable.value = FileBrowserState(path = path)
        job = scope.launch {
            val result = withContext(io) { runCatching { repository.list(path, extensions, hidden) } }
            if (request == revision) mutable.value = FileBrowserState(path, result.getOrNull(), false, result.isFailure)
        }
    }
    fun close() { revision++; job?.cancel() }
}
