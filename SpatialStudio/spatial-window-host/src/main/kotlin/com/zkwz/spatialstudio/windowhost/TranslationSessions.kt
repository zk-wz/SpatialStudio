package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Host-owned lifetimes: transferring a store preserves requests, images and state without copying text. */
internal class TranslationSessions(private val factory: ViewModelProvider.Factory) {
    private class Owner : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
        var endpoint: Any? = null
    }
    private val owners = mutableStateMapOf<WindowId, Owner>()
    fun model(id: WindowId, endpoint: Any? = null): TranslationViewModel {
        val owner = owners.getOrPut(id) { Owner() }
        if (endpoint != null) owner.endpoint = endpoint
        return ViewModelProvider(owner, factory)[TranslationViewModel::class.java]
    }
    fun transfer(source: WindowId, target: WindowId) {
        check(target !in owners)
        owners[target] = checkNotNull(owners.remove(source))
    }
    /** Reads an existing session without attaching an endpoint or creating a store. */
    fun existing(id: WindowId): TranslationViewModel? =
        owners[id]?.let { ViewModelProvider(it, factory)[TranslationViewModel::class.java] }
    fun close(id: WindowId) { owners.remove(id)?.viewModelStore?.clear() }
    fun owns(id: WindowId, model: TranslationViewModel): Boolean = owners[id]?.let {
        ViewModelProvider(it, factory)[TranslationViewModel::class.java] === model
    } == true
    fun forgetEndpoint(id: WindowId) { owners[id]?.endpoint = null }
    fun release(id: WindowId, endpoint: Any) { if (owners[id]?.endpoint === endpoint) close(id) }
}
