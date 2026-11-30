package dk.Android.Cpmonster.mgmanager

import dk.Android.Cpmonster.mgmanager.data.db.CarUse
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CarUseTest {
    @Test
    fun lockedAndParkedIsNotInUse() = assertFalse(CarUse.inUse(lockStatus = 1, engineStatus = 0, handBrake = 1))

    @Test
    fun ourOwnRemoteAcIsNotInUse() = assertFalse(CarUse.inUse(lockStatus = 1, engineStatus = 1, handBrake = 1))

    @Test
    fun unlockedIsInUse() = assertTrue(CarUse.inUse(lockStatus = 0, engineStatus = 0, handBrake = 1))

    @Test
    fun drivingWithDoorsAutoLockedIsInUse() = assertTrue(CarUse.inUse(lockStatus = 1, engineStatus = 1, handBrake = 0))

    @Test
    fun unknownIsNotInUse() = assertFalse(CarUse.inUse(null, null, null))
}
