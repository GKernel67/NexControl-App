package com.nexcontrol.core.platform

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nexcontrol.core.domain.repository.SettingsRepository
import com.nexcontrol.core.model.NotificationCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/** Abstraction used by domain code (automation "notify" action, monitors). */
interface UserNotifier {
    suspend fun notify(category: NotificationCategory, title: String, message: String)
}

/**
 * Posts notifications on per-module channels, honouring both the in-app preferences and the system
 * notification permission. Notification text is user-facing and must never contain secrets.
 */
@Singleton
class Notifier @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: SettingsRepository,
) : UserNotifier {
    private val ids = AtomicInteger(FIRST_ID)

    /** Activity launched when a notification is tapped; set by the app module. */
    var contentIntentFactory: ((Context) -> PendingIntent?)? = null

    fun createChannels() {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channels = NotificationCategory.entries.map { category ->
            val (name, description, importance) = when (category) {
                NotificationCategory.CONNECTIVITY ->
                    Triple(R.string.channel_connectivity, R.string.channel_connectivity_desc, NotificationManager.IMPORTANCE_DEFAULT)
                NotificationCategory.DATABASE ->
                    Triple(R.string.channel_database, R.string.channel_database_desc, NotificationManager.IMPORTANCE_DEFAULT)
                NotificationCategory.DEVICES ->
                    Triple(R.string.channel_devices, R.string.channel_devices_desc, NotificationManager.IMPORTANCE_LOW)
                NotificationCategory.AUTOMATION ->
                    Triple(R.string.channel_automation, R.string.channel_automation_desc, NotificationManager.IMPORTANCE_DEFAULT)
                NotificationCategory.SESSIONS ->
                    Triple(R.string.channel_sessions, R.string.channel_sessions_desc, NotificationManager.IMPORTANCE_LOW)
            }
            NotificationChannel(channelId(category), context.getString(name), importance).apply {
                this.description = context.getString(description)
                // Hide content on the lock screen; titles may contain server names.
                lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
            }
        }
        manager.createNotificationChannels(channels)
    }

    override suspend fun notify(category: NotificationCategory, title: String, message: String) {
        if (category !in settings.current().enabledNotifications) return
        if (!canPost()) return
        val notification = NotificationCompat.Builder(context, channelId(category))
            .setSmallIcon(R.drawable.ic_stat_nexcontrol)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(contentIntentFactory?.invoke(context))
            .build()
        @Suppress("MissingPermission") // checked in canPost()
        NotificationManagerCompat.from(context).notify(ids.incrementAndGet(), notification)
    }

    fun canPost(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    companion object {
        private const val FIRST_ID = 1_000
        fun channelId(category: NotificationCategory) = "nex_${category.name.lowercase()}"
    }
}
