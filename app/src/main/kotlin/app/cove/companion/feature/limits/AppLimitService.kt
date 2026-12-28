package app.cove.companion.feature.limits

import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.cove.companion.MainActivity
import app.cove.companion.R
import app.cove.companion.container
import app.cove.companion.core.Notifications
import app.cove.companion.core.toLocalDate
import app.cove.companion.feature.today.dayActions
import app.cove.companion.resilience.CrashHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

/**
 * Watches which app is on screen while the phone is in use. When a limited app has used up its time it sends the phone
 * to the home screen (so the app stops playing) and shows [LimitCover]; opening the app again does the same.
 * Runs only while limits are on and both permissions are given; see `docs/APP_LIMITS.md`.
 */
class AppLimitService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main + CrashHandler.coroutineHandler("app-limits"))
    private val screenOn = MutableStateFlow(true)
    private val phone by lazy { PhoneApps(this) }
    private val cover by lazy { LimitCover(this) }
    private var tracker: UsageTracker? = null
    private var day: LocalDate = LocalDate.MIN
    private var readUntil = 0L

    /** Changes already counted that the next, slightly overlapping read may return again. */
    private var recent = emptySet<UsageChange>()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn.value = intent.action == Intent.ACTION_SCREEN_ON
            if (!screenOn.value) cover.hide()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        ServiceCompat.startForeground(
            this, Notifications.ID_APP_LIMITS, notification(),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        screenOn.value = getSystemService(PowerManager::class.java).isInteractive
        registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        scope.launch { watch() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(screenReceiver)
        cover.hide()
        super.onDestroy()
    }

    private suspend fun watch() {
        while (true) {
            screenOn.first { it }
            val limits = container.appLimits.limits.value
            if (!limits.on || limits.apps.isEmpty() || !phone.ready) return stopSelf()
            // One failed look (the system service can be busy) must not end the watch.
            runCatching { look(limits) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else CrashHandler.report("app-limits", it) }
            delay(LOOK_EVERY_MS)
        }
    }

    private suspend fun look(limits: AppLimits) {
        val now = System.currentTimeMillis()
        val t = withContext(Dispatchers.IO) { read(now) }
        val over = t.open.firstOrNull { it in limits.apps && t.used(it, now) >= limits.limitMs }
        if (over != null) {
            if (!cover.showing) showCover(over, limits)
            goHome()
        } else if (cover.showing && t.open.any { it !in limits.apps && it !in homes }) {
            // Something else needs the screen: a call, a ringing alarm, or an app opened from a notification.
            cover.hide()
        }
    }

    private var homes = emptySet<String>()

    private fun read(now: Long): UsageTracker {
        val today = now.toLocalDate()
        val current = tracker
        if (current == null || today != day || now < readUntil) {
            day = today
            homes = phone.homes()
            readUntil = now
            recent = phone.changes(now - OVERLAP_MS, now).toSet()
            return phone.trackerFor(now).also { tracker = it }
        }
        val changes = phone.changes(readUntil - OVERLAP_MS, now)
        changes.filter { it !in recent }.forEach(current::add)
        recent = changes.toSet()
        readUntil = now
        return current
    }

    private suspend fun showCover(app: String, limits: AppLimits) {
        val c = container
        val settings = withTimeoutOrNull(DB_WAIT_MS) { c.settings.settings.first() }
        // With the app lock on, a to-do title must not show outside the lock.
        val next = if (settings == null || settings.biometricLock) null else withTimeoutOrNull(DB_WAIT_MS) { nextCard() }
        cover.show(
            CoverText(phone.label(app), limits.minutes, next), settings?.theme ?: "system", settings?.textScale ?: 1f,
            onOpenCove = {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                cover.hide()
            },
            onClose = { goHome(); cover.hide() },
        )
    }

    private suspend fun nextCard(): String? = withContext(Dispatchers.Default) {
        val c = container
        val now = c.clock.now()
        val today = now.toLocalDate()
        val events = combine(c.plan.eventsOn(today), c.plan.repeatingEvents(today)) { a, b -> (a + b).distinctBy { it.id } }.first()
        dayActions(today, now, events, c.todos.todos.first(), c.actionMemory.on(today)).current?.title
    }

    private fun goHome() = startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private fun notification() = NotificationCompat.Builder(this, Notifications.CHANNEL_APP_LIMITS)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle("App limits are on")
        .setContentText("Cove closes the apps you chose when their time is up.")
        .setOngoing(true)
        .setSilent(true)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .build()

    companion object {
        private const val LOOK_EVERY_MS = 1_000L
        private const val OVERLAP_MS = 5_000L
        private const val DB_WAIT_MS = 1_500L

        /** Starts or stops the watch to match the saved limits and the permissions. Safe to call at any time. */
        fun sync(context: Context) {
            val app = context.applicationContext
            val limits = app.container.appLimits.limits.value
            val intent = Intent(app, AppLimitService::class.java)
            CrashHandler.guarded("app-limits-start") {
                if (limits.on && limits.apps.isNotEmpty() && PhoneApps(app).ready) app.startForegroundService(intent) else app.stopService(intent)
            }
        }
    }
}
