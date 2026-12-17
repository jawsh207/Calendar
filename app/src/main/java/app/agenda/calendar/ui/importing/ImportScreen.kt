package app.agenda.calendar.ui.importing

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.agenda.calendar.R
import app.agenda.calendar.data.EventDraft
import app.agenda.calendar.data.Repeat
import app.agenda.calendar.data.preferredCalendar
import app.agenda.calendar.ui.CalendarViewModel
import app.agenda.calendar.ui.components.BackTopBar
import app.agenda.calendar.ui.components.ChoiceDialog
import app.agenda.calendar.ui.components.ColorDot
import app.agenda.calendar.ui.components.EmptyState
import app.agenda.calendar.ui.components.Formats
import app.agenda.calendar.ui.components.ListRow
import app.agenda.calendar.ui.components.SEGMENT_GAP
import app.agenda.calendar.ui.components.SectionHeader
import app.agenda.calendar.ui.components.rememberFormats
import app.agenda.calendar.ui.components.segmentShape
import app.agenda.calendar.ui.event.accountLabel

/**
 * The events in an opened calendar file that holds several, with the calendar they'll go into.
 * Nothing is saved until Add all. Events the storage refuses stay listed, with a line saying so.
 * Also shown, with a message instead, for a file with no events to add. (A file with one event
 * opens in the editor.)
 */
@Composable
fun ImportScreen(viewModel: CalendarViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val formats = rememberFormats()
    val file by viewModel.fileEvents.collectAsStateWithLifecycle()
    val adding by viewModel.adding.collectAsStateWithLifecycle()
    val refused by viewModel.refused.collectAsStateWithLifecycle()
    val calendars by viewModel.calendars.collectAsStateWithLifecycle()
    val today by viewModel.today.collectAsStateWithLifecycle()
    var picked by rememberSaveable { mutableStateOf<Long?>(null) }
    var picking by remember { mutableStateOf(false) }

    // The events aren't kept if Android closes the app in the background, and the file may no
    // longer be readable then.
    LaunchedEffect(file) { if (file == null) onClose() }
    val events = file.orEmpty()
    val writable = calendars.orEmpty().filter { it.writable }
    val target = picked?.takeIf { id -> writable.any { it.id == id } } ?: preferredCalendar(calendars.orEmpty(), viewModel.lastCalendar.value)

    Scaffold(
        topBar = {
            BackTopBar(stringResource(R.string.import_title), onClose, actions = {
                if (events.isNotEmpty()) {
                    Button(
                        onClick = { viewModel.addFileEvents(target) },
                        enabled = !adding && calendars != null,
                        modifier = Modifier.padding(end = 8.dp),
                    ) { Text(stringResource(if (adding) R.string.import_adding else R.string.import_add_all)) }
                }
            })
        },
    ) { padding ->
        if (events.isEmpty()) {
            if (file != null) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    EmptyState(Icons.Outlined.EventBusy, stringResource(R.string.import_empty_title), stringResource(R.string.import_empty_body))
                }
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp),
            verticalArrangement = Arrangement.spacedBy(SEGMENT_GAP),
        ) {
            item { SectionHeader(stringResource(R.string.import_into)) }
            item {
                val chosen = writable.firstOrNull { it.id == target }
                ListRow(
                    icon = Icons.Outlined.CalendarToday,
                    title = chosen?.name ?: stringResource(R.string.personal),
                    summary = chosen?.let { accountLabel(context, it.accountName, it.local) } ?: stringResource(R.string.on_this_phone),
                    iconTint = chosen?.let { Color(it.color) },
                    shape = segmentShape(0, 1),
                    onClick = { if (!adding) picking = true },
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            item { SectionHeader(pluralStringResource(R.plurals.event_count, events.size, events.size)) }
            if (refused) {
                item {
                    Text(
                        stringResource(R.string.import_refused),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 8.dp),
                    )
                }
            }
            itemsIndexed(events) { index, event ->
                ListRow(
                    icon = if (event.repeat == Repeat.None) Icons.Outlined.Event else Icons.Outlined.Repeat,
                    title = event.title.ifBlank { stringResource(R.string.no_title) },
                    summary = listOf(whenText(event, formats, today.year), event.location).filter { it.isNotBlank() }.joinToString(" · "),
                    shape = segmentShape(index, events.size),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
        }
    }

    if (picking) {
        ChoiceDialog(
            title = stringResource(R.string.calendar),
            choices = writable,
            selected = writable.firstOrNull { it.id == target },
            label = { "${it.name} · ${accountLabel(context, it.accountName, it.local)}" },
            onPick = { picked = it.id; picking = false },
            onDismiss = { picking = false },
            leading = { ColorDot(it.color) },
        )
    }
}

/** When an event in the list is: its day, or first and last days, and its times unless it's all day. */
@Composable
private fun whenText(event: EventDraft, formats: Formats, thisYear: Int): String {
    val day = { date: java.time.LocalDate -> (if (date.year == thisYear) formats.weekdayShortDay else formats.dayYear).format(date) }
    val sameDay = event.startDate == event.endDate
    return when {
        event.allDay && sameDay -> "${day(event.startDate)} · ${stringResource(R.string.all_day)}"
        event.allDay -> stringResource(R.string.time_range, day(event.startDate), day(event.endDate))
        event.start == event.end -> "${day(event.startDate)} · ${formats.time.format(event.startTime)}"
        sameDay -> "${day(event.startDate)} · ${stringResource(R.string.time_range, formats.time.format(event.startTime), formats.time.format(event.endTime))}"
        else -> stringResource(
            R.string.time_range,
            "${day(event.startDate)}, ${formats.time.format(event.startTime)}",
            "${day(event.endDate)}, ${formats.time.format(event.endTime)}",
        )
    }
}
