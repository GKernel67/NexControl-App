package com.nexcontrol.core.platform

import android.app.Notification
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.nexcontrol.core.domain.SessionRegistry
import com.nexcontrol.core.domain.isLive
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.model.ConnectionKind
import com.nexcontrol.core.model.NotificationCategory
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@AndroidEntryPoint
class SessionKeepAliveService : Service() {

    @Inject lateinit var registry: SessionRegistry

    @Inject lateinit var notifier: Notifier

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground(0, 0)
        scope.launch {
            registry.sessions.map { list ->
                val live = list.filter { it.state.isLive }
                live.count { it.kind == ConnectionKind.SSH } to live.count { it.kind == ConnectionKind.RDP }
            }.distinctUntilChanged().collect { (ssh, rdp) ->
                if (ssh + rdp == 0) {
                    stopSelf()
                } else {
                    startInForeground(ssh, rdp)
                }
            }
        }
    }

    private fun startInForeground(ssh: Int, rdp: Int) {
        val text = getString(R.string.sessions_notification_text, ssh, rdp)
        val notification: Notification = NotificationCompat.Builder(this, Notifier.channelId(NotificationCategory.SESSIONS))
            .setSmallIcon(R.drawable.ic_stat_nexcontrol)
            .setContentTitle(getString(R.string.sessions_notification_title))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(notifier.contentIntentFactory?.invoke(this))
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object { const val NOTIFICATION_ID = 42 }
}

/**
 * Starts the keep-alive service when the first interactive session connects (the app is in the
 * foreground at that moment, which Android requires) and lets it stop itself when the last ends.
 */
@Singleton
class SessionServiceController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: SessionRegistry,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start() {
        scope.launch {
            registry.sessions.map { list -> list.any { it.state.isLive && (it.kind == ConnectionKind.SSH || it.kind == ConnectionKind.RDP) } }
                .distinctUntilChanged()
                .collect { anyLive ->
                    if (anyLive) {
                        try {
                            ContextCompat.startForegroundService(context, Intent(context, SessionKeepAliveService::class.java))
                        } catch (e: IllegalStateException) {
                            // Background start not allowed (e.g. session reconnected while backgrounded).
                            NexLog.w(TAG, e) { "Could not start session keep-alive service" }
                        }
                    }
                }
        }
    }

    private companion object { const val TAG = "SessionService" }
}
