package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ClipboardBridgeTest {
    @Test fun ordinaryUnicodeTextIsPreserved() {
        assertEquals("中文\n🙂 text", ClipboardBridge.boundedText("中文\n🙂 text"))
        assertNull(ClipboardBridge.boundedText(null))
        assertNull(ClipboardBridge.boundedText(""))
    }

    @Test fun excessiveCharSequenceIsRejectedBeforeCopying() {
        val value = object : CharSequence {
            override val length = ClipboardBridge.MAX_TEXT_BYTES + 1
            override fun get(index: Int): Char = error("must not read oversized body")
            override fun subSequence(startIndex: Int, endIndex: Int): CharSequence = error("must not copy oversized body")
            override fun toString(): String = error("must not allocate oversized body")
        }
        assertNull(ClipboardBridge.boundedText(value))
    }

    @Test fun byteBudgetIncludesMultibyteText() {
        val limit = ClipboardBridge.MAX_TEXT_BYTES
        assertEquals(limit, ClipboardBridge.boundedText("a".repeat(limit))?.length)
        assertNull(ClipboardBridge.boundedText("a".repeat(limit + 1)))
        assertNotNull(ClipboardBridge.boundedText("中".repeat(limit / 3)))
        assertNull(ClipboardBridge.boundedText("中".repeat(limit / 3 + 1)))
        assertNotNull(ClipboardBridge.boundedText("🙂".repeat(limit / 4)))
        assertNull(ClipboardBridge.boundedText("🙂".repeat(limit / 4 + 1)))
    }
}
