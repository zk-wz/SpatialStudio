package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.files.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Immutable directory snapshots; cancelling navigation cannot publish an older listing. */
data class FileBrowserState(val path: String = "", val listing: FileListing? = null, val loading: Boolean = true, val failed: Boolean = false, val showLoading: Boolean = false, val listingPath: String = path)

class FileBrowserModel(private val repository: FileRepository, private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val readListing: suspend (String, Set<String>?, Boolean) -> FileListing = { path, extensions, hidden ->
        withContext(io) { repository.list(path, extensions, hidden) }
    }) {
    private val mutable = MutableStateFlow(FileBrowserState())
    val state: StateFlow<FileBrowserState> = mutable
    private var job: Job? = null
    private var revision = 0L
    fun load(path: String, extensions: Set<String>?, hidden: Boolean) {
        val request = ++revision
        job?.cancel()
        mutable.value = FileBrowserState(path = path, listing = mutable.value.listing, listingPath = mutable.value.listingPath)
        job = scope.launch {
            val indicator = launch {
                delay(2000)
                if (request == revision && mutable.value.loading) mutable.value = mutable.value.copy(showLoading = true)
            }
            try {
                val result = runCatching { readListing(path, extensions, hidden) }
                ensureActive()
                if (request == revision) mutable.value = FileBrowserState(path, result.getOrNull(), false, result.isFailure)
            } finally { indicator.cancel() }
        }
    }
    fun close() { revision++; job?.cancel() }
}
