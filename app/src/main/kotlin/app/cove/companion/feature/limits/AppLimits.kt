package app.cove.companion.feature.limits

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import app.cove.companion.core.startOfDayMillis
import app.cove.companion.core.toLocalDate
import app.cove.companion.feature.suggest.UsageStatsSignals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The user's app limits: while [on], each of [apps] (package names) may be used [minutes] a day. */
data class AppLimits(val on: Boolean = false, val minutes: Int = 30, val apps: Set<String> = emptySet()) {
    val limitMs: Long get() = AppLimitsDebug.limitMs ?: (minutes * 60_000L)
}

/** An app the user can limit. [known] ones are the usual time sinks and are offered first. */
data class LimitedApp(val id: String, val label: String, val known: Boolean)

/** Debug-only: a short limit (`--ei limitSeconds N`), so the cover can be tested without waiting. */
object AppLimitsDebug {
    @Volatile
    var limitMs: Long? = null
}

/** Minutes offered in the sheet. */
val LimitMinutes = listOf(15, 30, 45, 60)

/** Social and video apps that are limited by default when the user first turns limits on. */
val KnownTimeSinks = setOf(
    "com.instagram.android", "com.instagram.barcelona", "com.google.android.youtube", "com.facebook.katana", "com.facebook.lite",
    "com.snapchat.android", "com.twitter.android", "com.reddit.frontpage", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
    "com.pinterest", "com.netflix.mediaclient", "in.startv.hotstar", "in.mohalla.sharechat", "in.mohalla.video",
)

/** Stores [AppLimits]. Per device, never synced: which apps exist and what is allowed belong to this phone. */
class AppLimitPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("app_limits", Context.MODE_PRIVATE)
    private val _limits = MutableStateFlow(
        AppLimits(prefs.getBoolean(ON, false), prefs.getInt(MINUTES, 30), prefs.getStringSet(APPS, emptySet()).orEmpty().toSet()),
    )
    val limits: StateFlow<AppLimits> = _limits

    fun save(limits: AppLimits) {
        prefs.edit().putBoolean(ON, limits.on).putInt(MINUTES, limits.minutes).putStringSet(APPS, limits.apps).apply()
        _limits.value = limits
    }

    private companion object {
        const val ON = "on"
        const val MINUTES = "minutes"
        const val APPS = "apps"
    }
}

/** What Cove asks Android about apps: which exist, how long they were used today, and whether it may look and cover them. */
class PhoneApps(private val context: Context) {
    private val packages = context.packageManager

    val usageAllowed: Boolean get() = UsageStatsSignals(context).granted
    val coverAllowed: Boolean get() = Settings.canDrawOverlays(context)
    val ready: Boolean get() = usageAllowed && coverAllowed

    fun usageSettings() = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
    fun coverSettings() = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))

    fun homes(): Set<String> = resolve(Intent.CATEGORY_HOME).map { it.first }.toSet()

    fun label(id: String): String = runCatching { packages.getApplicationLabel(packages.getApplicationInfo(id, 0)).toString() }.getOrDefault("this app")

    /** Apps with a launcher icon, time sinks first. Cove, the launcher, the phone app and Settings can never be limited. */
    fun installed(): List<LimitedApp> {
        val never = homes() + setOfNotNull(
            context.packageName, context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage,
            Intent(Settings.ACTION_SETTINGS).resolveActivity(packages)?.packageName, "com.android.settings",
        )
        return resolve(Intent.CATEGORY_LAUNCHER).distinctBy { it.first }.filter { it.first !in never }
            .map { (id, label) -> LimitedApp(id, label, id in KnownTimeSinks) }
            .sortedWith(compareBy({ !it.known }, { it.label.lowercase() }))
    }

    private fun resolve(category: String) = packages
        .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0)
        .map { it.activityInfo.packageName to it.loadLabel(packages).toString() }

    /** Reads today's use into a new tracker; keep feeding it with [changes]. */
    fun trackerFor(now: Long): UsageTracker {
        val dayStart = now.toLocalDate().startOfDayMillis()
        return UsageTracker(dayStart, homes()).also { t -> changes(dayStart - LOOK_BACK_MS, now).forEach(t::add) }
    }

    /** Foreground changes between [from] and [to], oldest first. */
    fun changes(from: Long, to: Long): List<UsageChange> {
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(from, to) ?: return emptyList()
        val e = UsageEvents.Event()
        return buildList {
            while (events.getNextEvent(e)) {
                val kind = when (e.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED -> UsageChange.Kind.Opened
                    UsageEvents.Event.ACTIVITY_PAUSED -> UsageChange.Kind.Closed
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE, UsageEvents.Event.KEYGUARD_SHOWN,
                    UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP,
                    -> UsageChange.Kind.AllClosed
                    else -> null
                }
                if (kind != null) add(UsageChange(e.timeStamp, kind, e.packageName.orEmpty(), e.className.orEmpty()))
            }
        }
    }

    private companion object {
        /** How far before midnight to look for an app that was already open. */
        const val LOOK_BACK_MS = 6 * 3_600_000L
    }
}
