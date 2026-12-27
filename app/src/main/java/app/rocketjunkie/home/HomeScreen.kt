package app.rocketjunkie.home

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.CancellationSignal
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.telemetry.LocalUsage
import app.rocketjunkie.telemetry.UsageEvent
import app.rocketjunkie.visibility.GeoPoint
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration

/** Why the phone's location could not be used. */
private enum class LocationProblem { NoPermission, SwitchedOff, NoLocation }

/**
 * Where the user sets Home: from the phone's approximate location, or by typing it. Home is written
 * to [store] and nowhere else. [onDone] is called once Home is set, or on Back.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeRoute(store: HomeStore, onDone: () -> Unit) {
    val context = LocalContext.current
    val usage = LocalUsage.current
    val saved = remember(store) { store.home() }
    var latitude by rememberSaveable { mutableStateOf(saved?.latitude?.let(::formatCoordinate).orEmpty()) }
    var longitude by rememberSaveable { mutableStateOf(saved?.longitude?.let(::formatCoordinate).orEmpty()) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<LocationProblem?>(null) }
    // Typing coordinates is the way round, so it stays folded away until asked for or needed.
    var typing by rememberSaveable { mutableStateOf(false) }
    var savedAs by rememberSaveable { mutableStateOf(saved?.let { formatCoordinate(it.latitude) to formatCoordinate(it.longitude) }) }
    // Non-null while the phone is looking for itself.
    var search by remember { mutableStateOf<CancellationSignal?>(null) }
    // True once Home has been set from where the phone recently was, while a fresh fix is still awaited.
    var refining by rememberSaveable { mutableStateOf(false) }

    /** A location found late must not overwrite what the user has done since. */
    fun stopSearching() {
        search?.cancel()
        search = null
        refining = false
    }
    DisposableEffect(Unit) { onDispose { search?.cancel() } }

    fun set(point: GeoPoint, how: UsageEvent) {
        stopSearching()
        store.setHome(point)
        // How it was set (#87), never where; the phone's way also says how long the wait was (#92).
        usage(how)
        onDone()
    }

    /** Saves what was typed, or says it is not a place. Used by Save and by the keyboard's Done key. */
    fun saveTyped() {
        val point = parsePoint(latitude, longitude)
        if (point == null) invalid = true else set(point, UsageEvent.HomeSetTyped)
    }

    // While a coordinate field has focus, keep Save in view above the keyboard (#95). The scroll
    // area only knows the keyboard's height through imePadding, so this waits for it to settle.
    var fieldFocused by remember { mutableStateOf(false) }
    val saveInView = remember { BringIntoViewRequester() }
    val keyboardHeight = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(fieldFocused, keyboardHeight, invalid) {
        if (fieldFocused && keyboardHeight > 0) saveInView.bringIntoView()
    }

    fun fail(why: LocationProblem) {
        problem = why
        typing = true
    }

    fun findPhone() {
        stopSearching()
        problem = null
        if (!isLocationSwitchedOn(context)) return fail(LocationProblem.SwitchedOff)
        val cancel = CancellationSignal()
        search = cancel
        val startedAt = SystemClock.elapsedRealtime()
        requestCoarseLocation(
            context,
            cancel,
            // The wait can be long, so a recent place is Home at once and the fresh fix refines it.
            onEstimate = { estimate ->
                store.setHome(estimate)
                savedAs = formatCoordinate(estimate.latitude) to formatCoordinate(estimate.longitude)
                refining = true
            },
        ) { found ->
            search = null
            refining = false
            if (found == null) {
                fail(LocationProblem.NoLocation)
            } else {
                set(found, UsageEvent.forPhoneLocationWait(Duration.ofMillis(SystemClock.elapsedRealtime() - startedAt)))
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) findPhone() else fail(LocationProblem.NoPermission)
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
            TextButton(onClick = onDone, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.back))
            }
            Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(
                    Icons.Outlined.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp),
                )
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.home_explanation), color = MaterialTheme.colorScheme.onSurfaceVariant)
                savedAs?.let { (savedLatitude, savedLongitude) ->
                    SavedCard(
                        stringResource(R.string.home_saved_at, savedLatitude, savedLongitude),
                        onRemove = { confirmRemove = true },
                    )
                    // Removing Home is asked about (#89): it stops following for you, but what is already followed stays followed.
                    if (confirmRemove) {
                        AlertDialog(
                            onDismissRequest = { confirmRemove = false },
                            title = { Text(stringResource(R.string.home_remove_title)) },
                            text = { Text(stringResource(R.string.home_remove_body)) },
                            confirmButton = {
                                TextButton(onClick = {
                                    confirmRemove = false
                                    stopSearching()
                                    store.clear()
                                    latitude = ""
                                    longitude = ""
                                    invalid = false
                                    savedAs = null
                                }) { Text(stringResource(R.string.home_remove_confirm)) }
                            },
                            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.home_remove_cancel)) } },
                        )
                    }
                }
                Button(
                    onClick = {
                        if (hasCoarseLocationPermission(context)) findPhone()
                        else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    },
                    enabled = search == null,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(top = 8.dp),
                ) {
                    if (search != null) CircularProgressIndicator(modifier = Modifier.padding(end = 10.dp).size(18.dp), strokeWidth = 2.dp)
                    Text(stringResource(if (search == null) R.string.home_use_phone else R.string.home_finding))
                }
                if (search != null) {
                    // Announced as it appears, for TalkBack. The wait can run to half a minute.
                    Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            stringResource(if (refining) R.string.home_refining else R.string.home_finding_detail),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                problem?.let {
                    val text = when (it) {
                        LocationProblem.NoPermission -> R.string.home_no_permission
                        LocationProblem.SwitchedOff -> R.string.home_location_off
                        LocationProblem.NoLocation -> R.string.home_no_location
                    }
                    Text(stringResource(text), color = MaterialTheme.colorScheme.error)
                    // Both of these are put right in the phone's location settings.
                    if (it != LocationProblem.NoPermission) {
                        val action = if (it == LocationProblem.SwitchedOff) R.string.home_turn_on else R.string.home_open_settings
                        OutlinedButton(onClick = { openLocationSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(action))
                        }
                    }
                }
                if (!typing) {
                    TextButton(onClick = { typing = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(stringResource(R.string.home_enter_coordinates))
                    }
                } else {
                    Text(stringResource(R.string.home_coordinates_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CoordinateField(
                        stringResource(R.string.home_latitude), latitude, ImeAction.Next,
                        onFocus = { fieldFocused = it },
                    ) {
                        latitude = it
                        invalid = false
                    }
                    CoordinateField(
                        stringResource(R.string.home_longitude), longitude, ImeAction.Done,
                        onFocus = { fieldFocused = it },
                        onDone = ::saveTyped,
                    ) {
                        longitude = it
                        invalid = false
                    }
                    if (invalid) Text(stringResource(R.string.home_invalid), color = MaterialTheme.colorScheme.error)
                    Button(
                        onClick = ::saveTyped,
                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(saveInView),
                    ) { Text(stringResource(R.string.home_save)) }
                }
            }
        }
    }
}

