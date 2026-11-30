package dk.Android.Cpmonster.mgmanager

import android.app.PendingIntent
import android.content.Context

/** Opens the app's front page. Shared by notifications and widgets. */
fun openAppIntent(context: Context): PendingIntent? =
    context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
        PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
