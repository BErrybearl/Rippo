package dev.rippo.app.core.theme

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Wave 6A：系统栏明暗「值变化才写入」守卫的纯状态单测。 */
class RippoSystemBarsAppearanceGateTest {

    @Test
    fun firstWritePassesThenSameValueSkips() {
        val gate = RippoSystemBarsAppearanceGate()
        assertTrue(gate.shouldWrite(lightStatusBars = true, lightNavigationBars = true))
        assertFalse(gate.shouldWrite(true, true))
        assertFalse(gate.shouldWrite(true, true))
    }

    @Test
    fun anyValueChangeWritesAgain() {
        val gate = RippoSystemBarsAppearanceGate()
        assertTrue(gate.shouldWrite(false, false))
        assertTrue(gate.shouldWrite(true, true)) // 深 → 浅
        assertFalse(gate.shouldWrite(true, true))
        assertTrue(gate.shouldWrite(false, true)) // 只改一个也写
        assertTrue(gate.shouldWrite(false, false))
        assertFalse(gate.shouldWrite(false, false))
    }
}
