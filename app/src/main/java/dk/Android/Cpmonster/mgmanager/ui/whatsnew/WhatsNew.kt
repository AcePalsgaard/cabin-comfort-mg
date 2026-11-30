package dk.Android.Cpmonster.mgmanager.ui.whatsnew

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dk.Android.Cpmonster.mgmanager.BuildConfig
import dk.Android.Cpmonster.mgmanager.data.repository.SettingsRepositoryImpl
import kotlinx.coroutines.delay

/** "What's new" after an update. The text is the Play release notes (see app/build.gradle.kts). */
object WhatsNew {
    const val AUTO_CLOSE_MS = 7_000L

    data class Notes(val title: String, val items: List<String>)

    /**
     * [seen] = versionCode last shown, null = never. A fresh install gets no popup; someone updating
     * from a version before this popup existed ([updated], no [seen] yet) does.
     */
    fun shouldShow(seen: Int?, current: Int, updated: Boolean): Boolean =
        if (seen == null) updated else seen < current

    /** "What's new in 1.6:" as the title, "•" lines as items (a line without one joins the item above). */
    fun parse(text: String): Notes? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val hasTitle = lines.first().endsWith(":") && !lines.first().startsWith("•")
        val title = if (hasTitle) lines.first().removeSuffix(":").trim() else "What's new"
        val items = mutableListOf<String>()
        for (line in if (hasTitle) lines.drop(1) else lines) {
            if (line.startsWith("•") || items.isEmpty()) items += line.removePrefix("•").trim()
            else items[items.size - 1] = items.last() + " " + line
        }
        return Notes(title, items).takeIf { items.isNotEmpty() }
    }

    /** Notes to show now, or null. Marks this version as seen, so it shows only once. */
    suspend fun takeIfNew(context: Context, settings: SettingsRepositoryImpl): Notes? {
        val current = BuildConfig.VERSION_CODE
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val updated = info != null && info.lastUpdateTime > info.firstInstallTime
        val show = shouldShow(settings.whatsNewSeen(), current, updated)
        settings.setWhatsNewSeen(current)
        return if (show) parse(BuildConfig.WHATS_NEW) else null
    }
}

/** Closes by itself after 7 seconds, unless the user taps or scrolls the text to keep reading. */
@Composable
fun WhatsNewDialog(notes: WhatsNew.Notes, onClose: () -> Unit) {
    var keepOpen by remember { mutableStateOf(false) }
    var left by remember { mutableFloatStateOf(1f) }
    val scroll = rememberScrollState()
    // Scrolling means reading: keep it open too.
    LaunchedEffect(scroll.isScrollInProgress) { if (scroll.isScrollInProgress) keepOpen = true }
    LaunchedEffect(keepOpen) {
        if (keepOpen) return@LaunchedEffect
        val start = System.currentTimeMillis()
        while (true) {
            val gone = System.currentTimeMillis() - start
            left = 1f - gone.toFloat() / WhatsNew.AUTO_CLOSE_MS
            if (gone >= WhatsNew.AUTO_CLOSE_MS) break
            delay(50)
        }
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(notes.title) },
        text = {
            Column {
                // The countdown stays in view; only the notes scroll.
                if (!keepOpen) {
                    LinearProgressIndicator(
                        progress = { left.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    )
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(scroll)
                        .clickable(remember { MutableInteractionSource() }, indication = null) { keepOpen = true },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    notes.items.forEach { item ->
                        Row {
                            Text("•", Modifier.padding(end = 8.dp))
                            Text(item, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}
