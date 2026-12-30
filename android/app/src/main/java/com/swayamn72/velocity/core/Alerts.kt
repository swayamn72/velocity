package com.swayamn72.velocity.core

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.runtime.Composable
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.swayamn72.velocity.R
import com.swayamn72.velocity.app.MainActivity
import kotlinx.coroutines.launch

/** Everything the app shows outside its own pages. */
object Alerts {
    /** Riders can turn each kind on and off in the settings of the phone. */
    enum class Kind(val label: String, val importance: Int) {
        /** Stays there during a live ride, without a sound. */
        Live("Live ride", NotificationManagerCompat.IMPORTANCE_LOW),
        Signals("Signals from your group", NotificationManagerCompat.IMPORTANCE_HIGH),
        Reminders("Reminders", NotificationManagerCompat.IMPORTANCE_DEFAULT),
    }

    fun makeChannels(context: Context) {
        NotificationManagerCompat.from(context).createNotificationChannelsCompat(
            Kind.entries.map {
                NotificationChannelCompat.Builder(it.name, it.importance).setName(it.label).build()
            },
        )
    }

    fun build(context: Context, kind: Kind, title: String, text: String? = null): Notification =
        NotificationCompat.Builder(context, kind.name)
            .setSmallIcon(R.drawable.ic_motorbike)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(kind == Kind.Live)
            .setAutoCancel(kind != Kind.Live)
            .setCategory(
                when (kind) {
                    Kind.Live -> NotificationCompat.CATEGORY_NAVIGATION
                    Kind.Signals -> NotificationCompat.CATEGORY_MESSAGE
                    Kind.Reminders -> NotificationCompat.CATEGORY_REMINDER
                },
            )
            .setContentIntent(
                PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    /** The same id replaces the older one. Without permission nothing happens. */
    fun show(context: Context, kind: Kind, id: String, title: String, text: String? = null) {
        val isAllowed = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, POST_NOTIFICATIONS) == PERMISSION_GRANTED
        if (!isAllowed) return
        NotificationManagerCompat.from(context).notify(id, 1, build(context, kind, title, text))
    }
}

/** Asks if the app may show notifications. Android asks at most twice, and never before 13. */
@Composable
fun rememberNotificationRequest(): () -> Unit {
    val launcher = rememberLauncherForActivityResult(RequestPermission()) {}
    return { if (Build.VERSION.SDK_INT >= 33) launcher.launch(POST_NOTIFICATIONS) }
}
