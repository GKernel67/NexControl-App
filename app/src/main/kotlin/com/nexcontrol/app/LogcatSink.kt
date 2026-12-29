package com.nexcontrol.app

import android.util.Log
import com.nexcontrol.core.logging.LogEntry
import com.nexcontrol.core.logging.LogLevel
import com.nexcontrol.core.logging.LogSink

/** Debug builds only. Entries are already redacted by NexLog before they arrive here. */
internal object LogcatSink : LogSink {
    override fun write(entry: LogEntry) {
        val text = entry.throwableSummary?.let { "${entry.message} [$it]" } ?: entry.message
        val tag = "Nex/${entry.tag}"
        when (entry.level) {
            LogLevel.DEBUG -> Log.d(tag, text)
            LogLevel.INFO -> Log.i(tag, text)
            LogLevel.WARN -> Log.w(tag, text)
            LogLevel.ERROR -> Log.e(tag, text)
        }
    }
}
