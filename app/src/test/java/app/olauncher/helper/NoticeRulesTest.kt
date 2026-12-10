package app.olauncher.helper

import app.olauncher.helper.NoticeRules.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoticeRulesTest {

    private fun kind(category: String?, summary: Boolean = false, ongoing: Boolean = false, messaging: Boolean = false) =
        NoticeRules.kind(category, summary, ongoing, messaging)

    @Test
    fun callsAndMissedCallsAreCalls() {
        assertEquals(Kind.CALL, kind("call"))
        assertEquals(Kind.CALL, kind("missed_call"))
    }

    @Test
    fun messagesByCategoryOrMessagingStyle() {
        assertEquals(Kind.MESSAGE, kind("msg"))
        // Some chat apps set no category but use MessagingStyle
        assertEquals(Kind.MESSAGE, kind(null, messaging = true))
    }

    @Test
    fun otherNotificationsAreIgnored() {
        assertNull(kind(null))
        assertNull(kind("email"))
        assertNull(kind("transport"))
    }

    @Test
    fun ongoingCallsAndGroupSummariesAreDropped() {
        assertNull(kind("call", ongoing = true))
        assertNull(kind("msg", summary = true))
    }

    @Test
    fun keepsTheThreeNewestNewestFirst() {
        assertEquals(listOf(9L, 7L, 5L), NoticeRules.newest(listOf(1L, 9L, 5L, 7L, 3L)) { it })
        assertEquals(listOf(2L), NoticeRules.newest(listOf(2L)) { it })
    }
}
