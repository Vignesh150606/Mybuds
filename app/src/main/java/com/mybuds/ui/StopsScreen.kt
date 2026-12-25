package com.mybuds.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mybuds.R
import com.mybuds.trip.ALERT_KM
import com.mybuds.trip.Place
import com.mybuds.trip.Spot
import com.mybuds.trip.Stop
import com.mybuds.trip.Trip
import com.mybuds.trip.distanceText
import com.mybuds.trip.kmText
import com.mybuds.trip.parseKm
import com.mybuds.trip.sharedPlaceQuery
import kotlinx.coroutines.launch

private const val MAX_NAME = 40

class StopActions(
    val back: () -> Unit = {},
    val start: (Stop) -> Unit = {},
    val end: () -> Unit = {},
    val save: (Stop) -> Unit = {},
    val delete: (Stop) -> Unit = {},
    /** Asks for the position permission if needed, then gives where the phone is, or null. */
    val here: (onResult: (Spot?) -> Unit) -> Unit = {},
    val find: suspend (String) -> List<Place>? = { emptyList() },
    val showOnMap: (Stop) -> Unit = {},
    val tryAlert: () -> Unit = {},
    val openAppSettings: () -> Unit = {},
    val openLocationSettings: () -> Unit = {},
    val sharedDone: () -> Unit = {},
)

