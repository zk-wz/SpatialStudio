package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ApplicationDataAction { REMOVE_DATA, RESET }
data class ApplicationDataRequest(val token: Long, val item: StoreItemSnapshot, val action: ApplicationDataAction)

/** Fresh, single-use confirmation. Cancel/dismiss has no filesystem or package side effects. */
class ApplicationDataConfirmation(private val execute: (ApplicationDataRequest) -> Unit) {
    private val serial = AtomicLong()
    private val pending = MutableStateFlow<ApplicationDataRequest?>(null)
    val snapshot = pending.asStateFlow()
    fun request(item: StoreItemSnapshot, action: ApplicationDataAction) {
        pending.compareAndSet(null, ApplicationDataRequest(serial.incrementAndGet(), item, action))
    }
    fun cancel(token: Long) {
        val current = pending.value ?: return
        if (current.token == token) pending.compareAndSet(current, null)
    }
    fun confirm(token: Long) {
        val current = pending.value ?: return
        if (current.token == token && pending.compareAndSet(current, null)) execute(current)
    }
}
