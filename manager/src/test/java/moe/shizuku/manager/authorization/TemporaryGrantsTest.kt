package moe.shizuku.manager.authorization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TemporaryGrantsTest {

    private val now = 1_700_000_000_000L

    @Test
    fun `each duration expires that long after the grant`() {
        assertEquals(now + 10 * 60 * 1000L, expiryAt(now, TemporaryGrantDuration.TEN_MINUTES))
        assertEquals(now + 60 * 60 * 1000L, expiryAt(now, TemporaryGrantDuration.ONE_HOUR))
        assertEquals(now + 24 * 60 * 60 * 1000L, expiryAt(now, TemporaryGrantDuration.ONE_DAY))
    }

    @Test
    fun `a permanent grant has no expiry`() {
        assertNull(expiryAt(now, TemporaryGrantDuration.PERMANENT))
    }

    @Test
    fun `a grant is expired at its expiry, not only after it`() {
        val expiries = mapOf(10001 to now - 1, 10002 to now, 10003 to now + 1)
        assertEquals(listOf(10001, 10002), expiredUids(expiries, now))
    }

    @Test
    fun `no expiries means nothing to revoke and no alarm owed`() {
        assertEquals(emptyList<Int>(), expiredUids(emptyMap(), now))
        assertNull(nextExpiry(emptyMap()))
    }

    @Test
    fun `the next alarm is the earliest expiry`() {
        val expiries = mapOf(10001 to now + 3_600_000L, 10002 to now + 600_000L)
        assertEquals(now + 600_000L, nextExpiry(expiries))
    }

    @Test
    fun `remaining minutes round up and never go below zero`() {
        assertEquals(10L, remainingMinutes(now + 10 * 60 * 1000L, now))
        assertEquals(1L, remainingMinutes(now + 1_000L, now))
        assertEquals(0L, remainingMinutes(now, now))
        assertEquals(0L, remainingMinutes(now - 60_000L, now))
    }
}
