package app.cove.companion.feature.limits

/** One foreground change of the phone. */
data class UsageChange(val at: Long, val kind: Kind, val app: String = "", val screen: String = "") {
    /** [AllClosed] is the screen going off, the lock screen, or a restart. */
    enum class Kind { Opened, Closed, AllClosed }
}

/**
 * Adds up how long each app was on screen since [dayStart], from [UsageChange]s in time order. Changes from before
 * [dayStart] may be fed too, so an app that was open over midnight counts from midnight.
 *
 * @param homes the launcher packages. Going home closes every app, which also covers an app that crashed without a "closed".
 */
class UsageTracker(private val dayStart: Long, private val homes: Set<String>) {
    private val screens = mutableMapOf<String, MutableSet<String>>()
    private val since = mutableMapOf<String, Long>()
    private val total = mutableMapOf<String, Long>()

    /** Apps on screen now (two in split screen). */
    val open: Set<String> get() = screens.keys.toSet()

    fun add(change: UsageChange) {
        when (change.kind) {
            UsageChange.Kind.AllClosed -> open.forEach { close(it, change.at) }
            UsageChange.Kind.Opened -> {
                if (change.app in homes) open.filter { it != change.app }.forEach { close(it, change.at) }
                if (change.app !in screens) since[change.app] = change.at
                screens.getOrPut(change.app) { mutableSetOf() } += change.screen
            }
            UsageChange.Kind.Closed -> screens[change.app]?.let {
                it -= change.screen
                if (it.isEmpty()) close(change.app, change.at)
            }
        }
    }

    /** Milliseconds [app] was on screen today, up to [now]. */
    fun used(app: String, now: Long): Long = (total[app] ?: 0L) + (since[app]?.let { span(it, now) } ?: 0L)

    private fun close(app: String, at: Long) {
        screens -= app
        since.remove(app)?.let { total[app] = (total[app] ?: 0L) + span(it, at) }
    }

    private fun span(from: Long, to: Long) = (to - maxOf(from, dayStart)).coerceAtLeast(0L)
}
