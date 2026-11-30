package dk.Android.Cpmonster.mgmanager

import dk.Android.Cpmonster.mgmanager.diag.LogScrubber
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogScrubberTest {
    @After fun tearDown() = LogScrubber.clearSecrets()

    @Test fun knownSecretsAreHidden() {
        LogScrubber.addSecret("someone", "LSJA24U12NG123456")
        val out = LogScrubber.scrub("User Someone has no car LSJA24U12NG123456")
        assertFalse(out.contains("someone", ignoreCase = true))
        assertFalse(out.contains("LSJA24U12NG123456"))
    }

    @Test fun emailVinTokenAndPhoneLookalikesAreHidden() {
        val out = LogScrubber.scrub(
            "a.b@example.com LSJW1234567890123 eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abc " +
                "da39a3ee5e6b4b0d3255bfef95601890afd80709 +45 12 34 56 78",
        )
        assertEquals("<email> <vin> <token> <hex> <number>", out)
    }

    @Test fun normalLinesStayReadable() {
        val line = "POST vehicle/control event-id=0 -> code=0 msg=processing eventId=1734567890123456 data=false"
        assertEquals(line, LogScrubber.scrub(line))
        val other = "Next scheduled start: 2026-12-01T07:00 · REFRESH_STATUS failed (attempt 3): HTTP 502 · charge limit 80% -> 90%"
        assertEquals(other, LogScrubber.scrub(other))
    }

    @Test fun shortSecretsAreIgnoredAndLongTextIsCut() {
        LogScrubber.addSecret("abc", null, "")
        assertEquals("abc", LogScrubber.scrub("abc"))
        assertTrue(LogScrubber.scrub("x".repeat(5_000)).length < 2_100)
    }
}
