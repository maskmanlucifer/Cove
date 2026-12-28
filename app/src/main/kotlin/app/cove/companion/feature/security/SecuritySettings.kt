package app.cove.companion.feature.security

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.cove.companion.data.local.entity.SettingsEntity
import app.cove.companion.design.components.PillButton
import app.cove.companion.design.components.Segmented
import app.cove.companion.feature.me.SettingsRow
import app.cove.companion.feature.me.SheetCaption
import app.cove.companion.feature.me.SheetHeading
import app.cove.companion.feature.plan.PlanSheet

/**
 * "App lock": on or off, and while it is on, how long Cove may stay in the background and whether recents hides it.
 * Turning it on asks for the fingerprint or PIN first; [onUnavailable] is called when the phone has no screen lock.
 */
@Composable
fun AppLockSheet(s: SettingsEntity, update: ((SettingsEntity) -> SettingsEntity) -> Unit, onUnavailable: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    PlanSheet(onDismiss, gap = 16) {
        SheetHeading("App lock")
        Segmented(listOf("On", "Off"), if (s.biometricLock) 0 else 1, { i ->
            val host = context.findFragmentActivity()
            when {
                (i == 0) == s.biometricLock -> Unit
                i == 1 -> update { it.copy(biometricLock = false) }
                host == null || Authenticator.availability(context) == AuthAvailability.None -> onUnavailable()
                else -> Authenticator.prompt(host, "Turn on app lock", null) { ok -> if (ok) update { it.copy(biometricLock = true) } }
            }
        }, Modifier.fillMaxWidth(), fillWidth = true)
        SheetCaption("Asks for your fingerprint or phone PIN to open Cove. Alarms and reminders still work while it is locked.")
        if (s.biometricLock) {
            SheetCaption("Lock again after")
            Segmented(
                LockAfter.entries.map { it.label },
                LockAfter.entries.indexOf(LockAfter.fromKey(s.lockAfter)),
                { i -> update { it.copy(lockAfter = LockAfter.entries[i].key) } },
                Modifier.fillMaxWidth(), fillWidth = true,
            )
            SettingsRow("Hide in recents", checked = s.hideInRecents, onCheck = { v -> update { it.copy(hideInRecents = v) } })
        }
    }
}

/** Explains that the phone needs a screen lock before the app lock can be turned on. */
@Composable
fun LockUnavailableSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    PlanSheet(onDismiss, gap = 16) { close ->
        SheetHeading("Set a screen lock first")
        SheetCaption("App lock uses your fingerprint or your phone’s PIN, pattern or password. Add one in your phone’s security settings, then come back.")
        PillButton(
            "Open security settings",
            { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)); close() },
            Modifier.fillMaxWidth(), height = 52.dp,
        )
    }
}
