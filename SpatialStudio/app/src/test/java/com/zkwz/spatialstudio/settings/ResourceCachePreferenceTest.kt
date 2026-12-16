package com.zkwz.spatialstudio.settings

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ResourceCachePreferenceTest {
    @Test fun retiredSharingPreferenceDoesNotAffectSettingsOrEraseOlderValues() {
        val decoded = SettingsCodec.decode("{\"schemaVersion\":1,\"cache.sharedEnabled\":false,\"other\":42}")
        assertEquals(SettingsCodec.decode("{\"schemaVersion\":1}").values, decoded.values)
        val encoded = JSONObject(SettingsCodec.encode(decoded.values, decoded.document))
        assertFalse(encoded.getBoolean("cache.sharedEnabled"))
        assertEquals(42, encoded.getInt("other"))
    }
    @Test fun unknownSchemaStaysReadOnly() {
        val decoded = SettingsCodec.decode("{\"schemaVersion\":99,\"cache.sharedEnabled\":false}")
        assertFalse(decoded.writable)
        assertEquals("unsupported_schema", decoded.issue)
    }
}
