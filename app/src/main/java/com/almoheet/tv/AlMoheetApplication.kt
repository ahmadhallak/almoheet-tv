package com.almoheet.tv

import android.app.Application
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Local crash breadcrumb for diagnostics; no crash data leaves the device. */
class AlMoheetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val report = buildString {
                    append("time=").append(timestamp).append('\n')
                    append("thread=").append(thread.name).append('\n')
                    append("exception=").append(throwable.javaClass.name).append('\n')
                    append("message=").append(throwable.message.orEmpty().take(500)).append('\n')
                    append(throwable.stackTraceToString().take(8_000))
                }
                openFileOutput("last_crash.log", MODE_PRIVATE).use { it.write(report.toByteArray()) }
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }
}