/** Saved bus and train stops, and the trip to one of them. [shared] is text sent here from a maps app. */
@Composable
fun StopsScreen(
    stops: List<Stop>,
    trip: Trip?,
    unrestricted: Boolean,
    locationOn: Boolean,
    trying: Boolean,
    shared: String?,
    actions: StopActions,
    needsPrecise: Boolean = false,
) {
    var editing by remember { mutableStateOf<Stop?>(null) }
    var finding by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shared) {
        if (shared == null) return@LaunchedEffect
        val query = sharedPlaceQuery(shared)
        if (query != null) finding = query
        else problem = "Maps doesn't say exactly where a dropped pin is. Copy its numbers in Maps, like 13.0827, 80.2707, and paste them in Find a place."
        actions.sharedDone()
    }
    fun new(name: String, spot: Spot) = Stop(System.currentTimeMillis(), name, spot)

    finding?.let { text ->
        FindDialog(text, actions.find, { finding = null }) {
            finding = null
            editing = new(it.name.take(MAX_NAME), it.spot)
        }
    }
    editing?.let { stop ->
        StopDialog(stop, isNew = stops.none { it.id == stop.id }, actions, { editing = null }) {
            editing = null
            actions.save(it)
        }
    }

    Page("Wake me at my stop", actions.back) {
        if (trip != null) item { TripCard(trip, actions.end) }
        if (needsPrecise) {
            item {
                Notice(
                    "Precise location is needed", "An approximate position can be off by kilometres. In app settings, open Permissions, Location, and turn on precise location.",
                    "Open app settings", actions.openAppSettings, Modifier.padding(bottom = 12.dp),
                )
            }
        }
        if (!locationOn) {
            item {
                Notice(
                    "Location is off", "Turn it on so your phone can tell when your stop is close.",
                    "Open location settings", actions.openLocationSettings, Modifier.padding(bottom = 12.dp),
                )
            }
        }
        if (stops.isNotEmpty() && !unrestricted) {
            item {
                Notice(
                    "Keep it running",
                    "Your phone may stop a trip in the background. In app settings, open Battery and allow background activity.",
                    "Open app settings", actions.openAppSettings, Modifier.padding(bottom = 12.dp),
                )
            }
        }
        if (stops.isEmpty()) {
            item { Note("Save the stop where you get off. Start a trip when you get on, and your buds tell you before you arrive.") }
        } else {
            item { SectionTitle("Your stops", top = 8) }
            item {
                Group {
                    stops.forEach { stop ->
                        val running = trip?.stop?.id == stop.id
                        RowBody(
                            stop.name, "Tells you ${distanceText(stop.alertMetres.toDouble())} before",
                            Modifier.clickable(onClickLabel = "Edit", role = Role.Button) { editing = stop },
                            icon = R.drawable.ic_place,
                        ) {
                            if (!running) {
                                FilledTonalButton(
                                    { actions.start(stop) },
                                    Modifier.semantics { contentDescription = "Start trip to ${stop.name}" },
                                ) { Text("Start") }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle("Add a stop") }
        item {
            Group {
                LinkRow(
                    "Save where I am now",
                    if (locating) "Finding where you are" else "Use this when you're standing at the stop",
                ) {
                    if (!locating) {
                        locating = true
                        problem = null
                        actions.here { spot ->
                            locating = false
                            if (spot == null) problem = "Couldn't find exactly where you are. Try again outside, with location on."
                            else editing = new("", spot)
                        }
                    }
                }
                LinkRow("Find a place", "Type its name, or share a place from Google Maps to Mybuds") {
                    problem = null
                    finding = ""
                }
            }
        }
        problem?.let { text -> item { Note(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, error = true) } }
        item { SectionTitle("Try it") }
        item {
            Group {
                RowBody("Hear the alert", "Pauses your music, switches to transparency, speaks and vibrates") {
                    FilledTonalButton(actions.tryAlert, enabled = !trying && trip == null) { Text(if (trying) "Playing" else "Play") }
                }
            }
        }
        item {
            Note("Your position can be lost in tunnels or some buses. Mybuds tells you when that happens, but for the first few rides keep an eye out too.")
        }
    }
}

@Composable
private fun TripCard(trip: Trip, end: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Edge).padding(bottom = 12.dp).clip(MaterialTheme.shapes.large)
            .background(colors.primaryContainer).padding(20.dp),
        Arrangement.spacedBy(4.dp),
    ) {
        val left = trip.metresLeft
        Text(
            if (trip.arrived) "Your stop is close" else "On the way to ${trip.stop.name}",
            style = MaterialTheme.typography.titleMedium, color = colors.onPrimaryContainer,
        )
        Text(
            when {
                trip.lost -> "Can't tell where you are"
                left == null -> "Finding where you are"
                else -> "${distanceText(left)} left"
            },
            style = MaterialTheme.typography.headlineMedium, color = colors.onPrimaryContainer,
        )
        Text(
            when {
                trip.arrived -> "${trip.stop.name} is next."
                trip.lost -> "Please watch for your stop yourself until this comes back."
                else -> "You'll be told ${distanceText(trip.stop.alertMetres.toDouble())} before."
            },
            style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer,
        )
        Button(end, Modifier.padding(top = 8.dp)) { Text(if (trip.arrived) "I'm awake" else "End trip") }
    }
}

@Composable
private fun FindDialog(first: String, find: suspend (String) -> List<Place>?, close: () -> Unit, onPick: (Place) -> Unit) {
    var text by remember { mutableStateOf(first) }
    var places by remember { mutableStateOf<List<Place>?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun search() {
        if (text.isBlank() || searching) return
        searching = true
        message = null
        scope.launch {
            val found = find(text.trim())
            places = found
            message = when {
                found == null -> "The search didn't work. Check your internet and try again."
                found.isEmpty() -> "Nothing found. Add the area or city."
                else -> null
            }
            searching = false
        }
    }
    // A place shared from Maps is looked up at once.
    LaunchedEffect(first) { search() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Find a place") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth(),
                    label = { Text("Stop and city") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                )
                message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error) }
                places.orEmpty().forEach { place ->
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium)
                            .clickable(role = Role.Button) { onPick(place) }.padding(8.dp),
                    ) {
                        Text(place.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Supporting(listOfNotNull(place.metresAway?.let { distanceText(it) + " away" }, place.address).joinToString(". "))
                    }
                }
            }
        },
        confirmButton = { TextButton(::search, enabled = text.isNotBlank() && !searching) { Text(if (searching) "Searching" else "Search") } },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StopDialog(stop: Stop, isNew: Boolean, actions: StopActions, close: () -> Unit, onSave: (Stop) -> Unit) {
    var name by remember { mutableStateOf(stop.name) }
    var km by remember { mutableStateOf(kmText(stop.alertMetres)) }
    var deleting by remember { mutableStateOf(false) }
    val metres = parseKm(km)
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete ${stop.name}?") },
            text = { Text("You can add it again later.") },
            confirmButton = {
                TextButton({
                    close()
                    actions.delete(stop)
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text("Keep") } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (isNew) "New stop" else "Edit stop") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                StopFields(name, { name = it }, km, { km = it })
                FlowRow {
                    TextButton({ actions.showOnMap(stop.copy(name = name)) }) { Text("Check on map") }
                    if (!isNew) TextButton({ deleting = true }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton({ onSave(stop.copy(name = name.trim(), alertMetres = metres!!)) }, enabled = name.isNotBlank() && metres != null) { Text("Save") }
        },
        dismissButton = { TextButton(close) { Text("Cancel") } },
    )
}

/** The name and the distance. Anything that isn't a usable distance is pointed out at once. */
@Composable
internal fun StopFields(name: String, onName: (String) -> Unit, km: String, onKm: (String) -> Unit) {
    val metres = parseKm(km)
    OutlinedTextField(
        name, { onName(it.take(MAX_NAME)) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Next),
    )
    OutlinedTextField(
        km, { onKm(it.take(6)) }, Modifier.fillMaxWidth(),
        label = { Text("Tell me this far before") }, suffix = { Text("km") }, singleLine = true,
        isError = metres == null,
        supportingText = {
            Text(
                if (metres == null) "Between ${ALERT_KM.start} and ${ALERT_KM.endInclusive.toInt()} km"
                else "Measured in a straight line. 0.5 is 500 m.",
            )
        },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
    )
}
