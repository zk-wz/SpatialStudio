package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.*
import org.junit.Assert.*
import org.junit.Test

internal fun dataTestItem() = StoreItemSnapshot("fixture", null, "fixture", "fixture.desktop", setOf("fixture"),
    "Fixture", "", "", StoreCategory.TOOLS, emptyList(), ValidationStatus.UNVERIFIED,
    BackendPolicy.NATIVE_WAYLAND, true, true, false, StoreAction.OPEN, null, null, null, null,
    CatalogGeneration.EMPTY, version = "1-1", source = StoreSource.DOWNLOAD)

class ApplicationDataConfirmationTest {
    @Test fun cancelAndStaleOrRepeatedConfirmationHaveNoEffects() {
        val calls = mutableListOf<ApplicationDataRequest>()
        val confirmation = ApplicationDataConfirmation { calls += it }
        confirmation.request(dataTestItem(), ApplicationDataAction.REMOVE_DATA)
        val first = confirmation.snapshot.value!!
        assertTrue(calls.isEmpty())
        confirmation.cancel(first.token); confirmation.confirm(first.token)
        assertTrue(calls.isEmpty())
        confirmation.request(dataTestItem(), ApplicationDataAction.RESET)
        val next = confirmation.snapshot.value!!
        confirmation.confirm(first.token); assertTrue(calls.isEmpty())
        confirmation.confirm(next.token); confirmation.confirm(next.token)
        assertEquals(listOf(next), calls); assertNull(confirmation.snapshot.value)
    }
}
