package app.agenda.calendar.data

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * A time as a calendar file or link writes it: "20261123T090000Z", "2026-11-23T09:00:00-05:00" or
 * just a day, "20261123". [zone] is the time zone it's in, or null when it names none and means
 * the clock wherever it's read.
 */
data class WrittenTime(val local: LocalDateTime, val zone: ZoneId?, val dateOnly: Boolean) {
    /** The same moment on the clock in [phone]. A day on its own is that day everywhere. */
    fun on(phone: ZoneId): LocalDateTime =
        if (dateOnly || zone == null) local else local.atZone(zone).withZoneSameInstant(phone).toLocalDateTime()
}

private val timePattern = Regex("""^(\d{4})-?(\d{2})-?(\d{2})(?:[Tt ](\d{2}):?(\d{2})(?::?(\d{2}))?(?:\.\d+)?([Zz]|[+\- ]\d{2}:?\d{2})?)?$""")

/**
 * Reads a time from a calendar file or link. [named] is the time zone given beside it, used when
 * the time carries none itself. Null when it isn't a time.
 */
fun writtenTime(text: String?, named: ZoneId? = null): WrittenTime? = runCatching {
    val match = timePattern.matchEntire(text?.trim().orEmpty()) ?: return null
    val (year, month, day, hour, minute, second, offset) = match.destructured
    val date = LocalDate.of(year.toInt(), month.toInt(), day.toInt())
    if (hour.isEmpty()) return WrittenTime(date.atStartOfDay(), null, dateOnly = true)
    val zone = when {
        offset.isEmpty() -> named
        offset.equals("Z", ignoreCase = true) -> ZoneOffset.UTC
        // A "+" left bare in a link reads as a space.
        else -> ZoneOffset.of(offset.replace(' ', '+'))
    }
    WrittenTime(date.atTime(hour.toInt(), minute.toInt(), second.toIntOrNull() ?: 0), zone, dateOnly = false)
}.getOrNull()

/**
 * The time zone called [name] in a calendar file. Besides the usual "America/New_York" it
 * reads names with something in front ("/mozilla.org/20050126_1/America/New_York") and, through
 * [windowsZone], the Windows names Outlook writes ("Eastern Standard Time"). Null when unknown.
 */
fun zoneNamed(name: String?, windowsZone: (String) -> String? = { null }): ZoneId? {
    val plain = name?.trim()?.trim('"')?.ifEmpty { null } ?: return null
    val parts = plain.split('/').filter { it.isNotEmpty() }
    val tries = listOf(plain) + (3 downTo 2).filter { parts.size > it }.map { parts.takeLast(it).joinToString("/") }
    return tries.firstNotNullOfOrNull { id -> runCatching { ZoneId.of(id, ZoneId.SHORT_IDS) }.getOrNull() }
        ?: windowsZone(plain)?.let { id -> runCatching { ZoneId.of(id) }.getOrNull() }
}

/**
 * An event for the editor from times read elsewhere, already on the phone's clock. An all-day
 * event's [end] is the day after its last, as files and links write it; with no [end] it's one
 * day, and a timed event lasts [length].
 */
fun draftBetween(begin: LocalDateTime, end: LocalDateTime?, allDay: Boolean, length: Duration = Duration.ofHours(1)): EventDraft {
    if (allDay) {
        val first = begin.toLocalDate()
        val last = end?.toLocalDate()?.minusDays(1)?.takeUnless { it.isBefore(first) } ?: first
        return EventDraft(allDay = true, startDate = first, startTime = LocalTime.of(9, 0), endDate = last, endTime = LocalTime.of(10, 0))
    }
    val stop = end?.takeUnless { it.isBefore(begin) } ?: begin.plus(length)
    return EventDraft(startDate = begin.toLocalDate(), startTime = begin.toLocalTime(), endDate = stop.toLocalDate(), endTime = stop.toLocalTime())
}

private val dayNames = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")

/**
 * Moves the weekdays a weekly [rule] names by [days]. Needed when an event's time falls on
 * another day on the phone's clock: Monday at 11 PM in Los Angeles is Tuesday in New York.
 * Other rules are returned as they are.
 */
fun shiftWeekdays(rule: String, days: Long): String {
    if (days == 0L || !rule.uppercase().split(';').contains("FREQ=WEEKLY")) return rule
    return rule.split(';').joinToString(";") { part ->
        if (!part.startsWith("BYDAY=", ignoreCase = true)) return@joinToString part
        "BYDAY=" + part.substringAfter('=').split(',').joinToString(",") { day ->
            val at = dayNames.indexOf(day.trim().uppercase())
            if (at < 0) day else dayNames[Math.floorMod(at + days, 7L).toInt()]
        }
    }
}

/** One line of a calendar file: its name, its settings (such as TZID) and its value. */
private class FileLine(val name: String, val settings: Map<String, String>, val value: String)

