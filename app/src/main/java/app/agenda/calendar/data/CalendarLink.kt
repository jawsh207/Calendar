package app.agenda.calendar.data

import java.net.URLDecoder
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId

/** A web address's query as names and values, decoded. A value that can't be decoded is kept as written. */
private fun queryOf(link: String): Map<String, String> = link.substringBefore('#').substringAfter('?', "").split('&')
    .filter { '=' in it }
    .associate { part ->
        val value = part.substringAfter('=')
        part.substringBefore('=').lowercase() to runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
    }

/**
 * Reads an "add to calendar" web link as a new event: the links websites and emails make for
 * Google Calendar, Outlook and Yahoo. Everything about the event is in the link itself, so
 * nothing is fetched. Times come out on the clock in [phone]; a link without one gets the
 * next whole hour after [now]. Null when the link isn't one of these.
 */
fun draftFromLink(link: String, phone: ZoneId, now: LocalDateTime): EventDraft? {
    val address = link.substringAfter("://", "").substringBefore('#').substringBefore('?')
    val host = address.substringBefore('/').lowercase()
    val path = "/" + address.substringAfter('/', "").trimEnd('/')
    val query = queryOf(link)
    return when {
        host == "calendar.google.com" || host == "www.google.com" && path.startsWith("/calendar") ->
            if (query["action"].equals("TEMPLATE", ignoreCase = true) || path.endsWith("/eventedit")) googleDraft(query, phone, now) else null
        host.startsWith("outlook.") ->
            if (path.endsWith("/compose") || query["rru"].equals("addevent", ignoreCase = true)) outlookDraft(query, phone, now) else null
        host == "calendar.yahoo.com" -> if ("title" in query || "st" in query) yahooDraft(query, phone, now) else null
        else -> null
    }
}

/** The event from [begin] to [end], or at the next whole hour when there's no [begin]. */
private fun linkDraft(begin: WrittenTime?, end: WrittenTime?, allDay: Boolean, phone: ZoneId, now: LocalDateTime, length: Duration = Duration.ofHours(1)): EventDraft =
    if (begin == null) newDraft(now.toLocalDate(), null, now, 60, -1, null) else {
        // An all-day event stays on the day written, whatever time zone came with it.
        val read = { time: WrittenTime -> if (allDay) time.local else time.on(phone) }
        draftBetween(read(begin), end?.let(read), allDay, length)
    }

/** Google's: dates=START/END, with ctz naming the time zone, and recur holding a repeat rule. */
private fun googleDraft(query: Map<String, String>, phone: ZoneId, now: LocalDateTime): EventDraft {
    val zone = zoneNamed(query["ctz"])
    val dates = query["dates"].orEmpty().split('/')
    val begin = writtenTime(dates.first(), zone)
    val draft = linkDraft(begin, writtenTime(dates.getOrNull(1), zone), begin?.dateOnly == true, phone, now)
    val rule = query["recur"]?.lines()?.map { it.trim() }?.firstOrNull { it.startsWith("RRULE:", ignoreCase = true) }?.substring("RRULE:".length)
    val dayShift = if (begin == null) 0 else draft.startDate.toEpochDay() - begin.local.toLocalDate().toEpochDay()
    return draft.copy(
        title = query["text"].orEmpty(),
        location = query["location"].orEmpty(),
        description = query["details"].orEmpty(),
        repeat = repeatOf(rule?.let { shiftWeekdays(it, dayShift) }),
    )
}

/** Outlook's: startdt and enddt, with allday=true for whole days. */
private fun outlookDraft(query: Map<String, String>, phone: ZoneId, now: LocalDateTime): EventDraft {
    val begin = writtenTime(query["startdt"])
    val allDay = begin?.dateOnly == true || query["allday"].equals("true", ignoreCase = true)
    return linkDraft(begin, writtenTime(query["enddt"]), allDay, phone, now).copy(
        title = query["subject"].orEmpty(),
        location = query["location"].orEmpty(),
        description = query["body"].orEmpty(),
    )
}

/** Yahoo's: st and et, or a length in dur as hours and minutes ("0130"), or dur=allday. */
private fun yahooDraft(query: Map<String, String>, phone: ZoneId, now: LocalDateTime): EventDraft {
    val begin = writtenTime(query["st"])
    val dur = query["dur"].orEmpty()
    val allDay = begin?.dateOnly == true || dur.equals("allday", ignoreCase = true)
    val length = if (Regex("""\d{4}""").matches(dur)) Duration.ofMinutes(dur.take(2).toLong() * 60 + dur.drop(2).toLong()) else Duration.ofHours(1)
    return linkDraft(begin, writtenTime(query["et"]), allDay, phone, now, length).copy(
        title = query["title"].orEmpty(),
        location = query["in_loc"].orEmpty(),
        description = query["desc"].orEmpty(),
    )
}
