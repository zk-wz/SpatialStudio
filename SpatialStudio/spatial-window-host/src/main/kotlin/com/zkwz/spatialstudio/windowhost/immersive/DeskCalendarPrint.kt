package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import com.pico.spatial.core.ecs.resource.TextureResource
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class PrintSide { FRONT, REVERSE, SUPPORT }
internal data class PrintPlate(val month: YearMonth, val side: PrintSide, val ring: Int, val locale: Locale)

/** The source has six independently printed material slots. Inner/outer substrates are byte-identical. */
internal enum class CalendarInk(val materialName: String, val side: PrintSide) {
    FRONT("F_Outer", PrintSide.FRONT), FRONT_BACK("F_Inner", PrintSide.REVERSE),
    BACK("B_Outer", PrintSide.REVERSE), BACK_FRONT("B_Inner", PrintSide.FRONT),
    UNDER("Underlay_Next", PrintSide.FRONT), STAND("Rear_Register", PrintSide.SUPPORT);
}

internal fun calendarPlates(from: YearMonth, to: YearMonth, today: LocalDate, locale: Locale): Map<CalendarInk, PrintPlate> {
    val back = from.minusMonths(1)
    val frontVerso = if (to > from) to.minusMonths(1) else from
    // For a jump (e.g. Today), print the actual destination, not an intermediate adjacent month.
    val under = if (to > from) to else from.plusMonths(1)
    val arriving = if (to < from) to else back
    val rear = if (to < from) to.minusMonths(1) else from.minusMonths(2)
    val dates = arrayOf(from, frontVerso, back, arriving, under, rear)
    return CalendarInk.entries.associateWith { slot ->
        val month = dates[slot.ordinal]
        PrintPlate(month, slot.side, if (month.year == today.year && month.monthValue == today.monthValue) today.dayOfMonth else 0, locale)
    }
}

/** Main owns leases and materials. The serialized press draws and creates textures on a worker. */
internal class DeskCalendarPrint(private val context: Context) {
    private fun image(name: String, sample: Int) = context.assets.open("models/Calendar/$name.png").use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })!!
    }
    private val paper = image("Paper_Outer", 2)
    private val stand = image("Stand_Donor", 1)
    private val paperSize = RectF(0f, 0f, 1536f, 1824f)
    private val standSlice = Rect(0, 10, stand.width, 11)
    private val sheet = Bitmap.createBitmap(paper.width, paper.height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(sheet)
    private val press = Mutex()
    private val unprinted = mutableMapOf<Boolean, TextureResource>()
    private class Entry(val texture: TextureResource, var users: Int)
    private val active = mutableMapOf<PrintPlate, Entry>()
    fun blank(support: Boolean): TextureResource = unprinted.getOrPut(support) {
        TextureResource.create(if (support) stand else paper).also { it.toGlobal() }
    }
    private fun borrow(key: PrintPlate): TextureResource? = active[key]?.let { it.users++; it.texture }
    suspend fun acquire(key: PrintPlate): TextureResource {
        borrow(key)?.let { return it }
        return press.withLock {
            borrow(key)?.let { return@withLock it }
            var pending: TextureResource? = null
            try {
                // The opaque substrate overwrites the whole sheet. Reuse it once create() has consumed it.
                withContext(Dispatchers.Default) {
                    draw(key)
                    pending = TextureResource.create(sheet)
                }
                val texture = pending!!
                texture.toGlobal()
                active[key] = Entry(texture, 1)
                pending = null
                texture
            } finally { pending?.close() } // Includes cancellation on the way back to Main.
        }
    }
    fun release(key: PrintPlate) {
        val entry = active.getValue(key)
        if (--entry.users == 0) { active.remove(key); entry.texture.close() }
    }
    fun closeUploads() { unprinted.values.forEach { it.close() }; unprinted.clear() }
    fun closeBitmaps() { sheet.recycle(); paper.recycle(); stand.recycle() }

    private fun draw(key: PrintPlate) {
        val save = canvas.save()
        try {
            canvas.scale(sheet.width / 1536f, sheet.height / 1824f)
            val pen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (key.side == PrintSide.SUPPORT) {
                canvas.drawBitmap(stand, standSlice, paperSize, pen)
                canvas.translate(28f, 12f); canvas.scale(1480f / 1536f, 1660f / 1824f)
            } else canvas.drawBitmap(paper, null, paperSize, pen)
            val front = key.side == PrintSide.FRONT
            if (!front) { canvas.translate(1536f, 0f); canvas.scale(-1f, 1f) }
            val left = if (front) 278f else 68f
            val right = left + 1190f
            val cell = (right - left) / 7
            val blue = 0xff234777.toInt(); val muted = 0xff45638b.toInt()
            fun text(label: String, x: Float, top: Float, size: Float, color: Int) {
                pen.textSize = size; pen.color = color; canvas.drawText(label, x, top - pen.ascent(), pen)
            }
            fun rule(y: Float, width: Float, color: Int) {
                pen.color = color; pen.strokeWidth = width; canvas.drawLine(left, y, right, y, pen)
            }
            pen.typeface = Typeface.DEFAULT_BOLD
            val heading = DateTimeFormatter.ofPattern(context.getString(R.string.widget_paper_month_pattern), key.locale)
            text(key.month.format(heading), left, 215f, 76f, blue)
            rule(369f, 3f, muted)
            pen.typeface = Typeface.DEFAULT; pen.textAlign = Paint.Align.CENTER
            context.resources.getStringArray(R.array.widget_paper_weekdays).forEachIndexed { i, label ->
                text(label, left + cell * (i + .5f), 408f, 42f, blue)
            }
            val offset = key.month.atDay(1).dayOfWeek.value - 1
            val days = key.month.lengthOfMonth()
            val rows = (days + offset + 6) / 7
            val rowHeight = 1155f / rows
            repeat(rows) { rule(505f + rowHeight * it, 2f, 0xffadbfd8.toInt()) }
            for (d in 1..days) {
                val slot = offset + d - 1
                val x = left + cell * (slot % 7 + .5f); val y = 505f + rowHeight * (slot / 7 + .5f)
                if (d == key.ring) {
                    pen.style = Paint.Style.STROKE; pen.strokeWidth = 5f; pen.color = 0xffbc344b.toInt()
                    canvas.drawOval(x - 56f, y - 71f, x + 56f, y + 33f, pen); pen.style = Paint.Style.FILL
                }
                text(d.toString(), x, y - 72f, 76f, blue)
                val lunar = CalendarWidgetDates.lunarCell(context, CalendarWidgetDates.lunar(key.month.atDay(d)))
                text(lunar, x, y + 41f, 34f, muted)
            }
        } finally { canvas.restoreToCount(save) }
    }
}
