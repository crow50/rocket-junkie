package app.rocketjunkie.home

import android.Manifest
import android.os.CancellationSignal
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.visibility.GeoPoint
import java.math.BigDecimal
import java.math.RoundingMode

/** Why the phone's location could not be used. */
private enum class LocationProblem { NoPermission, NoLocation }

/**
 * Where the user sets Home: from the phone's approximate location, or by typing it. Home is written
 * to [store] and nowhere else. [onDone] is called once Home is set, or on Back.
 */
@Composable
fun HomeRoute(store: HomeStore, onDone: () -> Unit) {
    val context = LocalContext.current
    val saved = remember(store) { store.home() }
    var latitude by rememberSaveable { mutableStateOf(saved?.latitude?.let(::formatCoordinate).orEmpty()) }
    var longitude by rememberSaveable { mutableStateOf(saved?.longitude?.let(::formatCoordinate).orEmpty()) }
    var isSet by rememberSaveable { mutableStateOf(saved != null) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var problem by rememberSaveable { mutableStateOf<LocationProblem?>(null) }
    // Non-null while the phone is looking for itself.
    var search by remember { mutableStateOf<CancellationSignal?>(null) }

    /** A location found late must not overwrite what the user has done since. */
    fun stopSearching() {
        search?.cancel()
        search = null
    }
    DisposableEffect(Unit) { onDispose { search?.cancel() } }

    fun set(point: GeoPoint) {
        stopSearching()
        store.setHome(point)
        onDone()
    }

    fun findPhone() {
        stopSearching()
        problem = null
        val cancel = CancellationSignal()
        search = cancel
        requestCoarseLocation(context, cancel) { found ->
            search = null
            if (found == null) problem = LocationProblem.NoLocation else set(found)
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) findPhone() else problem = LocationProblem.NoPermission
    }

    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            TextButton(onClick = onDone, modifier = Modifier.padding(horizontal = 4.dp)) {
                Text(stringResource(R.string.back))
            }
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.home_explanation))
                Button(
                    onClick = {
                        if (hasCoarseLocationPermission(context)) findPhone()
                        else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                    },
                    enabled = search == null,
                ) {
                    Text(stringResource(if (search == null) R.string.home_use_phone else R.string.home_finding))
                }
                problem?.let {
                    val text = if (it == LocationProblem.NoPermission) R.string.home_no_permission else R.string.home_no_location
                    Text(stringResource(text), color = MaterialTheme.colorScheme.error)
                }
                Text(stringResource(R.string.home_or_type), style = MaterialTheme.typography.titleMedium)
                CoordinateField(stringResource(R.string.home_latitude), latitude, ImeAction.Next) {
                    latitude = it
                    invalid = false
                }
                CoordinateField(stringResource(R.string.home_longitude), longitude, ImeAction.Done) {
                    longitude = it
                    invalid = false
                }
                if (invalid) Text(stringResource(R.string.home_invalid), color = MaterialTheme.colorScheme.error)
                Button(
                    onClick = {
                        val point = parsePoint(latitude, longitude)
                        if (point == null) invalid = true else set(point)
                    },
                ) { Text(stringResource(R.string.home_save)) }
                if (isSet) {
                    TextButton(
                        onClick = {
                            stopSearching()
                            store.clear()
                            latitude = ""
                            longitude = ""
                            invalid = false
                            isSet = false
                        },
                    ) { Text(stringResource(R.string.home_remove)) }
                }
            }
        }
    }
}

@Composable
private fun CoordinateField(label: String, value: String, ime: ImeAction, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        // Not the number pad: on many keyboards it has no minus sign, which half the world needs.
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ime),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The place typed, or null if it is not one on Earth. A decimal comma is read as a point. */
private fun parsePoint(latitude: String, longitude: String): GeoPoint? {
    fun degrees(text: String, limit: Double) =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= -limit && it <= limit }
    return GeoPoint(degrees(latitude, 90.0) ?: return null, degrees(longitude, 180.0) ?: return null)
}

/** A saved coordinate as the field shows it: to four places (about ten metres), no trailing zeros. */
private fun formatCoordinate(degrees: Double): String =
    BigDecimal.valueOf(degrees).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
