package dk.Android.Cpmonster.mgmanager.diag

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import dk.Android.Cpmonster.mgmanager.AppLinks
import dk.Android.Cpmonster.mgmanager.BuildConfig
import dk.Android.Cpmonster.mgmanager.data.auth.AuthState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * "Send log": zips the app log and opens a mail to us with it attached. The user only taps Send.
 * Falls back to the share sheet (Drive, Dropbox …) when there's no mail app.
 */
object LogShare {
    private const val TAG = "LogShare"

    suspend fun send(context: Context, auth: AuthState) {
        AppLog.i(TAG, "Log sent by the user")
        val zip = withContext(Dispatchers.IO) { buildZip(context, auth) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.logs", zip)
        val version = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
        val mail = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(AppLinks.SUPPORT_EMAIL))
            putExtra(Intent.EXTRA_SUBJECT, "Cabin Comfort for MG – log $version")
            putExtra(Intent.EXTRA_TEXT, "What happened? (optional)\n\n")
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            // Mail apps only, so the address and subject are filled in.
            context.startActivity(Intent(mail).apply { selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) })
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent.createChooser(mail, "Send log"))
        }
    }

    private fun buildZip(context: Context, auth: AuthState): File {
        AppLog.flush()
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("dd-MM-yyyy_HHmm", Locale.ROOT).format(Date())
        val zip = File(dir, "cabin-comfort-log_$stamp.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("info.txt"))
            out.write(info(auth).toByteArray())
            out.closeEntry()
            AppLog.files().forEach { f ->
                out.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        return zip
    }

    /** No username, password or VIN. */
    private fun info(auth: AuthState) = buildString {
        appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("Time: ${SimpleDateFormat("dd-MM-yyyy HH:mm:ss Z", Locale.ROOT).format(Date())}")
        appendLine("Server: ${auth.region}")
        appendLine("Guest mode: ${auth.isDemo}")
        appendLine("Logged in: ${auth.isLoggedIn}, needs login: ${auth.needsLogin}, unverified: ${auth.unverified}")
        appendLine("Login: ${if (auth.isEmail) "email" else "phone"}")
        appendLine("Last refusal from MG: ${auth.rejectReason ?: "-"}")
    }
}
