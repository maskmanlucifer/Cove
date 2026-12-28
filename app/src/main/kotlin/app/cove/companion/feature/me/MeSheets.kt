package app.cove.companion.feature.me

import androidx.compose.ui.platform.LocalContext
import android.widget.Toast
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.cove.companion.design.Cove
import app.cove.companion.design.CoveType
import app.cove.companion.design.TextScales
import app.cove.companion.design.components.CoveText
import app.cove.companion.design.components.ButtonKind
import app.cove.companion.design.components.Hairline
import app.cove.companion.design.components.PillButton
import app.cove.companion.data.local.entity.SettingsEntity
import app.cove.companion.feature.onboarding.WakeWheel
import app.cove.companion.design.components.Segmented
import app.cove.companion.data.sms.CaptureMode
import app.cove.companion.feature.money.live.PaymentsModePicker
import app.cove.companion.feature.money.live.PaymentsPermissionGuide
import app.cove.companion.feature.money.live.PaymentsPrivacyNote
import app.cove.companion.feature.money.live.rememberPaymentsAccess
import app.cove.companion.feature.plan.PlanSheet
import app.cove.companion.feature.security.AppLockSheet
import app.cove.companion.feature.security.LockUnavailableSheet
import app.cove.companion.feature.plan.TitleField

/** Which Me sheet is open. */
enum class MeSheet { Name, Brief, Wake, Limits, Look, Voice, VoiceCheck, Lock, LockUnavailable, PaymentsFromMessages, ForgetMessages, Backup, Restore, Privacy, ClearSpending, ClearData }

/**
 * Hosts whichever sheet [sheet] names, reading and writing through [vm]. [onOpen] switches to another sheet; a sheet
 * opened from another one goes back to it when closed.
 */
