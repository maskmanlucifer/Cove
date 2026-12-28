package app.cove.companion.design

import app.cove.companion.design.components.DockBarHeight
import app.cove.companion.design.components.DockClearance
import app.cove.companion.design.components.DockFloatBottom
import app.cove.companion.design.components.DockStackBottom
import app.cove.companion.design.components.DockSwitcher
import app.cove.companion.design.components.SwipePages
import app.cove.companion.design.components.Tab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DockSwitcherTest {
    @Test
    fun meSitsLeftOfTodayAndTheRestFollowInOrder() {
        assertEquals(listOf(Tab.Me, Tab.Today, Tab.Plan, Tab.Money, Tab.Journal), SwipePages)
    }

    @Test
    fun rowsAnnouncePosition() {
        assertEquals("Me, page 1 of 5", DockSwitcher.tabDescription(Tab.Me))
        assertEquals("Plan, page 3 of 5", DockSwitcher.tabDescription(Tab.Plan))
    }

    @Test
    fun toggleFlips() {
        assertTrue(DockSwitcher.toggle(false))
        assertFalse(DockSwitcher.toggle(true))
    }

    @Test
    fun contentClearsTheDock() {
        assertTrue(DockClearance >= DockBarHeight)
        assertTrue(DockFloatBottom < DockBarHeight)
        assertTrue(DockStackBottom > DockBarHeight)
    }

    @Test
    fun pageDotsCountEveryPage() {
        assertEquals(5, DockSwitcher.pageCount)
        assertEquals(0, DockSwitcher.pageIndex(Tab.Me))
        assertEquals(1, DockSwitcher.pageIndex(Tab.Today))
        assertEquals(4, DockSwitcher.pageIndex(Tab.Journal))
    }

    @Test
    fun dotsSayWhichPageAndHowToChoose() {
        assertEquals("Page 3 of 5, Plan. Tap to choose a page", DockSwitcher.pillDescription(Tab.Plan))
    }

    @Test
    fun pagesFanFromUpToLeft() {
        assertEquals(listOf(90f, 67.5f, 45f, 22.5f, 0f), SwipePages.indices.map { DockSwitcher.angleOf(it) })
    }

    @Test
    fun dragPicksThePageTheFingerPointsAt() {
        assertEquals(0, DockSwitcher.pageToward(left = 0f, up = 100f))
        assertEquals(2, DockSwitcher.pageToward(left = 100f, up = 100f))
        assertEquals(2, DockSwitcher.pageToward(left = 400f, up = 400f))
        assertEquals(4, DockSwitcher.pageToward(left = 100f, up = 0f))
    }

    @Test
    fun slidingPastEitherEndKeepsTheFirstOrLastPage() {
        assertEquals(0, DockSwitcher.pageToward(left = -100f, up = 0f))
        assertEquals(0, DockSwitcher.pageToward(left = -100f, up = -20f))
        assertEquals(4, DockSwitcher.pageToward(left = 100f, up = -20f))
    }

    @Test
    fun downToTheOrbPicksNothing() {
        assertNull(DockSwitcher.pageToward(left = 0f, up = -100f))
        assertNull(DockSwitcher.pageToward(left = 50f, up = -100f))
        assertNull(DockSwitcher.pageToward(left = -50f, up = -100f))
    }
}