/** Says Home is set, and where, with the way to forget it. */
@Composable
private fun SavedCard(where: String, onRemove: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, top = 10.dp, bottom = 10.dp, end = 4.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.home_saved), fontWeight = FontWeight.SemiBold)
                Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onRemove) { Text(stringResource(R.string.home_remove)) }
        }
    }
}

private fun openLocationSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
    } catch (e: ActivityNotFoundException) {
        // A phone without that screen: typing the coordinates still works.
    }
}

/** "28.39, -80.6" as its two numbers. Needs a decimal point, so a decimal comma is left alone. */
private fun splitPair(text: String): Pair<String, String>? =
    PAIR.matchEntire(text.trim())?.destructured?.let { (latitude, longitude) -> latitude to longitude }

private val PAIR = Regex("""(-?\d+\.\d+)\s*,\s*(-?\d+\.\d+)""")

@Composable
private fun CoordinateField(
    label: String,
    value: String,
    ime: ImeAction,
    onFocus: (Boolean) -> Unit,
    onDone: () -> Unit = {},
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        // Not the number pad: on many keyboards it has no minus sign, which half the world needs.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ime),
        // Next moves on by default; Done on the last field saves, so nobody has to find the button.
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = Modifier.fillMaxWidth().onFocusChanged { onFocus(it.isFocused) },
    )
}

/**
 * The place typed, or null if it is not one on Earth. A decimal comma is read as a point. A maps app
 * copies both numbers at once, so a pair in the latitude field is read as the whole place. It is only
 * taken apart here, on Save: while someone is still typing, "28.39, -80.6" may not be finished.
 */
private fun parsePoint(latitude: String, longitude: String): GeoPoint? {
    splitPair(latitude)?.let { (first, second) -> return parsePoint(first, second) }
    fun degrees(text: String, limit: Double) =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= -limit && it <= limit }
    return GeoPoint(degrees(latitude, 90.0) ?: return null, degrees(longitude, 180.0) ?: return null)
}

/** A saved coordinate as the field shows it: to four places (about ten metres), no trailing zeros. */
private fun formatCoordinate(degrees: Double): String =
    BigDecimal.valueOf(degrees).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
