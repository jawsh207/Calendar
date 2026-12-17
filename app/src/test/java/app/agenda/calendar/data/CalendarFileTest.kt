package app.agenda.calendar.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading events out of .ics files. */
class CalendarFileTest {
    private val newYork = ZoneId.of("America/New_York")

    private fun read(vararg events: String) = readCalendarFile(
        "BEGIN:VCALENDAR\n" + events.joinToString("") { "BEGIN:VEVENT\n${it.trimIndent()}\nEND:VEVENT\n" } + "END:VCALENDAR", newYork,
    ) { if (it == "Pacific Standard Time") "America/Los_Angeles" else null }

    @Test
    fun readsAnInvitation() {
        val event = read(
            """
            SUMMARY:Lunch\, with Sam
            LOCATION;LANGUAGE=en:Café Rosa
            DESCRIPTION:First line\nSecond li
             ne
            DTSTART;TZID="Europe/Paris":20261123T180000
            DTEND;TZID=Europe/Paris:20261123T193000
            BEGIN:VALARM
            ACTION:DISPLAY
            DESCRIPTION:Not the notes
            TRIGGER:-PT15M
            END:VALARM
            """,
        ).single()
        assertEquals("Lunch, with Sam", event.title)
        assertEquals("Café Rosa", event.location)
        assertEquals("First line\nSecond line", event.description)
        assertEquals(LocalDateTime.of(2026, 11, 23, 12, 0), event.start)
        assertEquals(LocalDateTime.of(2026, 11, 23, 13, 30), event.end)
        assertEquals(listOf(15), event.reminders)
    }

    @Test
    fun readsWindowsLineEndsAndFoldedLines() {
        val text = "\uFEFFBEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nSUMMARY:Long ti\r\n tle\r\nDTSTART:20261123T140000Z\r\nDURATION:PT45M\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val event = readCalendarFile(text, newYork).single()
        assertEquals("Long title", event.title)
        assertEquals(LocalTime.of(9, 0), event.startTime)
        assertEquals(LocalTime.of(9, 45), event.endTime)
    }

    @Test
    fun allDayEventsEndOnTheirLastDay() {
        val (one, three) = read("DTSTART;VALUE=DATE:20261123", "DTSTART;VALUE=DATE:20261124\nDTEND;VALUE=DATE:20261127")
        assertTrue(one.allDay)
        assertEquals(LocalDate.of(2026, 11, 23), one.endDate)
        assertEquals(LocalDate.of(2026, 11, 24), three.startDate)
        assertEquals(LocalDate.of(2026, 11, 26), three.endDate)
    }

    @Test
    fun knowsOutlooksTimeZones() {
        val event = read("DTSTART;TZID=Pacific Standard Time:20261123T090000").single()
        assertEquals(LocalTime.of(12, 0), event.startTime)
    }

    @Test
    fun weekdaysMoveWithTheTimeZone() {
        val event = read("DTSTART;TZID=America/Los_Angeles:20261123T230000\nRRULE:FREQ=WEEKLY;BYDAY=MO,SU").single()
        assertEquals(LocalDateTime.of(2026, 11, 24, 2, 0), event.start)
        assertEquals(Repeat.Custom("FREQ=WEEKLY;BYDAY=TU,MO"), event.repeat)
    }

    @Test
    fun changedRepeatsReplaceTheOriginal() {
        val events = read(
            "UID:a\nSUMMARY:Class\nDTSTART:20261102T140000Z\nRRULE:FREQ=WEEKLY\nEXDATE:20261109T140000Z",
            "UID:a\nSUMMARY:Class, moved\nRECURRENCE-ID:20261116T140000Z\nDTSTART:20261117T140000Z",
            "UID:a\nSTATUS:CANCELLED\nRECURRENCE-ID:20261123T140000Z\nDTSTART:20261123T140000Z",
        )
        assertEquals(listOf("Class", "Class, moved"), events.map { it.title })
        assertEquals(listOf(9, 16, 23), events[0].skipped.map { it.dayOfMonth })
        assertEquals("20261109T140000Z,20261116T140000Z,20261123T140000Z", events[0].skippedText(newYork))
        assertEquals(Repeat.None, events[1].repeat)
    }

    @Test
    fun skippedDaysOfAnAllDaySeries() {
        val event = read("DTSTART;VALUE=DATE:20261102\nRRULE:FREQ=DAILY\nEXDATE;VALUE=DATE:20261104,20261105").single()
        assertEquals("20261104,20261105", event.skippedText(newYork))
    }

    @Test
    fun leavesOutWhatItCannotRead() {
        assertTrue(readCalendarFile("<html>Not found</html>", newYork).isEmpty())
        assertTrue(read("SUMMARY:No time", "STATUS:CANCELLED\nDTSTART:20261123T140000Z", "DTSTART:20261399").isEmpty())
        assertNull(writtenTime("soon"))
        assertNull(zoneNamed("Somewhere/Else/Entirely/Unknown"))
        assertEquals(newYork, zoneNamed("/mozilla.org/20050126_1/America/New_York"))
    }
}
