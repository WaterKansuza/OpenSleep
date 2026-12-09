package org.opensleep.app.service.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRingingStateTest {

    @Test
    fun `regular alarm marks ringing with snooze enabled and resets cleanly on stop`() {
        val holder = AlarmRingingState()
        assertFalse(holder.state.value.isRinging)

        holder.markRinging(alarmId = 7L, label = "Báo thức sáng")
        val ringing = holder.state.value
        assertTrue(ringing.isRinging)
        assertEquals(7L, ringing.alarmId)
        assertEquals("Báo thức sáng", ringing.label)
        assertTrue(ringing.canSnooze)

        holder.markStopped()
        assertFalse(holder.state.value.isRinging)
    }

    @Test
    fun `power nap alarm disables snooze option`() {
        val holder = AlarmRingingState()
        holder.markRinging(alarmId = -1L, label = "Hết giờ chợp mắt (Power Nap 20p)")

        val ringing = holder.state.value
        assertTrue(ringing.isRinging)
        assertEquals(-1L, ringing.alarmId)
        assertFalse(ringing.canSnooze)
    }

    @Test
    fun `resolveFadeSeconds respects config and clamps between 5 and 120 with 12s default`() {
        assertEquals(12, AlarmRingingService.resolveFadeSeconds(null))
        assertEquals(45, AlarmRingingService.resolveFadeSeconds(45))
        assertEquals(5, AlarmRingingService.resolveFadeSeconds(1))
        assertEquals(120, AlarmRingingService.resolveFadeSeconds(300))
    }
}
