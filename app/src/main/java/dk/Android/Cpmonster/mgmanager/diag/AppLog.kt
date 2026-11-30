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

    fun i(tag: String, msg: String): Int { logcat { android.util.Log.i(tag, msg) }; write("I", tag, msg, null); return 0 }
    fun w(tag: String, msg: String, t: Throwable? = null): Int { logcat { android.util.Log.w(tag, msg, t) }; write("W", tag, msg, t); return 0 }
    fun e(tag: String, msg: String, t: Throwable? = null): Int { logcat { android.util.Log.e(tag, msg, t) }; write("E", tag, msg, t); return 0 }

    /** Waits until everything logged so far is on disk. */
    fun flush() {
        runCatching { writer.submit {}.get() }
    }

    // Plain JVM unit tests have no android.util.Log.
    private inline fun logcat(f: () -> Unit) { runCatching(f) }

    private fun write(level: String, tag: String, msg: String, t: Throwable?) {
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
                if (t != null) line.append('\n').append(stackTrace(t))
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
