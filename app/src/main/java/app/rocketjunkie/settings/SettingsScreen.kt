package app.rocketjunkie.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.rocketjunkie.R
import app.rocketjunkie.supporter.SupporterNotice
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.ui.platform.LocalContext
import app.rocketjunkie.about.AppAbout
import app.rocketjunkie.ads.PrivacyChoice
import app.rocketjunkie.alerts.QuietHoursSettings
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import app.rocketjunkie.launchpage.openWebPage
import app.rocketjunkie.telemetry.ErrorReportsOption
import app.rocketjunkie.theme.ThemeChoice

/** Where the launch data comes from. */
private const val SPACE_DEVS_URL = "https://thespacedevs.com"

private class ServerAnswer(val commit: String?)

/**
 * The one place for what the user can change and what they can look up: location, theme, what the app
 * sends, the legal and info links, and which build this is.
 */
@Composable
fun SettingsScreen(
    locationSaved: Boolean,
    onLocation: () -> Unit,
    theme: ThemeChoice,
    onTheme: (ThemeChoice) -> Unit,
    /** The opt-in for crash reports; null in a build that cannot send them, which shows no control. */
    errorReports: ErrorReportsOption?,
    about: AppAbout,
    /** Null until the owner has published a policy; the row then says so and leads nowhere. */
    privacyPolicyUrl: String?,
    onBack: () -> Unit,
    /** Quiet hours for alerts (#39); null shows no control. */
    quietHours: QuietHoursOption? = null,
    /** "Weather where you are" (#16); null shows no control. */
    ownSky: OwnSkyOption? = null,
    /** "Your privacy choices" (#21, #170): Google's form or Android's ad settings; null shows no row (a Supporter has no ads). */
    privacyChoices: PrivacyChoicesOption? = null,
    /** The Supporter pack (#22): the rows that buy it and restore it; null shows none (a build without Play). */
    supporter: SupporterOption? = null,
    /** The notice before the first video plays in the app (#172): what was chosen, and how to be asked again; null shows no row. */
    watchNotice: WatchNoticeOption? = null,
) {
    val uris = LocalUriHandler.current
    Surface(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 4.dp)) { Text(stringResource(R.string.back)) }
            Text(
                stringResource(R.string.settings),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() },
            )

            Section(R.string.settings_location)
            Entry(
                title = stringResource(R.string.home_title),
                detail = stringResource(if (locationSaved) R.string.home_saved else R.string.settings_location_not_set),
                onClick = onLocation,
            )

            Section(R.string.theme)
            ThemeChoice.entries.forEach { choice ->
                val name = when (choice) {
                    ThemeChoice.SYSTEM -> R.string.theme_system
                    ThemeChoice.LIGHT -> R.string.theme_light
                    ThemeChoice.DARK -> R.string.theme_dark
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                        .selectable(selected = choice == theme, role = Role.RadioButton, // Picking what is already chosen changes nothing, so it is not reported as a change (#83).
                        onClick = { if (choice != theme) onTheme(choice) })
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 20.dp),
                ) {
                    RadioButton(selected = choice == theme, onClick = null)
                    Text(stringResource(name))
                }
            }

            supporter?.let { SupporterSection(it) }

            watchNotice?.let { WatchNoticeSection(it) }

            quietHours?.let { QuietHoursSection(it) }

            ownSky?.let { OwnSkySection(it) }

            errorReports?.let { ErrorReportsSection(it) }

            Section(R.string.settings_about)
            Entry(
                title = stringResource(R.string.privacy_policy),
                detail = if (privacyPolicyUrl == null) stringResource(R.string.privacy_policy_unpublished) else null,
                onClick = privacyPolicyUrl?.let { url -> { uris.openWebPage(url) } },
            )
            privacyChoices?.let { PrivacyChoicesRow(it) }
            Entry(title = stringResource(R.string.launch_data_source), detail = null, onClick = { uris.openWebPage(SPACE_DEVS_URL) })
            HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            Versions(about)
        }
    }
}

/**
 * The row's action ([PrivacyChoice]) and how to do it: [open] returns false when it could not open the page it is for (Android's
 * ad settings on a phone without it), and the row then explains in words where to find it.
 */
