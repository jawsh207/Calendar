package app.agenda.calendar.data

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading "add to calendar" web links. */
class CalendarLinkTest {
    private val now = LocalDateTime.of(2026, 11, 20, 14, 20)

    private fun read(link: String) = draftFromLink(link, ZoneId.of("America/New_York"), now)

    @Test
    fun googleLink() {
        val event = read("https://calendar.google.com/calendar/render?action=TEMPLATE&text=Lunch+%26+talk&dates=20261123T170000Z%2F20261123T180000Z&details=Bring%20notes&location=Caf%C3%A9")!!
        assertEquals("Lunch & talk", event.title)
        assertEquals("Bring notes", event.description)
        assertEquals("Café", event.location)
        assertEquals(LocalDateTime.of(2026, 11, 23, 12, 0), event.start)
        assertEquals(LocalDateTime.of(2026, 11, 23, 13, 0), event.end)
    }

    @Test
    fun googleTimeZoneDaysAndRepeats() {
        val timed = read("https://www.google.com/calendar/event?action=TEMPLATE&dates=20261123T090000/20261123T100000&ctz=America/Los_Angeles&recur=RRULE:FREQ%3DWEEKLY")!!
        assertEquals(LocalTime.of(12, 0), timed.startTime)
        assertEquals(Repeat.Weekly, timed.repeat)
        val days = read("https://calendar.google.com/calendar/u/0/r/eventedit?text=Trip&dates=20261123/20261125")!!
        assertTrue(days.allDay)
        assertEquals(LocalDate.of(2026, 11, 24), days.endDate)
    }

    @Test
    fun outlookLink() {
        val event = read("https://outlook.live.com/calendar/0/deeplink/compose?subject=Review&startdt=2026-11-23T09:00:00-08:00&enddt=2026-11-23T17:30:00Z")!!
        assertEquals("Review", event.title)
        assertEquals(LocalTime.of(12, 0), event.startTime)
        assertEquals(LocalTime.of(12, 30), event.endTime)
        val day = read("https://outlook.office.com/owa/?path=/calendar/action/compose&rru=addevent&allday=true&startdt=2026-11-23T00:00:00Z&enddt=2026-11-24T00:00:00Z")!!
        assertEquals(LocalDate.of(2026, 11, 23), day.startDate)
        assertEquals(LocalDate.of(2026, 11, 23), day.endDate)
    }

    @Test
    fun yahooLink() {
        val event = read("https://calendar.yahoo.com/?v=60&title=Concert&st=20261124T010000Z&dur=0230&in_loc=Blue%20Hall")!!
        assertEquals(LocalDateTime.of(2026, 11, 23, 20, 0), event.start)
        assertEquals(LocalTime.of(22, 30), event.endTime)
        assertEquals("Blue Hall", event.location)
    }

    @Test
    fun linkWithoutATimeGetsTheNextHour() {
        assertEquals(LocalDateTime.of(2026, 11, 20, 15, 0), read("https://calendar.google.com/calendar/render?action=TEMPLATE&text=Call")!!.start)
    }

    @Test
    fun otherLinksAreLeftAlone() {
        assertNull(read("https://calendar.google.com/calendar/event?eid=abc"))
        assertNull(read("https://www.google.com/search?q=calendar&action=TEMPLATE"))
        assertNull(read("https://outlook.live.com/mail/0/"))
        assertNull(read("https://example.com/?title=x"))
    }
}
