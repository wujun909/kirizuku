package moe.shizuku.manager.ui.screen

import moe.shizuku.manager.utils.DebugSwitchState
import org.junit.Assert.assertEquals
import org.junit.Test

class HealthCheckScreenTest {

    @Test
    fun `a switch that is on is ok`() {
        assertEquals(HealthStatus.OK, healthStatusForSwitch(DebugSwitchState.ON, required = true))
        assertEquals(HealthStatus.OK, healthStatusForSwitch(DebugSwitchState.ON, required = false))
    }

    @Test
    fun `a required switch that is off needs attention`() {
        assertEquals(
            HealthStatus.NEEDS_ATTENTION,
            healthStatusForSwitch(DebugSwitchState.OFF, required = true),
        )
    }

    @Test
    fun `an unrequired or intentionally off switch is ok`() {
        assertEquals(HealthStatus.OK, healthStatusForSwitch(DebugSwitchState.OFF, required = false))
        assertEquals(
            HealthStatus.OK,
            healthStatusForSwitch(DebugSwitchState.OFF, required = true, intentionallyOff = true),
        )
    }

    @Test
    fun `a switch Android hides is unknown, never guessed`() {
        assertEquals(
            HealthStatus.UNKNOWN,
            healthStatusForSwitch(DebugSwitchState.UNKNOWN, required = true),
        )
        assertEquals(
            HealthStatus.UNKNOWN,
            healthStatusForSwitch(DebugSwitchState.UNKNOWN, required = false),
        )
    }
}