@Composable
fun MeSheets(sheet: MeSheet?, s: SettingsEntity, vm: MeViewModel, briefPlay: () -> Unit = {}, openConnect: () -> Unit = {}, onOpen: (MeSheet) -> Unit, onDismiss: () -> Unit) {
    when (sheet) {
        null -> Unit
        MeSheet.Name -> NameSheet(s.displayName, { n -> vm.update { it.copy(displayName = n.trim()) } }, onDismiss)
        MeSheet.Wake -> WakeSheet(s.wakeMinutes, vm::setWake) { onOpen(MeSheet.Brief) }
        MeSheet.Brief -> PlanSheet(onDismiss, gap = 16) { close ->
            SheetHeading("Morning brief")
            OnOffSegment(s.briefOn) { on -> vm.update { it.copy(briefOn = on) } }
            SheetCaption("A short spoken summary of your day, ready when you wake.")
            Column {
                SettingsRow("Wake-up time", value = clockLabel(s.wakeMinutes), onClick = { onOpen(MeSheet.Wake) })
                BriefSettingsRows()
            }
            PillButton("Play today’s brief", { close(); briefPlay() }, Modifier.fillMaxWidth(), height = 52.dp)
        }
        MeSheet.Limits -> app.cove.companion.feature.limits.AppLimitsSheet(onDismiss)
        MeSheet.Voice -> PlanSheet(onDismiss, gap = 16) {
            val details by vm.readDetails.collectAsState()
            SheetHeading("Voice")
            Column {
                SettingsRow("Spoken replies", checked = s.spokenReplies, onCheck = { on -> vm.update { it.copy(spokenReplies = on) } })
                SheetCaption("Cove answers out loud after you speak to it.")
            }
            Column {
                SettingsRow("Understand details", checked = details, onCheck = vm::setReadDetails)
                SheetCaption("Finds dates, amounts and phone numbers in what you say. It runs on this phone and nothing leaves it. It downloads once, on Wi-Fi.")
            }
            SettingsRow("Voice not working? Check it", onClick = { onOpen(MeSheet.VoiceCheck) })
        }
        MeSheet.VoiceCheck -> app.cove.companion.feature.voice.VoiceCheckSheet { onOpen(MeSheet.Voice) }
        MeSheet.Lock -> AppLockSheet(s, vm::update, onUnavailable = { onOpen(MeSheet.LockUnavailable) }, onDismiss)
        MeSheet.Look -> PlanSheet(onDismiss, gap = 16) {
            SheetHeading("Look")
            SheetCaption("Appearance")
            Segmented(
                listOf("System", "Light", "Dark"),
                ThemeModes.indexOf(s.theme).coerceAtLeast(0),
                { i -> vm.update { it.copy(theme = ThemeModes[i]) } },
                Modifier.fillMaxWidth(), fillWidth = true,
            )
            SheetCaption("Text size")
            Segmented(
                TextScales.options.map { it.first },
                TextScales.indexOf(s.textScale),
                { i -> vm.update { it.copy(textScale = TextScales.options[i].second) } },
                Modifier.fillMaxWidth(), fillWidth = true,
            )
            SheetCaption("Reduce motion")
            Segmented(
                listOf("System", "On", "Off"),
                MotionModes.indexOf(s.reduceMotion).coerceAtLeast(0),
                { i -> vm.update { it.copy(reduceMotion = MotionModes[i]) } },
                Modifier.fillMaxWidth(), fillWidth = true,
            )
        }
        MeSheet.Privacy -> PrivacySheet(onDismiss, onClearSpending = { onOpen(MeSheet.ClearSpending) }, onClearAll = { onOpen(MeSheet.ClearData) })
        MeSheet.PaymentsFromMessages -> PaymentsSheet(vm, onForget = { onOpen(MeSheet.ForgetMessages) }, onDismiss)
        MeSheet.ForgetMessages -> PlanSheet({ onOpen(MeSheet.PaymentsFromMessages) }, gap = 16) { close ->
            val context = LocalContext.current
            SheetHeading("Forget message history or payees")
            SheetCaption("Cove will no longer remember which messages it has already looked at. Your expenses stay exactly as they are. Next time, Cove checks for repeats against your expenses.")
            PillButton("Forget history", { vm.forgetImportedMessages(); Toast.makeText(context, "Message history forgotten", Toast.LENGTH_SHORT).show(); close() }, Modifier.fillMaxWidth(), height = 52.dp)
            SheetCaption("Cove also remembers how you tagged payees, so the next payment to the same shop or QR is tagged like last time. You can forget that on its own: your expenses and their tags stay as they are.")
            PillButton("Forget learned payees", { vm.forgetPayees(); Toast.makeText(context, "Learned payees forgotten", Toast.LENGTH_SHORT).show(); close() }, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, height = 52.dp)
            PillButton("Cancel", close, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, height = 52.dp)
        }
        MeSheet.ClearSpending -> PlanSheet(onDismiss, gap = 16) { close ->
            val context = LocalContext.current
            SheetHeading("Clear spending")
            SheetCaption("Deletes every expense and income entry up to now, on this phone and in your synced copy. Your categories and learned payees stay. Payments from old messages are not added again. New payments are added as usual.")
            PillButton("Clear spending", {
                vm.clearSpending { n -> Toast.makeText(context, if (n == 1) "1 entry cleared" else "$n entries cleared", Toast.LENGTH_SHORT).show() }
                close()
            }, Modifier.fillMaxWidth(), kind = ButtonKind.Destructive, height = 52.dp)
            PillButton("Cancel", close, Modifier.fillMaxWidth(), kind = ButtonKind.Secondary, height = 52.dp)
        }
        MeSheet.ClearData -> app.cove.companion.feature.datacontrols.ClearDataSheet(onDismiss)
        MeSheet.LockUnavailable -> LockUnavailableSheet(onDismiss)
        MeSheet.Backup -> BackupSheet(s, vm, openRestore = { vm.resetBackup(); onOpen(MeSheet.Restore) }, onDismiss, openConnect)
        MeSheet.Restore -> RestoreSheet(vm, { vm.resetBackup(); onOpen(MeSheet.Backup) }, onLeave = onDismiss, openConnect)
    }
}

/** "Payments from messages": the mode, what it needs, and the privacy promise. */
@Composable
private fun PaymentsSheet(vm: MeViewModel, onForget: () -> Unit, onDismiss: () -> Unit) {
    val mode by vm.captureMode.collectAsState()
    val access = rememberPaymentsAccess()
    PlanSheet(onDismiss, gap = 16) {
        SheetHeading("Payments from messages")
        SheetCaption("Cove can notice a payment the moment its message arrives. It needs “Receive text messages” and “Read text messages”.")
        PaymentsModePicker(mode, { m -> vm.setCaptureMode(m); if (m != CaptureMode.Off && !access.granted) access.askPermissions() })
        PaymentsPermissionGuide(mode, access)
        PaymentsPrivacyNote()
        SettingsRow("Forget message history or payees", onClick = onForget)
    }
}

