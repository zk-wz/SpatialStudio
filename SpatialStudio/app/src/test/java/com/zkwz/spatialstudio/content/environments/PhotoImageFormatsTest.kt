package com.zkwz.spatialstudio.content.environments

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoImageFormatsTest {
    @Test fun pickerAcceptsOnlySupportedSuffixesIgnoringCase() {
        for (extension in PhotoImageFormats.extensions) {
            assertTrue(PhotoImageFormats.accepts("photo.$extension"))
            assertTrue(PhotoImageFormats.accepts("photo.${extension.uppercase(java.util.Locale.ROOT)}"))
        }
        assertFalse(PhotoImageFormats.accepts("photo.png.txt"))
        assertFalse(PhotoImageFormats.accepts("photo"))
        assertFalse(PhotoImageFormats.accepts("photo.mp4"))
    }
}
