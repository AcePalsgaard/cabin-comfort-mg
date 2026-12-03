package dk.Android.Cpmonster.mgmanager

import dk.Android.Cpmonster.mgmanager.data.db.CarUse
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Values as a real MG4 reports them (field test 03-12-2026). */
class CarUseTest {
    @Test
    fun lockedAndOffIsNotInUse() = assertFalse(CarUse.inUse(lockStatus = 1, engineStatus = 0))

    /** Our own remote A/C: engineStatus stays 0. */
    @Test
    fun ourOwnRemoteAcIsNotInUse() = assertFalse(CarUse.inUse(lockStatus = 1, engineStatus = 0))

    @Test
    fun unlockedIsInUse() = assertTrue(CarUse.inUse(lockStatus = 0, engineStatus = 0))

    @Test
    fun switchedOnIsInUse() = assertTrue(CarUse.inUse(lockStatus = 0, engineStatus = 1))

    @Test
    fun drivingWithDoorsLockedAgainIsInUse() = assertTrue(CarUse.inUse(lockStatus = 1, engineStatus = 1))

    @Test
    fun unknownIsNotInUse() = assertFalse(CarUse.inUse(null, null))
}
