package dk.Android.Cpmonster.mgmanager.ui.home

import org.junit.Assert.assertEquals
import org.junit.Test

class BatterySegmentsTest {
    @Test
    fun segments() {
        assertEquals(0, batterySegments(0.0))
        assertEquals(1, batterySegments(3.0))
        assertEquals(1, batterySegments(10.0))
        assertEquals(8, batterySegments(78.0))
        assertEquals(10, batterySegments(100.0))
        assertEquals(10, batterySegments(104.0))
    }
}
