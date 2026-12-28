package app.cove.companion.feature.me

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cove.companion.BuildConfig
import app.cove.companion.core.appViewModel
import app.cove.companion.design.Cove
import app.cove.companion.design.CoveType
import app.cove.companion.design.components.CoveText
import app.cove.companion.design.components.DockClearance
import app.cove.companion.design.components.coveTopInset
import app.cove.companion.feature.permissions.PermissionGuides
import app.cove.companion.feature.permissions.PermissionNeeds
import app.cove.companion.feature.permissions.rememberPermissionIssues
import app.cove.companion.navigation.Nav
import app.cove.companion.navigation.Routes

/** Me tab: profile and three short groups of settings; related options share one sheet (see [MeSheets]). */
@Composable
fun MeScreen(nav: Nav) {
    val vm = appViewModel { MeViewModel(it) }
    val s by vm.settings.collectAsState()
    val alarms by vm.alarms.collectAsState()
    var sheet by rememberSaveable { mutableStateOf<MeSheet?>(null) }
    val sync by vm.sync.collectAsState()
    val conflictTitle by vm.conflictTitle.collectAsState()
    val backupLabel by vm.backupLabel.collectAsState()
    val captureMode by vm.captureMode.collectAsState()
    val settings = s ?: return

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .coveTopInset()
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = DockClearance),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProfileHeader(settings.displayName) { sheet = MeSheet.Name }
        PermissionGuides(
            rememberPermissionIssues(
                PermissionNeeds(alarms = alarms.isNotEmpty(), brief = settings.briefOn, voice = false),
            ),
            alarmsInUse = alarms.isNotEmpty(),
        )
        sync.problem?.let { SyncProblemBanner(it, onRetry = vm::retrySync, onOpenConnect = { nav.go(Routes.Connect) }) }
        conflictTitle?.let { ConflictBanner(it) { nav.go(Routes.SyncConflict) } }
        SettingsGroup("Your day") {
            SettingsRow("Alarms", value = alarmSummary(alarms.map { it.minutes }), onClick = { nav.go(Routes.Alarms) })
            RowDivider()
            SettingsRow("Habits", onClick = { nav.go(Routes.Habits) })
            RowDivider()
            val training by TrainingSummaries.current.value.collectAsState()
            SettingsRow("Training", value = training, onClick = { nav.go(Routes.Training) })
            RowDivider()
            SettingsRow("Morning brief", value = onOff(settings.briefOn), onClick = { sheet = MeSheet.Brief })
            RowDivider()
            SettingsRow("Check-ins at 9, 1 and 6", checked = settings.nudgeMode == CHECK_INS_ON, onCheck = { on -> vm.update { it.copy(nudgeMode = if (on) CHECK_INS_ON else CHECK_INS_OFF) } })
            RowDivider()
            val limits by vm.appLimits.collectAsState()
            SettingsRow("App limits", value = if (limits.on) "${limits.minutes} min a day" else "Off", onClick = { sheet = MeSheet.Limits })
        }
        SettingsGroup("App") {
            SettingsRow("Look", value = lookSummary(settings.theme, settings.textScale), onClick = { sheet = MeSheet.Look })
            RowDivider()
            SettingsRow("Voice", onClick = { sheet = MeSheet.Voice })
            RowDivider()
            SettingsRow("App lock", value = onOff(settings.biometricLock), onClick = { sheet = MeSheet.Lock })
        }
        SettingsGroup("Your data") {
            SettingsRow("Connect services", value = sync.label, onClick = { nav.go(Routes.Connect) })
            RowDivider()
            SettingsRow("Payments from messages", value = captureMode.label, onClick = { sheet = MeSheet.PaymentsFromMessages })
            RowDivider()
            SettingsRow("Backup and photos", value = backupLabel, onClick = { vm.resetBackup(); sheet = MeSheet.Backup })
            RowDivider()
            SettingsRow("Privacy and clear data", onClick = { sheet = MeSheet.Privacy })
        }
        CoveText("Cove ${BuildConfig.VERSION_NAME}", Modifier.padding(start = 4.dp, top = 6.dp), style = CoveType.Meta, color = Cove.colors.muted)
    }
    MeSheets(sheet, settings, vm, briefPlay = { nav.go(Routes.Brief) }, openConnect = { nav.go(Routes.Connect) }, onOpen = { sheet = it }) { sheet = null }
}
