package com.tubetv.browser.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Lightweight uncaught-exception logger that records a concise crash summary
 * to `filesDir/last_crash.txt` before delegating to the default handler.
 */
object CrashReporter {

    private const val CRASH_FILE_NAME = "last_crash.txt"
    private const val MAX_STACK_FRAMES = 12

    @Volatile
    private var installed = false

    @Synchronized
    fun install(context: Context) {
        if (installed) return
        val appContext = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val summary = formatCrash(thread, throwable)
                File(appContext.filesDir, CRASH_FILE_NAME).writeText(summary)
            }
            previous?.uncaughtException(thread, throwable)
        }
        installed = true
    }

    fun readLastCrash(context: Context): String? {
        return runCatching {
            val file = File(context.applicationContext.filesDir, CRASH_FILE_NAME)
            if (file.exists()) file.readText().trim().takeIf { it.isNotEmpty() } else null
        }.getOrNull()
    }

    fun clearLastCrash(context: Context) {
        runCatching {
            val file = File(context.applicationContext.filesDir, CRASH_FILE_NAME)
            if (file.exists()) file.delete()
        }
    }

    private fun formatCrash(thread: Thread, throwable: Throwable): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("$timestamp [${thread.name}]")
            appendLine("${throwable.javaClass.name}: ${throwable.message ?: "No message"}")
            val frames = throwable.stackTrace.take(MAX_STACK_FRAMES)
            for (frame in frames) {
                appendLine("  at $frame")
            }
            val cause = throwable.cause
            if (cause != null && cause !== throwable) {
                appendLine("Caused by: ${cause.javaClass.name}: ${cause.message ?: "No message"}")
                for (frame in cause.stackTrace.take(MAX_STACK_FRAMES / 2)) {
                    appendLine("  at $frame")
                }
            }
        }.trim()
    }
}
