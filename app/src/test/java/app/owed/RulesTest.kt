package app.owed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RulesTest {
    private fun note(vararg m: Msg, title: String = "Maya", pkg: String = Source.DISCORD.pkg, message: Boolean = true) =
        Note("k", pkg, "ch", title, false, m.toList(), message)
    private val first = Rules.merge(null, note(Msg("Maya", "hi", 100)), 100)!!

    @Test fun firstMessageStartsTheWait() {
        val c = Rules.merge(null, note(Msg("Maya", "hi", 100), Msg("Maya", "you there?", 200)), 300)!!
        assertEquals(100, c.waitingSince); assertEquals(2, c.count); assertEquals("you there?", c.preview)
    }

    @Test fun laterMessagesKeepTheOriginalWait() {
        val b = Rules.merge(first, note(Msg("Maya", "hi", 100), Msg("Maya", "hello", 500)), 500)!!
        assertEquals(100, b.waitingSince); assertEquals(2, b.count)
    }

    @Test fun repostDoesNotBringBackADoneChat() {
        assertNull(Rules.merge(first.copy(state = ChatState.DONE), note(Msg("Maya", "hi", 100)), 900))
    }

    @Test fun newMessageBringsBackADoneChatWithAFreshWait() {
        val c = Rules.merge(first.copy(state = ChatState.DONE), note(Msg("Maya", "hi", 100), Msg("Maya", "hi", 800)), 900)!!
        assertEquals(800, c.waitingSince); assertEquals(1, c.count); assertEquals(ChatState.PENDING, c.state)
    }

    @Test fun ownRepliesAreNotPending() {
        assertNull(Rules.merge(null, note(Msg("Maya", "hi", 100), Msg(null, "hey", 200, mine = true)), 300))
        val c = Rules.merge(null, note(Msg("Maya", "a", 1), Msg(null, "b", 2, mine = true), Msg("Maya", "c", 3)), 4)!!
        assertEquals(1, c.count); assertEquals(3, c.waitingSince)
    }

    @Test fun ownReplyDoesNotClearAPendingChat() {
        assertNull(Rules.merge(first, note(Msg("Maya", "hi", 100), Msg(null, "yo", 200, mine = true)), 300))
    }

    @Test fun ignoredStaysIgnored() {
        assertNull(Rules.merge(first.copy(state = ChatState.IGNORED), note(Msg("Maya", "new", 999)), 999))
    }

    @Test fun countSuffixIsRemovedFromTitles() {
        assertEquals("Maya", Rules.cleanTitle("Maya (3 messages)"))
        assertEquals("Maya", Rules.cleanTitle("Maya (2)"))
        assertEquals("Maya (work)", Rules.cleanTitle("Maya (work)"))
    }

    @Test fun codesAreSkippedButFriendsAreNot() {
        fun reason(title: String, text: String) =
            Rules.skipReason(note(Msg(title, text, 1), title = title, pkg = Source.MESSAGES.pkg), null, emptySet())
        assertEquals(SkipReason.AUTOMATED, reason("729725", "Your balance is low"))
        assertEquals(SkipReason.AUTOMATED, reason("+1 555-010-9999", "Your verification code is 482913"))
        assertNull(reason("Maya", "the door code is 4821"))
        assertNull(reason("+1 555-010-9999", "hey it's Sam, new number"))
    }

    @Test fun nonMessagesAreSkippedUntilAllowed() {
        val n = note(Msg(null, "Maya liked your post", 1), pkg = Source.INSTAGRAM.pkg, message = false)
        assertEquals(SkipReason.NOT_A_MESSAGE, Rules.skipReason(n, null, emptySet()))
        assertEquals(SkipReason.NOT_A_MESSAGE, Rules.skipReason(n, first, emptySet()))
        assertNull(Rules.skipReason(n, null, setOf(Rules.channelId(n.pkg, n.channel))))
    }

    @Test fun hiddenTextKeepsTheKnownName() {
        val hidden = note(Msg(null, "Sensitive notification content hidden", 200), title = "Discord")
        assertEquals(SkipReason.HIDDEN_BY_ANDROID, Rules.skipReason(hidden, null, emptySet()))
        assertNull(Rules.skipReason(hidden, first, emptySet()))
        assertEquals("Maya", Rules.merge(first, hidden, 300)!!.title)
    }

    @Test fun waitLabels() {
        val m = 60_000L
        assertEquals("now", Rules.wait(0, 10)); assertEquals("59m", Rules.wait(0, 59 * m))
        assertEquals("23h", Rules.wait(0, 1439 * m)); assertEquals("3d", Rules.wait(0, 3 * 1440 * m))
    }
}
