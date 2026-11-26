package com.zkwz.spatialstudio.content.store

import org.junit.Assert.assertEquals
import org.junit.Test

class StoreIconSizingTest {
    @Test fun displaySizeBucketsSeparateCardDetailAndNavigationWithoutUpscalingSmallPngs() {
        assertEquals(64, StoreIconDecoder.displaySizeBucket(64))
        assertEquals(128, StoreIconDecoder.displaySizeBucket(128))
        assertEquals(256, StoreIconDecoder.displaySizeBucket(240))
        assertEquals(256, StoreIconDecoder.displaySizeBucket(129))
        assertEquals(4, StoreIconDecoder.sampleSize(512, 512, 128))
        assertEquals(8, StoreIconDecoder.sampleSize(1024, 1024, 128))
        assertEquals(1, StoreIconDecoder.sampleSize(128, 128, 256))
        assertEquals(2, StoreIconDecoder.sampleSize(512, 256, 128))
    }
}
