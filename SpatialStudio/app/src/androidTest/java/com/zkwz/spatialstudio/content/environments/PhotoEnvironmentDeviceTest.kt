package com.zkwz.spatialstudio.content.environments

import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.windowhost.PhotoPanorama
import java.io.DataInputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoEnvironmentDeviceTest {
    @Test fun generatedPanoramaPreservesQuadrantsAndProducesSpatiallyVaryingDepth() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val root = Files.createTempDirectory(app.cacheDir.toPath(), "photo-depth-test-").toFile()
        // Use the packaged DA3 model, without touching production model caches or scene selection.
        val context = object : ContextWrapper(app) { override fun getFilesDir(): File = root }
        val colors = intArrayOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        try {
            val input = File(root, "fixture.png")
            val image = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(image)
                val paint = Paint()
                for (q in colors.indices) {
                    val x = q % 2 * 512
                    val y = q / 2 * 384
                    paint.color = colors[q]
                    canvas.drawRect(x.toFloat(), y.toFloat(), (x + 512).toFloat(), (y + 384).toFloat(), paint)
                }
                input.outputStream().use { assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { image.recycle() }
            val target = File(root, "scene")
            runBlocking {
                val key = PhotoConversionKey(photoSourceSha256(input), 518)
                PhotoEnvironmentGenerator(context).generate(input, target, "fixture", key)
            }
            val panorama = File(target, PhotoPanorama.FILE_NAME)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(panorama.path, options)
            assertEquals(6144, options.outWidth)
            assertEquals(4096, options.outHeight)
            options.inJustDecodeBounds = false
            options.inSampleSize = 8
            val sample = BitmapFactory.decodeFile(panorama.path, options)
            try {
                for (q in colors.indices) {
                    val x = sample.width * (1 + 2 * (q % 2)) / 4
                    val y = sample.height * (1 + 2 * (q / 2)) / 4
                    assertEquals("quadrant $q", colors[q], sample.getPixel(x, y))
                }
            } finally { sample.recycle() }
            DataInputStream(File(target, "depth.bin").inputStream().buffered()).use { depth ->
                val width = depth.readInt()
                val height = depth.readInt()
                assertEquals(518, width)
                assertEquals(392, height)
                var near = 1f
                var far = 0f
                repeat(width * height) {
                    val z = depth.readFloat()
                    assertTrue(z in 0f..1f)
                    near = minOf(near, z)
                    far = maxOf(far, z)
                }
                assertTrue("constant or collapsed depth", far - near > .5f)
                assertEquals(-1, depth.read())
            }
        } finally { root.deleteRecursively() }
    }
}
