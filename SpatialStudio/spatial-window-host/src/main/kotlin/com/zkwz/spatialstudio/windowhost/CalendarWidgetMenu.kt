package com.zkwz.spatialstudio.windowhost

import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.LocalContentColor
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private val calendarBindingBlue = Color(0xFF31ACEE) // design-style: fixed-figma-color original blue binding of the artist's calendar

/** The tool window provides PicoTheme and glass; only the paper's blue binding is painted here. */
@Composable
fun CalendarWidgetMenu(widgetId: String) {
    val context = LocalContext.current
    val owner = (context.applicationContext as SpatialWindowHostProvider).windowHost.calendarWidgetMonths
    val page = remember(owner, widgetId) { owner.page(widgetId) }
    val selected by page.selectedDay.collectAsStateWithLifecycle()
    val today by owner.currentDay.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val month = YearMonth.from(selected)
    val monthFormat = remember(locale) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMM"), locale) }
    val dateFormat = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale) }
    val shortDate = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val dates = remember(month, locale) {
        val first = CalendarWidgetDates.gridStart(month)
        List(42) { offset ->
            val date = first.plusDays(offset.toLong())
            val lunar = CalendarWidgetDates.lunar(date)
            CalendarCell(date, lunar, CalendarWidgetDates.lunarCell(context, lunar), date.format(dateFormat))
        }
    }
    val scroll = rememberScrollState()
    ModelPresentationFrame(widgetId, selected, today, locale)
    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Canvas(Modifier.width(5.dp).fillMaxHeight()) { drawRect(calendarBindingBlue) }
        Column(Modifier.weight(1f).workspaceScrollMotion(scroll).verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(monthFormat.format(selected), style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
                    Text(stringResource(R.string.calendar_today_date, shortDate.format(today)),
                        style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption)
                }
                MonthArrow(previous = true) { page.turn(-1) }
                WorkspaceButton(onClick = page::goToToday, size = ButtonDefaults.Small, colors = widgetGlassButtonColors(false),
                    contentPadding = PaddingValues(horizontal = 8.dp)) { Text(stringResource(R.string.calendar_today)) }
                MonthArrow(previous = false) { page.turn(1) }
            }
            WeekHeadings(locale)
            for (week in 0 until 6) {
                Row(Modifier.fillMaxWidth()) {
                    for (weekday in 0 until 7) {
                        val cell = dates[week * 7 + weekday]
                        CalendarDay(cell, cell.date == today, cell.date == selected, cell.date.month == month.month,
                            Modifier.weight(1f)) { page.select(cell.date) }
                    }
                }
            }
            val detail = dates[(selected.toEpochDay() - dates.first().date.toEpochDay()).toInt()]
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(detail.fullDate, style = PicoTheme.typography.titleSmall.onWidgetGlass(), color = WidgetGlass.ink)
                Text(stringResource(R.string.calendar_lunar_detail, detail.lunar.year, CalendarWidgetDates.shortLunar(context, detail.lunar)),
                    style = PicoTheme.typography.bodyMedium.onWidgetGlass(), color = WidgetGlass.caption)
            }
        }
    }
}

private data class CalendarCell(val date: LocalDate, val lunar: ChineseLunarDate, val lunarLabel: String, val fullDate: String)

@Composable
private fun WeekHeadings(locale: Locale) {
    val weekdays = remember(locale) {
        val style = if (locale.language == Locale.CHINESE.language) TextStyle.NARROW_STANDALONE else TextStyle.SHORT_STANDALONE
        DayOfWeek.values().map { it.getDisplayName(style, locale) }
    }
    Row(Modifier.fillMaxWidth()) {
        weekdays.forEach { Text(it, Modifier.weight(1f), textAlign = TextAlign.Center,
            style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption) }
    }
}

@Composable
private fun MonthArrow(previous: Boolean, onClick: () -> Unit) {
    val description = stringResource(if (previous) R.string.calendar_previous_month else R.string.calendar_next_month)
    WorkspaceIconButton(onClick = onClick, modifier = Modifier.size(36.dp).semantics { contentDescription = description },
        colors = widgetGlassButtonColors(false)) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(18.dp)) {
            val tip = Offset(size.width * (if (previous) .32f else .68f), center.y)
            val end = size.width - tip.x
            drawLine(color, Offset(end, size.height * .18f), tip, 2.dp.toPx())
            drawLine(color, tip, Offset(end, size.height * .82f), 2.dp.toPx())
        }
    }
}

@Composable
private fun CalendarDay(cell: CalendarCell, isToday: Boolean, isSelected: Boolean, inMonth: Boolean,
    modifier: Modifier, onClick: () -> Unit) {
    val description = if (isToday) stringResource(R.string.calendar_today_date, cell.fullDate) else cell.fullDate
    val palette = workspaceComponentColors()
    val colors = when {
        isSelected -> widgetGlassButtonColors(true)
        inMonth -> widgetGlassButtonColors(false)
        else -> ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = WidgetGlass.caption)
    }
    // The ring marks the real date independently of the selected day's native button fill.
    val ring = palette.error
    WorkspaceButton(onClick = onClick, modifier = modifier.heightIn(min = 40.dp).semantics {
        contentDescription = description
        selected = isSelected
    }, size = ButtonDefaults.Small, shape = RoundedCornerShape(8.dp), colors = colors, contentPadding = PaddingValues(0.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.sizeIn(minWidth = 25.dp, minHeight = 22.dp).drawBehind {
                if (isToday) drawCircle(ring, size.minDimension / 2f - 1.dp.toPx(), style = Stroke(1.4.dp.toPx()))
            }, contentAlignment = Alignment.Center) {
                val style = PicoTheme.typography.bodyMedium
                Text(cell.date.dayOfMonth.toString(), style = if (isSelected) style else style.onWidgetGlass())
            }
            val style = PicoTheme.typography.labelSmall
            Text(cell.lunarLabel, style = if (isSelected) style else style.onWidgetGlass(), maxLines = 1)
        }
    }
}
