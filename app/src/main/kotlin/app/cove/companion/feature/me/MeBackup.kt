package app.cove.companion.feature.me

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cove.companion.data.local.entity.SettingsEntity
import app.cove.companion.data.media.PhotoQuality
import app.cove.companion.design.components.Segmented
import app.cove.companion.design.components.GuideBanner
import app.cove.companion.design.components.PillButton
import app.cove.companion.feature.plan.PlanSheet

/** "Backup and photos": back up now, how photos are kept, and the way to [RestoreSheet]. */
@Composable
fun BackupSheet(s: SettingsEntity, vm: MeViewModel, openRestore: () -> Unit, onDismiss: () -> Unit, openConnect: () -> Unit) {
    PlanSheet(onDismiss, gap = 16) {
        SheetHeading("Backup and photos")
        SheetCaption("Saves a copy of your data in the Cove folder on your Google Drive, plus your journal as readable text. Cove keeps the last 12 months.")
        BackupAction(vm, "Back up now", "Backing up…", vm::backUp) { onDismiss(); openConnect() }
        SheetCaption("Photo quality")
        Segmented(
            PhotoQuality.all.map(PhotoQuality::label),
            PhotoQuality.all.indexOf(s.photoQuality).coerceAtLeast(0),
            { i -> vm.update { it.copy(photoQuality = PhotoQuality.all[i]) } },
            Modifier.fillMaxWidth(), fillWidth = true,
        )
        SheetCaption(photoQualityHelp(s.photoQuality))
        Column {
            SettingsRow("Upload photos on Wi-Fi only", checked = s.uploadOnWifiOnly, onCheck = { v -> vm.update { it.copy(uploadOnWifiOnly = v) } })
            RowDivider()
            SettingsRow("Restore from backup", onClick = openRestore)
        }
    }
}

/** Confirmation for "Restore from backup". [onBack] returns to [BackupSheet]; [onLeave] closes the sheets for good. */
@Composable
fun RestoreSheet(vm: MeViewModel, onBack: () -> Unit, onLeave: () -> Unit, openConnect: () -> Unit) {
    PlanSheet(onBack, gap = 16) {
        SheetHeading("Restore from backup")
        SheetCaption("Brings back everything from your latest backup in Google Drive. Works on a fresh Cove before you add your own entries.")
        BackupAction(vm, "Restore", "Restoring…", vm::restore) { onLeave(); openConnect() }
    }
}

/** The result message and the main button, which becomes "Open Connect services" when Drive is not connected. */
@Composable
private fun BackupAction(vm: MeViewModel, label: String, busyLabel: String, run: () -> Unit, connect: () -> Unit) {
    val ui by vm.backup.collectAsState()
    ui.message?.let { SheetCaption(it) }
    if (ui.needsConnect) PillButton("Open Connect services", connect, Modifier.fillMaxWidth(), height = 52.dp)
    else PillButton(if (ui.busy) busyLabel else label, run, Modifier.fillMaxWidth(), height = 52.dp)
}

/** Banner under the Me header when sync stopped: a plain sentence and one button. */
@Composable
fun SyncProblemBanner(problem: SyncProblem, onRetry: () -> Unit, onOpenConnect: () -> Unit) {
    GuideBanner(
        problem.title, problem.body, problem.action.label,
        { if (problem.action == SyncAction.Retry) onRetry() else onOpenConnect() },
    )
}
