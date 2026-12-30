@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Typeface
import android.net.Uri
import android.os.PersistableBundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith

/** ClipData fixtures only: does not read, write, or clear the device clipboard. */
@RunWith(AndroidJUnit4::class)
class NoteClipDeviceTest {
    @Test fun sensitiveAndNonInlineDataNeverEnterHistory() {
        val sensitive = ClipData.newPlainText("", "fixture").apply {
            description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        }
        assertNull(noteClipFromInline(sensitive, 1))
        assertEquals("fixture", ClipboardBridge.textForGuest(sensitive)) // Transfer and retention are independent.
        val uri = Uri.parse("content://clipboard-regression.invalid/missing")
        assertNull(noteClipFromInline(ClipData("", arrayOf("text/plain"), ClipData.Item(uri)), 2))
        assertNull(noteClipFromInline(ClipData.newIntent("", Intent(Intent.ACTION_VIEW, uri)), 3))
        assertNull(noteClipFromInline(ClipData.newPlainText("", "中".repeat(ClipboardBridge.MAX_TEXT_BYTES / 3 + 1)), 4))
    }

    @Test fun styledAndHtmlFlavorsRetainOnlyMatchingInlineEmphasis() {
        val text = SpannableString("A*B then C").apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, 3, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(StyleSpan(Typeface.ITALIC), 9, 10, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        assertEquals(NoteClip("A*B then C", "**A\\*B** then *C*", 5), noteClipFromInline(ClipData.newPlainText("", text), 5))
        val html = ClipData.newHtmlText("", "site", "<p><a href='https://example.invalid'><b>site</b></a></p>")
        assertEquals("**site**", noteClipFromInline(html, 6)?.markup)
        val mismatch = ClipData.newHtmlText("", "**public**", "<b>different</b><img src='content://missing/image'>")
        assertEquals(NoteDocument("**public**"), parseNoteMarkup(noteClipFromInline(mismatch, 7)!!.markup))
    }

    @Test fun plainCommandsAndHeadingsPasteLiterallyEvenWhenFormattingExceedsBudget() {
        val command = "# Title\n- run: printf '**x**\\n' *.kt"
        val plain = noteClipFromInline(ClipData.newPlainText("", command), 8)!!
        assertEquals(NoteDocument(command), parseNoteMarkup(plain.markup))

        val full = command.padEnd(ClipboardBridge.MAX_TEXT_BYTES, 'a')
        val styled = SpannableString(full).apply {
            setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val fallback = noteClipFromInline(ClipData.newPlainText("", styled), 9)!!
        assertEquals(NoteDocument(full), parseNoteMarkup(fallback.markup))
    }

    @Test fun onlyNonSensitiveImageContentItemsCanRequestAProviderRead() {
        val uri = Uri.parse("content://fixture.invalid/photo")
        val image = ClipData("fixture", arrayOf("image/jpeg"), ClipData.Item(uri))
        assertEquals(uri, image.noteImageUri())
        assertNull(ClipData("fixture", arrayOf("text/uri-list"), ClipData.Item(uri)).noteImageUri())
        assertNull(ClipData("fixture", arrayOf("image/svg+xml"), ClipData.Item(uri)).noteImageUri())
        assertNull(readGrantedNoteImage(InstrumentationRegistry.getInstrumentation().targetContext, image, uri))
        assertNull(ClipData("fixture", arrayOf("image/png"), ClipData.Item(Uri.parse("file:///fixture"))).noteImageUri())
        image.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        assertNull(image.noteImageUri())
    }

    @Test fun reopeningAndClearingHistoryPreserveOnlyImagesOwnedByIssuedPaper() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(context.noBackupFilesDir.toPath(), "synthetic-note-").toFile()
        val noteId = UUID.randomUUID().toString()
        val pixels = Bitmap.createBitmap(28, 14, Bitmap.Config.ARGB_8888)
        try {
            pixels.eraseColor(android.graphics.Color.BLUE)
            val encoded = ByteArrayOutputStream().use { out ->
                assertTrue(pixels.compress(Bitmap.CompressFormat.JPEG, 90, out))
                out.toByteArray()
            }
            val provider = context.applicationContext as SpatialWindowHostProvider
            val dir = File(context.cacheDir, "screenshots").also { it.mkdirs() }
            val fixture = File.createTempFile("synthetic-note-", ".jpg", dir)
            try {
                fixture.writeBytes(encoded)
                val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.screenshots", fixture)
                val clip = ClipData.newUri(context.contentResolver, "fixture", uri).apply {
                    description.extras = PersistableBundle().apply { putBoolean(ClipboardBridge.ORIGIN_EXTRA, true) }
                }
                org.junit.Assert.assertArrayEquals(encoded, readGrantedNoteImage(context, clip, uri))
                clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
                assertNull(readGrantedNoteImage(context, clip, uri))
            } finally { fixture.delete() }
            val history = NoteClipStore(root).apply { open() }
            var decodes = 0
            fun event() = ClipboardImage(encoded) { bytes ->
                decodes++
                provider.decodeNoteClipboardImage(bytes)
            }
            lateinit var borrowed: Bitmap
            val photo = event().use { picture ->
                borrowed = picture.pixels()!!
                ScreenshotStorage.encode(borrowed, File(root, "mirror.png"))
                history.captureImage(picture, 100)!!.also { assertFalse(borrowed.isRecycled) }
            }
            assertTrue(borrowed.isRecycled)
            assertEquals(1, decodes)
            // A history-only hit requires no worker and no pixels from a previous event.
            assertEquals(photo, event().use { history.captureImage(it, 100) })
            assertEquals(1, decodes)
            try {
                runBlocking {
                    event().use { picture ->
                        withContext(Dispatchers.IO) {
                            borrowed = picture.pixels()!!
                            throw CancellationException("end synthetic copy")
                        }
                    }
                }
            } catch (_: CancellationException) {
                assertTrue(borrowed.isRecycled)
            }
            assertEquals(2, decodes)
            history.add(photo, host = true)
            val newer = photo.copy(copiedAtMillis = 200)
            history.add(NoteClip("fixture", "fixture", 300), host = true)
            history.add(newer, host = true) // Slower image worker completed after the newer text.
            assertEquals(listOf("fixture", ""), history.entries.value.map { it.text })
            val id = photo.image!!
            assertTrue(history.retain(id, noteId))
            File(root, "desk-notes").mkdirs()
            File(root, "desk-notes/$noteId.note").outputStream().use { writeNoteSource(it, noteImageMarkup(id)) }

            val reopened = NoteClipStore(root).apply { open() }
            assertEquals(history.entries.value, reopened.entries.value)
            assertEquals(300L, reopened.lastHostCopy)
            reopened.clear(400)
            val cleared = NoteClipStore(root).apply { open() }
            cleared.add(newer, host = true)
            assertTrue(cleared.entries.value.isEmpty())
            assertNull(cleared.image(id, null, 20))
            assertFalse(cleared.retain(id, UUID.randomUUID().toString()))
            val retained = cleared.image(id, noteId, 20)
            assertNotNull(retained)
            assertEquals(20, retained!!.width)
            assertEquals(10, retained.height)
            retained.recycle()
            pruneNoteImages(root, noteId, emptySet())
            assertNull(cleared.image(id, noteId, 20))
        } finally { pixels.recycle(); root.deleteRecursively() }
    }
}
