package app.cove.companion.feature

import app.cove.companion.feature.limits.UsageChange
import app.cove.companion.feature.limits.UsageChange.Kind
import app.cove.companion.feature.limits.UsageTracker
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTrackerTest {
    private val t = UsageTracker(dayStart = 1000, homes = setOf("home"))
    private fun open(at: Long, app: String, screen: String = "a") = t.add(UsageChange(at, Kind.Opened, app, screen))
    private fun close(at: Long, app: String, screen: String = "a") = t.add(UsageChange(at, Kind.Closed, app, screen))

    @Test fun `adds visits and counts the one still open`() {
        open(1100, "insta"); close(1200, "insta"); open(1500, "insta")
        assertEquals(150, t.used("insta", 1550))
        assertEquals(setOf("insta"), t.open)
        assertEquals(0, t.used("other", 1550))
    }

    @Test fun `moving between screens of one app is one visit`() {
        open(1100, "insta", "feed"); close(1150, "insta", "feed"); open(1150, "insta", "reel"); open(1160, "insta", "comments"); close(1170, "insta", "reel")
        assertEquals(100, t.used("insta", 1200))
    }

    @Test fun `an app open over midnight counts from midnight`() {
        open(500, "insta")
        assertEquals(200, t.used("insta", 1200))
        close(1300, "insta")
        assertEquals(300, t.used("insta", 2000))
    }

    @Test fun `time before midnight does not count`() {
        open(500, "insta"); close(900, "insta")
        assertEquals(0, t.used("insta", 2000))
    }

    @Test fun `screen off and going home end a visit that never closed`() {
        open(1100, "insta"); t.add(UsageChange(1200, Kind.AllClosed))
        assertEquals(100, t.used("insta", 5000))
        open(2000, "insta"); open(2100, "home")
        assertEquals(200, t.used("insta", 5000))
        assertEquals(setOf("home"), t.open)
    }

    @Test fun `both apps of a split screen count`() {
        open(1100, "insta"); open(1100, "tube")
        assertEquals(100, t.used("insta", 1200))
        assertEquals(100, t.used("tube", 1200))
    }
}
