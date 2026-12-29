package com.nexcontrol.app

import android.app.Application
import android.app.PendingIntent
import android.content.Intent
import android.os.StrictMode
import com.nexcontrol.core.logging.LogLevel
import com.nexcontrol.core.logging.NexLog
import com.nexcontrol.core.logging.RingBufferSink
import com.nexcontrol.core.platform.AppLockManager
import com.nexcontrol.core.platform.Notifier
import com.nexcontrol.core.platform.SessionServiceController
import dagger.hilt.android.HiltAndroidApp
import java.util.TimeZone
import javax.inject.Inject

@HiltAndroidApp
class NexControlApplication : Application() {

    @Inject lateinit var logBuffer: RingBufferSink

    @Inject lateinit var lockManager: AppLockManager

    @Inject lateinit var notifier: Notifier

    @Inject lateinit var sessionService: SessionServiceController

    override fun onCreate() {
        if (BuildConfig.DEBUG) enableStrictMode()
        // The first default-time-zone lookup reads the time-zone database from disk (100+ ms): load it in the
        // background before the first screen formats a date.
        Thread({ TimeZone.getDefault() }, "tz-preload").start()
        super.onCreate()
        NexLog.minimumLevel = if (BuildConfig.DEBUG) LogLevel.DEBUG else LogLevel.INFO
        NexLog.addSink(logBuffer)
        if (BuildConfig.DEBUG) NexLog.addSink(LogcatSink)
        lockManager.start()
        notifier.createChannels()
        sessionService.start()
        notifier.contentIntentFactory = { context ->
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        NexLog.i(TAG) { "NexControl ${BuildConfig.VERSION_NAME} started" }
    }

    /** Debug builds log (tag StrictMode) any disk or network access on the main thread and leaked resources. */
    private fun enableStrictMode() {
        StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectAll().penaltyLog().build())
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder()
                .detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects()
                .detectActivityLeaks()
                .detectFileUriExposure()
                .penaltyLog()
                .build(),
        )
    }

    private companion object { const val TAG = "App" }
}
