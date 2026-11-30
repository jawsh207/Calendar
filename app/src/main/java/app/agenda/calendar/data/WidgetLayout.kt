package app.agenda.calendar.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * What the home screen widgets show, worked out without a phone so it can be tested: the
 * agenda widget's days, the month widget's cells, and the made-up events their previews in the
 * launcher's widget list show. The widgets themselves only draw these.
 */

/** How many days ahead, today included, the agenda widget lists. */
const val AGENDA_WIDGET_DAYS = 30

/** The most event dots a day in the month widget shows; more than this still shows this many. */
const val MONTH_WIDGET_DOTS = 3

/**
 * The agenda widget's list: each day from [today] for [AGENDA_WIDGET_DAYS] days that has
 * something on, with what's on it in the app's order. Today is always there, even when it's
 * empty, so the widget can say nothing is planned rather than starting on a later day without
 * saying so.
 */
fun agendaWidgetDays(occurrences: List<Occurrence>, today: LocalDate): List<Pair<LocalDate, List<Occurrence>>> =
    agendaDays(occurrences, today, AGENDA_WIDGET_DAYS, alwaysShow = setOf(today))

/**
 * One day in the month widget's grid. [inMonth] is false for the days from the months either
 * side that fill the first and last rows. [dots] holds the colours of its first few events, in
 * the order the app lists them.
 */
data class MonthWidgetCell(val date: LocalDate, val inMonth: Boolean, val today: Boolean, val dots: List<Int>)

/** The month the month widget shows: this month moved on by [offset] months (back when negative). */
fun monthWidgetMonth(today: LocalDate, offset: Int): YearMonth = YearMonth.from(today).plusMonths(offset.toLong())

/**
 * The 42 cells (six weeks starting on [firstDay]) of the month widget for [month], the same
 * days as the app's Month view. Each gets a dot per event on it, up to [MONTH_WIDGET_DOTS].
 */
fun monthWidgetCells(
    month: YearMonth,
    firstDay: DayOfWeek,
    occurrences: List<Occurrence>,
    today: LocalDate,
): List<MonthWidgetCell> = monthGrid(month, firstDay).map { day ->
    MonthWidgetCell(
        date = day,
        inMonth = YearMonth.from(day) == month,
        today = day == today,
        dots = occurrencesOn(occurrences, day).take(MONTH_WIDGET_DOTS).map { it.color },
    )
}

/**
 * One made-up event for the widget previews: [days] after today (before, when negative), at
 * [start] for [minutes], or all day when [start] is null, in [color].
 */
private class Sample(val days: Long, val start: LocalTime?, val minutes: Long, val color: Int)

private val samples = listOf(
    Sample(0, LocalTime.of(9, 0), 30, calendarColors[6]),
    Sample(0, LocalTime.of(12, 30), 60, calendarColors[4]),
    Sample(1, null, 0, calendarColors[9]),
    Sample(2, LocalTime.of(18, 0), 60, calendarColors[2]),
    Sample(4, LocalTime.of(10, 0), 60, calendarColors[7]),
    Sample(-3, LocalTime.of(14, 0), 60, calendarColors[6]),
    Sample(-8, null, 0, calendarColors[3]),
    Sample(9, LocalTime.of(19, 30), 120, calendarColors[0]),
    Sample(13, LocalTime.of(8, 0), 60, calendarColors[4]),
)

/**
 * The made-up week or two of events the widget previews show, so the launcher's widget list
 * pictures a widget in use without reading anyone's calendar. Titles are taken from [titles] in
 * turn (they come from the app's translated strings); there are always a couple today.
 */
fun previewOccurrences(today: LocalDate, titles: List<String>, zone: ZoneId = ZoneId.systemDefault()): List<Occurrence> =
    samples.mapIndexed { i, sample ->
        val day = today.plusDays(sample.days)
        val title = titles[i % titles.size]
        if (sample.start == null) {
            occurrenceOf(
                eventId = i + 1L, calendarId = 1, title = title, location = "", color = sample.color, allDay = true,
                begin = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
                end = day.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
                recurring = false, zone = zone,
            )
        } else {
            val begin = day.atTime(sample.start).atZone(zone)
            occurrenceOf(
                eventId = i + 1L, calendarId = 1, title = title, location = "", color = sample.color, allDay = false,
                begin = begin.toInstant().toEpochMilli(),
                end = begin.plusMinutes(sample.minutes).toInstant().toEpochMilli(),
                recurring = false, zone = zone,
            )
        }
    }
