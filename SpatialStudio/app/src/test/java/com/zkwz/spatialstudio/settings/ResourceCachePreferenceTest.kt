package com.zkwz.spatialstudio.settings

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResourceCachePreferenceTest {
    @Test fun existingSettingsDefaultToAutomaticSharingAndPreserveUnknownFields() {
        val decoded = SettingsCodec.decode("{\"schemaVersion\":1,\"other\":42}")
        assertTrue(decoded.values.resourceCacheEnabled)
        val encoded = JSONObject(SettingsCodec.encode(decoded.values.copy(resourceCacheEnabled = false), decoded.document))
        assertFalse(encoded.getBoolean("cache.sharedEnabled"))
        assertEquals(42, encoded.getInt("other"))
        assertFalse(SettingsCodec.decode(encoded.toString()).values.resourceCacheEnabled)
    }
    @Test fun unknownSchemaStaysReadOnly() {
        val decoded = SettingsCodec.decode("{\"schemaVersion\":99,\"cache.sharedEnabled\":false}")
        assertFalse(decoded.writable)
        assertEquals("unsupported_schema", decoded.issue)
    }
}
