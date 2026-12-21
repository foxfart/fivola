// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.feedback

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.foxfart.fivola.service.R
import io.github.foxfart.fivola.service.engine.Problem

/**
 * Shows a single notification when FIVOLA stops working without the user noticing: the volume
 * key service stopped, or a permission was taken away. Only if notifications are allowed, once
 * per problem until it is solved, and never as a persistent notification.
 */
class ProblemNotifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)
    private val shown = mutableSetOf<Problem>()

    @Synchronized
    fun notify(problem: Problem) {
        if (problem in shown || !allowed()) return
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(context.getString(R.string.problems_channel))
                .setDescription(context.getString(R.string.problems_channel_description))
                .build(),
        )
        val (title, text) = when (problem) {
            Problem.KEY_SERVICE_STOPPED -> R.string.problem_key_service_title to R.string.problem_key_service_text
            Problem.PERMISSION_REVOKED -> R.string.problem_permission_title to R.string.problem_permission_text
        }
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { intent ->
            PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fivola)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager.notify(problem.ordinal + NOTIFICATION_ID_BASE, notification)
        shown += problem
    }

    /** Everything works again: remove the messages and allow new ones. */
    @Synchronized
    fun clear() {
        if (shown.isEmpty()) return
        shown.forEach { manager.cancel(it.ordinal + NOTIFICATION_ID_BASE) }
        shown.clear()
    }

    private fun allowed(): Boolean = manager.areNotificationsEnabled()

    private companion object {
        const val CHANNEL_ID = "problems"
        const val NOTIFICATION_ID_BASE = 100
    }
}
