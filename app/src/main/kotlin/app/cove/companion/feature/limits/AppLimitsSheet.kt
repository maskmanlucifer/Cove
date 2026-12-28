package app.cove.companion.feature.limits

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.cove.companion.container
import app.cove.companion.core.Permissions
import app.cove.companion.design.components.Segmented
import app.cove.companion.feature.me.RowDivider
import app.cove.companion.feature.me.SettingsRow
import app.cove.companion.feature.me.SheetCaption
import app.cove.companion.feature.me.SheetHeading
import app.cove.companion.feature.plan.PlanSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Me > App limits: on or off, the two permissions while they are missing, the daily minutes, and which apps. */
@Composable
fun AppLimitsSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.container.appLimits
    val limits by prefs.limits.collectAsState()
    val phone = remember { PhoneApps(context.applicationContext) }
    var apps by remember { mutableStateOf<List<LimitedApp>?>(null) }
    var used by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var showAll by rememberSaveable { mutableStateOf(false) }
    // Android does not tell the app when these are allowed, so look again each time the user comes back.
    var visit by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visit++; onPauseOrDispose { } }
    val usageAllowed = remember(visit) { phone.usageAllowed }
    val coverAllowed = remember(visit) { phone.coverAllowed }
    LaunchedEffect(visit) {
        AppLimitService.sync(context)
        withContext(Dispatchers.IO) {
            val list = phone.installed()
            val now = System.currentTimeMillis()
            used = if (phone.usageAllowed) phone.trackerFor(now).let { t -> list.associate { it.id to t.used(it.id, now) } } else emptyMap()
            apps = list
        }
    }
    fun save(new: AppLimits) {
        prefs.save(new)
        AppLimitService.sync(context)
    }
    val open: (Intent) -> Unit = { runCatching { context.startActivity(it) } }

    PlanSheet(onDismiss, gap = 16) {
        SheetHeading("App limits")
        Segmented(listOf("On", "Off"), if (limits.on) 0 else 1, { i ->
            val list = apps
            if (list != null) save(limits.copy(on = i == 0, apps = limits.apps.ifEmpty { list.filter { it.known }.map { it.id }.toSet() }))
        }, Modifier.fillMaxWidth(), fillWidth = true)
        SheetCaption("When an app’s time is up, Cove closes it and keeps it closed until tomorrow. What you use stays on this phone.")
        if (!limits.on) return@PlanSheet
        if (!usageAllowed || !coverAllowed) Column {
            SheetCaption("Limits start when you allow both. In each list, choose Cove.")
            SettingsRow("See time in apps", value = if (usageAllowed) "Allowed" else "Allow", onClick = { open(phone.usageSettings()) })
            RowDivider()
            SettingsRow("Show over other apps", value = if (coverAllowed) "Allowed" else "Allow", onClick = { open(phone.coverSettings()) })
            RowDivider()
            SettingsRow("Switch is grey?", value = "App info", onClick = { open(Permissions.appSettings(context)) })
            SheetCaption("In App info, tap ⋮ and “Allow restricted settings”. Then come back.")
        }
        SheetCaption("Minutes a day for each app")
        Segmented(
            LimitMinutes.map { "$it" }, LimitMinutes.indexOf(limits.minutes),
            { save(limits.copy(minutes = LimitMinutes[it])) }, Modifier.fillMaxWidth(), fillWidth = true,
        )
        val all = apps.orEmpty()
        val shown = all.filter { showAll || it.known || it.id in limits.apps }
        Column {
            shown.forEachIndexed { i, app ->
                if (i > 0) RowDivider()
                val minutes = (used[app.id] ?: 0L) / 60_000
                SettingsRow(
                    app.label + if (minutes > 0) " · $minutes min today" else "", checked = app.id in limits.apps,
                    onCheck = { on -> save(limits.copy(apps = if (on) limits.apps + app.id else limits.apps - app.id)) },
                )
            }
            if (!showAll && all.size > shown.size) {
                if (shown.isNotEmpty()) RowDivider()
                SettingsRow("Choose other apps", onClick = { showAll = true })
            }
        }
    }
}