@Composable
private fun OnOffSegment(on: Boolean, onChange: (Boolean) -> Unit) =
    Segmented(listOf("On", "Off"), if (on) 0 else 1, { onChange(it == 0) }, Modifier.fillMaxWidth(), fillWidth = true)

/** Name editor: one line, at most [NAME_MAX] characters, saved only with Save. */
@Composable
private fun NameSheet(name: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(name) }
    var saved by remember { mutableStateOf(false) }
    PlanSheet(onDismiss, gap = 16) { close ->
        val save = {
            if (!saved) {
                saved = true
                onSave(normalizeName(text))
                close()
            }
        }
        SheetHeading("Your name")
        TitleField(text, { text = capName(it) }, "Your name", onDone = save, autofocus = true)
        if (text.codePointCount(0, text.length) >= NAME_MAX - 10) SheetCaption("${text.codePointCount(0, text.length)} of $NAME_MAX")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Cancel", close, Modifier.weight(1f), kind = ButtonKind.Secondary, height = 52.dp)
            PillButton("Save", save, Modifier.weight(1f), height = 52.dp)
        }
    }
}

@Composable
private fun WakeSheet(minutes: Int, onSave: (Int) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(minutes) }
    PlanSheet(onDismiss, gap = 16) { close ->
        SheetHeading("Wake-up time")
        WakeWheel(picked, { picked = it }, Modifier.fillMaxWidth().height(300.dp))
        SheetCaption("Updates your “Wake up” alarm too.")
        PillButton("Save", { onSave(picked); close() }, Modifier.fillMaxWidth(), height = 52.dp)
    }
}

/** One group of the Privacy sheet: a heading and titled paragraphs. */
private class PrivacyGroup(val heading: String, val blocks: List<Pair<String, String>>)

private val privacyGroups = listOf(
    PrivacyGroup(
        "What stays on this phone",
        listOf(
            "Your entries" to "Alarms, to-dos, habits, money and journal are saved on this phone first, in an encrypted database. Cove works with no signal.",
            "Your messages" to "Money can read bank and UPI messages on this phone to find your spending. The text is read here only: never sent, synced or backed up. Only the payments you choose become expenses.",
            "Time in apps" to "App limits read how long you use each app from Android. It is read here only and never stored or sent.",
            "Your journal" to "Journal text, photos and voice notes are never sent to an AI service. Mood and pattern summaries are made on this phone.",
        ),
    ),
    PrivacyGroup(
        "What can leave, and when",
        listOf(
            "Sync and backup (only if you set them up)" to "Changes are copied to your own Supabase database, and photos, voice notes and backups go to a Cove folder in your own Google Drive.",
            "Speech" to "Your phone turns speech into text. On phones without an offline speech model, Android may send the audio to Google to do this.",
            "Gemini (only if you add a key)" to "Short non-journal commands (up to 160 characters), the facts for your morning brief, the titles and times of today’s to-dos and events (only when you tap “Break into steps”), and expense notes with amounts removed (when you ask Review to sort them) go from this phone straight to Google with your own key. Without a key, your Supabase project may relay the same text.",
        ),
    ),
    PrivacyGroup(
        "Clearing your data",
        listOf(
            "Clear all data" to "Erases everything Cove stored on this phone, including your saved connections and sign-in, and makes Cove behave like a fresh install. Copies in your own Supabase and Google Drive stay unless you also choose to delete them there. Updates and reinstalls over the same app keep your connections.",
        ),
    ),
)

@Composable
private fun PrivacySheet(onDismiss: () -> Unit, onClearSpending: () -> Unit, onClearAll: () -> Unit) {
    PlanSheet(onDismiss, gap = 16) {
        SheetHeading("Privacy and clear data")
        Column(
            Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            privacyGroups.forEach { group ->
                CoveText(group.heading, style = CoveType.Heading)
                group.blocks.forEach { (title, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CoveText(title, style = CoveType.BodyMedium)
                        CoveText(body, style = CoveType.Meta.copy(lineHeight = androidx.compose.ui.unit.TextUnit(21f, androidx.compose.ui.unit.TextUnitType.Sp)), color = Cove.colors.muted)
                    }
                }
            }
        }
        Column {
            Hairline()
            SettingsRow("Clear spending…", onClick = onClearSpending)
            RowDivider()
            SettingsRow("Clear all data…", onClick = onClearAll)
        }
    }
}
