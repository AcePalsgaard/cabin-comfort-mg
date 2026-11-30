package dk.Android.Cpmonster.mgmanager

import dk.Android.Cpmonster.mgmanager.ui.whatsnew.WhatsNew
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {
    @Test
    fun freshInstallSeesNothing() = assertFalse(WhatsNew.shouldShow(seen = null, current = 8, updated = false))

    @Test
    fun updateFromBeforeThePopupShowsIt() = assertTrue(WhatsNew.shouldShow(seen = null, current = 8, updated = true))

    @Test
    fun newVersionShowsIt() = assertTrue(WhatsNew.shouldShow(seen = 7, current = 8, updated = true))

    @Test
    fun onlyOncePerVersion() = assertFalse(WhatsNew.shouldShow(seen = 8, current = 8, updated = true))

    @Test
    fun parsesReleaseNotes() {
        val n = WhatsNew.parse("What's new in 1.6:\n• First thing\n• Second thing\n  goes on here\n")!!
        assertEquals("What's new in 1.6", n.title)
        assertEquals(listOf("First thing", "Second thing goes on here"), n.items)
    }

    @Test
    fun noTitleLine() {
        val n = WhatsNew.parse("• Only a bullet")!!
        assertEquals("What's new", n.title)
        assertEquals(listOf("Only a bullet"), n.items)
    }

    @Test
    fun emptyNotesShowNothing() = assertNull(WhatsNew.parse("  \n"))
}
