package dk.Android.Cpmonster.mgmanager.diag

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Logcat plus a small file the user can send us ("Send log"). Same calls as android.util.Log.
 * Never log passwords, tokens, VINs or usernames: the file leaves the phone.
 * Everything also goes through [LogScrubber] as a safety net.
 * Two files of at most [MAX_BYTES] each (app.log and app.log.1), in no-backup storage.
 */
object AppLog {
    private const val MAX_BYTES = 256 * 1024L
    private val writer = Executors.newSingleThreadExecutor { Thread(it, "AppLog").apply { isDaemon = true } }
    private val time = SimpleDateFormat("dd-MM-yyyy HH:mm:ss.SSS", Locale.ROOT)

    @Volatile private var dir: File? = null

    fun init(context: Context) {
        dir = File(context.noBackupFilesDir, "logs").apply { mkdirs() }
    }

    /** Current and previous log file, oldest first. */
    fun files(): List<File> = dir?.let { d -> listOf(File(d, "app.log.1"), File(d, "app.log")).filter { it.exists() } }.orEmpty()

    fun i(tag: String, msg: String): Int = log("I", tag, msg, null)
    fun w(tag: String, msg: String, t: Throwable? = null): Int = log("W", tag, msg, t)
    fun e(tag: String, msg: String, t: Throwable? = null): Int = log("E", tag, msg, t)

    /** Logcat and file both get the scrubbed text; stack traces too, as exception messages can quote MG. */
    private fun log(level: String, tag: String, msg: String, t: Throwable?): Int {
        val text = LogScrubber.scrub(msg)
        val trace = t?.let { LogScrubber.scrub(stackTrace(it)) }
        val full = if (trace != null) "$text\n$trace" else text
        logcat {
            when (level) {
                "E" -> android.util.Log.e(tag, full)
                "W" -> android.util.Log.w(tag, full)
                else -> android.util.Log.i(tag, full)
            }
        }
        write(level, tag, full)
        return 0
    }

    /** Waits until everything logged so far is on disk. */
    fun flush() {
        runCatching { writer.submit {}.get() }
    }

    // Plain JVM unit tests have no android.util.Log.
    private inline fun logcat(f: () -> Unit) { runCatching(f) }

    private fun write(level: String, tag: String, msg: String) {
        val d = dir ?: return
        val now = Date()
        writer.execute {
            runCatching {
                val file = File(d, "app.log")
                if (file.length() > MAX_BYTES) {
                    val old = File(d, "app.log.1")
                    old.delete()
                    file.renameTo(old)
                }
                val line = StringBuilder()
                    .append(time.format(now)).append(' ').append(level).append(' ').append(tag).append(": ").append(msg)
                file.appendText(line.append('\n').toString())
            }
        }
    }

    private fun stackTrace(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        // The top of the trace is what matters; keep the file small.
        return sw.toString().lineSequence().take(15).joinToString("\n")
    }
}