class PrivacyChoicesOption(val choice: PrivacyChoice, val open: () -> Boolean)

/** "Your privacy choices", one tap from Settings; its detail line says what it opens, and a short sheet stands in for a page that cannot open. */
@Composable
private fun PrivacyChoicesRow(option: PrivacyChoicesOption) {
    var explaining by rememberSaveable { mutableStateOf(false) }
    Entry(
        title = stringResource(R.string.privacy_choices),
        detail = stringResource(
            if (option.choice == PrivacyChoice.GOOGLE_FORM) R.string.privacy_choices_detail_form else R.string.privacy_choices_detail_android,
        ),
        onClick = { if (!option.open()) explaining = true },
    )
    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(R.string.privacy_choices)) },
            text = { Text(stringResource(R.string.privacy_choices_sheet_body)) },
            confirmButton = { TextButton(onClick = { explaining = false }) { Text(stringResource(R.string.privacy_choices_sheet_close)) } },
        )
    }
}

/** What was answered at the notice before the first video (null: not yet), and how to forget it so the notice shows again (#172). */
class WatchNoticeOption(val choice: app.rocketjunkie.watch.WatchChoice?, val onForget: () -> Unit)

@Composable
private fun WatchNoticeSection(option: WatchNoticeOption) {
    Section(R.string.watch_choice_title)
    Entry(
        title = stringResource(R.string.watch_choice_title),
        detail = stringResource(
            when (option.choice) {
                null -> R.string.watch_choice_asked
                app.rocketjunkie.watch.WatchChoice.WATCH_HERE -> R.string.watch_choice_here
                app.rocketjunkie.watch.WatchChoice.OPEN_IN_YOUTUBE -> R.string.watch_choice_youtube
            },
        ),
        onClick = null,
    )
    if (option.choice != null) {
        Entry(title = stringResource(R.string.watch_choice_forget), detail = null, onClick = option.onForget)
    }
}

/** The opt-in for the forecast where the user is (#16). Off unless turned on. */
class OwnSkyOption(val enabled: Boolean, val onChange: (Boolean) -> Unit)

/** The switch, and before it can turn on, what turning it on reveals. */
@Composable
private fun OwnSkySection(option: OwnSkyOption) {
    var asking by rememberSaveable { mutableStateOf(false) }
    Section(R.string.own_sky_title)
    SwitchRow(
        title = stringResource(R.string.own_sky_switch),
        detail = stringResource(if (option.enabled) R.string.own_sky_body_on else R.string.own_sky_body),
        checked = option.enabled,
        // Turning it off is at once; turning it on first says what it reveals.
        onChange = { if (it) asking = true else option.onChange(false) },
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.own_sky_dialog_title)) },
            text = { Text(stringResource(R.string.own_sky_dialog_body)) },
            confirmButton = {
                TextButton(onClick = {
                    asking = false
                    option.onChange(true)
                }) { Text(stringResource(R.string.own_sky_dialog_on)) }
            },
            dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.own_sky_dialog_cancel)) } },
        )
    }
}

/** The user's quiet hours and what changes them. */
class QuietHoursOption(val settings: QuietHoursSettings, val onChange: (QuietHoursSettings) -> Unit)

/** A switch for the window, its two times, and a switch for the Visible override (#39). */
@Composable
private fun QuietHoursSection(option: QuietHoursOption) {
    val settings = option.settings
    val context = LocalContext.current
    val clock = remember { DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT) }
    fun pick(current: LocalTime, onPicked: (LocalTime) -> Unit) {
        TimePickerDialog(
            context,
            { _, hour, minute -> onPicked(LocalTime.of(hour, minute)) },
            current.hour,
            current.minute,
            DateFormat.is24HourFormat(context),
        ).show()
    }
    Section(R.string.quiet_hours_title)
    SwitchRow(
        title = stringResource(R.string.quiet_hours_switch),
        detail = stringResource(R.string.quiet_hours_body),
        checked = settings.enabled,
        onChange = { option.onChange(settings.copy(enabled = it)) },
    )
    if (settings.enabled) {
        Entry(
            title = stringResource(R.string.quiet_hours_from),
            detail = settings.start.format(clock),
            onClick = { pick(settings.start) { option.onChange(settings.copy(start = it)) } },
        )
        Entry(
            title = stringResource(R.string.quiet_hours_until),
            detail = settings.end.format(clock),
            onClick = { pick(settings.end) { option.onChange(settings.copy(end = it)) } },
        )
        SwitchRow(
            title = stringResource(R.string.quiet_hours_override),
            detail = stringResource(R.string.quiet_hours_override_body),
            checked = settings.visibleOverride,
            onChange = { option.onChange(settings.copy(visibleOverride = it)) },
        )
    }
}