/** Splits "DTSTART;TZID=Europe/Paris:20261123T090000" up. A colon inside quotes isn't the one before the value. */
private fun fileLine(text: String): FileLine? {
    val pieces = mutableListOf<String>()
    var quoted = false
    var from = 0
    for (i in text.indices) {
        when (text[i]) {
            '"' -> quoted = !quoted
            ';' -> if (!quoted) { pieces += text.substring(from, i); from = i + 1 }
            ':' -> if (!quoted) {
                pieces += text.substring(from, i)
                val settings = pieces.drop(1).associate { it.substringBefore('=').uppercase() to it.substringAfter('=', "").trim('"') }
                return FileLine(pieces.first().trim().uppercase(), settings, text.substring(i + 1))
            }
        }
    }
    return null
}

/** Text with a file's escapes undone: "\n" is a new line, "\," a comma. */
private fun plainText(text: String): String =
    Regex("""\\(.)""").replace(text) { match -> match.groupValues[1].let { if (it.equals("n", ignoreCase = true)) "\n" else it } }

/** The lines of one event in a file, and when its alarms go off. */
private class FileEvent {
    val lines = mutableListOf<FileLine>()
    val alarms = mutableListOf<FileLine>()

    fun line(name: String): FileLine? = lines.firstOrNull { it.name == name }
    fun text(name: String): String = line(name)?.value?.let(::plainText)?.trim().orEmpty()
}

/**
 * Reads the events out of a calendar file (.ics, the kind attached to invitations, tickets and
 * bookings) as new events, on the clock in [phone], earliest first. Cancelled events and ones
 * without a readable start are left out. [windowsZone] looks up Outlook's time zone names.
 *
 * A series with a changed or cancelled repeat has that repeat skipped; the changed one is an
 * event of its own in the list. Extra one-off repeats (RDATE) aren't read, and a time zone that
 * can't be recognised is taken as the phone's.
 */
fun readCalendarFile(text: String, phone: ZoneId, windowsZone: (String) -> String? = { null }): List<EventDraft> {
    // Long lines are folded: a line starting with a space carries on the one before.
    val unfolded = text.removePrefix("\uFEFF").replace(Regex("\r\n?"), "\n").replace(Regex("\n[ \t]"), "")
    val events = mutableListOf<FileEvent>()
    val inside = ArrayDeque<String>()
    for (line in unfolded.lineSequence().mapNotNull(::fileLine)) {
        when (line.name) {
            "BEGIN" -> {
                inside.addLast(line.value.trim().uppercase())
                if (inside.last() == "VEVENT") events += FileEvent()
            }
            "END" -> inside.removeLastOrNull()
            else -> when {
                inside.lastOrNull() == "VEVENT" -> events.last().lines += line
                inside.lastOrNull() == "VALARM" && line.name == "TRIGGER" && "VEVENT" in inside -> events.last().alarms += line
            }
        }
    }

    val time = { line: FileLine?, value: String? -> writtenTime(value, zoneNamed(line?.settings?.get("TZID"), windowsZone)) }
    // The repeats each series has changed or cancelled, by the series' id.
    val replaced = events.filter { it.line("RECURRENCE-ID") != null }
        .groupBy({ it.text("UID") }, { event -> event.line("RECURRENCE-ID").let { time(it, it?.value) } })

    return events.filter { it.text("STATUS").uppercase() != "CANCELLED" }.mapNotNull { event ->
        val startLine = event.line("DTSTART")
        val start = time(startLine, startLine?.value) ?: return@mapNotNull null
        val allDay = start.dateOnly
        val begin = start.on(phone)
        val length = durationMillis(event.text("DURATION"))?.takeIf { it >= 0 }?.let(Duration::ofMillis)
        val end = event.line("DTEND").let { time(it, it?.value) }?.on(phone) ?: length?.let { begin.plus(it) }
        val change = event.line("RECURRENCE-ID") != null
        val rule = event.line("RRULE")?.value?.trim()?.takeIf { it.isNotEmpty() && !change }
        val dayShift = begin.toLocalDate().toEpochDay() - start.local.toLocalDate().toEpochDay()
        val skips = if (rule == null) emptyList() else {
            val listed = event.lines.filter { it.name == "EXDATE" }.flatMap { line -> line.value.split(',').map { time(line, it) } }
            (listed + replaced[event.text("UID")].orEmpty()).filterNotNull().map { skip ->
                // Some apps skip a timed repeat by its day alone.
                if (skip.dateOnly && !allDay) start.copy(local = skip.local.toLocalDate().atTime(start.local.toLocalTime())).on(phone) else skip.on(phone)
            }.distinct()
        }
        draftBetween(begin, end, allDay, length = Duration.ZERO).copy(
            title = event.text("SUMMARY"),
            location = event.text("LOCATION"),
            description = event.text("DESCRIPTION"),
            repeat = repeatOf(rule?.let { shiftWeekdays(it, dayShift) }),
            reminders = event.alarms.mapNotNull { alarm ->
                // Only alarms set from the start, before it: the storage keeps no other kind.
                val before = durationMillis(alarm.value)?.takeIf { alarm.settings["RELATED"]?.uppercase() != "END" && it <= 0 }
                before?.let { (-it / 60_000).toInt() }
            }.distinct().sorted(),
            skipped = skips,
        )
    }.sortedBy { it.start }
}
