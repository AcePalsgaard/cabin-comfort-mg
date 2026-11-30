package dk.Android.Cpmonster.mgmanager.diag

import java.util.concurrent.CopyOnWriteArraySet

/**
 * Last line of defence for the log file: no log call should contain these, but MG's error texts
 * and stack traces can carry anything. Known values (username, VIN, token …) are replaced first,
 * then anything that looks like an email, token, VIN or phone number.
 */
object LogScrubber {
    private const val MAX_LEN = 2_000
    private val secrets = CopyOnWriteArraySet<String>()

    private val patterns = listOf(
        Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""") to "<email>",
        Regex("""eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+(\.[A-Za-z0-9_-]+)?""") to "<token>",
        // Hashes and tokens (SHA-1 password, SHA-256 VIN, access tokens).
        Regex("""\b[A-Fa-f0-9]{32,}\b""") to "<hex>",
        Regex("""\b[A-Za-z0-9_-]{40,}\b""") to "<token>",
        // VIN: 17 capitals/digits without I, O, Q, with at least one digit.
        Regex("""\b(?=[A-HJ-NPR-Z0-9]*[0-9])[A-HJ-NPR-Z0-9]{17}\b""") to "<vin>",
        // Phone numbers (phone logins). No "-", so dates stay readable.
        Regex("""\+?\b\d[\d ]{7,}\d\b""") to "<number>",
    )

    /** MG's event ids are needed to follow a command and say nothing about the user. */
    private val eventId = Regex("""(event-id[=: ]+|eventId[=: ]+)([A-Za-z0-9_-]+)""")
    private val placeholder = Regex("\u0001(\\d+)\u0001")

    /** Values that must never appear in the log. Short values are ignored (too many false hits). */
    fun addSecret(vararg values: String?) {
        values.forEach { v -> v?.trim()?.takeIf { it.length >= 4 }?.let { secrets.add(it) } }
    }

    fun scrub(text: String): String {
        var s = text
        secrets.forEach { s = s.replace(it, "<hidden>", ignoreCase = true) }
        val kept = mutableListOf<String>()
        s = eventId.replace(s) { m ->
            kept.add(m.groupValues[2])
            m.groupValues[1] + "\u0001${kept.size - 1}\u0001"
        }
        patterns.forEach { (re, tag) -> s = re.replace(s, tag) }
        s = placeholder.replace(s) { kept[it.groupValues[1].toInt()] }
        return if (s.length > MAX_LEN) s.take(MAX_LEN) + " …(cut)" else s
    }

    /** For tests. */
    internal fun clearSecrets() = secrets.clear()
}