/** One control for the whole row, so TalkBack reads the label with the switch. */
@Composable
private fun SwitchRow(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** The switch first, so it is never below the fold, and the detail folded away under it (#93). */
@Composable
private fun ErrorReportsSection(option: ErrorReportsOption) {
    var detail by rememberSaveable { mutableStateOf(false) }
    Section(R.string.error_reports_title)
    // One control for the whole row, so TalkBack reads the label with the switch.
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
            .toggleable(value = option.enabled, role = Role.Switch, onValueChange = option.onChange)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.error_reports_switch), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.error_reports_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = option.enabled, onCheckedChange = null)
    }
    TextButton(onClick = { detail = !detail }, modifier = Modifier.padding(horizontal = 8.dp)) {
        Text(stringResource(if (detail) R.string.error_reports_detail_hide else R.string.error_reports_detail_show))
    }
    if (detail) {
        Column(modifier = Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.error_reports_includes))
            Text(stringResource(R.string.error_reports_usage))
            Text(stringResource(R.string.error_reports_excludes))
        }
    }
}

@Composable
private fun Versions(about: AppAbout) {
    // Null while asking.
    val server by produceState<ServerAnswer?>(null, about) { value = ServerAnswer(about.serverVersion()) }
    val answer = server
    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.about_version, about.version), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            when {
                answer == null -> stringResource(R.string.about_server_checking)
                answer.commit == null -> stringResource(R.string.about_server_unknown)
                else -> stringResource(R.string.about_server, answer.commit)
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Section(title: Int) {
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 4.dp).semantics { heading() },
    )
}

/** A row that leads somewhere, or only states something while [onClick] is null. */
@Composable
private fun Entry(title: String, detail: String?, onClick: (() -> Unit)?) {
    val press = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier.semantics(mergeDescendants = true) {}
    Column(
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.fillMaxWidth().then(press).heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** What the Supporter rows show and do (#22). The price is Play's, as it reports it; it is never written here. */
data class SupporterOption(
    val supporter: Boolean,
    val price: String?,
    val notice: SupporterNotice?,
    val busy: Boolean,
    val onBuy: () -> Unit,
    val onRestore: () -> Unit,
)

@Composable
private fun SupporterSection(option: SupporterOption) {
    Section(R.string.supporter_section)
    if (option.supporter) {
        Entry(title = stringResource(R.string.supporter_is_supporter), detail = stringResource(R.string.supporter_is_supporter_detail), onClick = null)
    } else {
        Entry(
            title = stringResource(R.string.supporter_buy),
            detail = when {
                option.price != null -> stringResource(R.string.supporter_buy_detail, option.price)
                else -> stringResource(R.string.supporter_unavailable_detail)
            },
            // No row to tap until Play has said what the price is: a purchase that cannot be made is not offered.
            onClick = if (option.price != null && !option.busy) option.onBuy else null,
        )
    }
    Entry(title = stringResource(R.string.supporter_restore), detail = stringResource(R.string.supporter_restore_detail), onClick = if (option.busy) null else option.onRestore)
    option.notice?.let { notice ->
        val text = when (notice) {
            SupporterNotice.THANKS -> R.string.supporter_notice_thanks
            SupporterNotice.PENDING -> R.string.supporter_notice_pending
            SupporterNotice.FAILED -> R.string.supporter_notice_failed
            SupporterNotice.RESTORED -> R.string.supporter_notice_restored
            SupporterNotice.NOTHING_TO_RESTORE -> R.string.supporter_notice_nothing
            SupporterNotice.UNAVAILABLE -> R.string.supporter_notice_unavailable
        }
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }
}
