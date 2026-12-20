package app.owed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LineTest {
    private val now = 10_000_000_000L
    private fun waits(vararg minutes: Int) = minutes.map { now - it * 60_000L }

    @Test fun everyStopIsReachableWhateverIsWaiting() {
        val cases = listOf(waits(), waits(5), waits(840, 780), waits(4400, 1500, 1140, 840, 300, 120, 60, 28, 4), List(40) { now - it * 1_000_000L }.sorted())
        for (chats in cases) {
            val pulls = Line.pulls(chats, now)
            for (i in Line.stops.indices) assertEquals(i, Line.nearest(pulls, pulls[i]))
            assertTrue(pulls.zipWithNext().all { (a, b) -> b > a })
        }
    }

    @Test fun overdueStartsExactlyAtTheLimit() {
        assertTrue(Line.isOverdue(now - 720 * 60_000L, now, Line.DEFAULT))
        assertTrue(!Line.isOverdue(now - 720 * 60_000L + 1, now, Line.DEFAULT))
    }

    @Test fun lineRestsBelowTheChatsAboveIt() {
        assertEquals(listOf(0f, 132f, 308f), listOf(0, 1, 3).map(Line::restAt))
    }
}
