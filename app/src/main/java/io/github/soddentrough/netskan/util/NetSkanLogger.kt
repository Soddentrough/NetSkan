package io.github.soddentrough.netskan.util

import android.util.Log
import io.github.soddentrough.netskan.BuildConfig

object NetSkanLogger {
    private const val DEFAULT_TAG = "NetSkan"

    fun d(tag: String = DEFAULT_TAG, message: String) {
        if (!BuildConfig.DEBUG) return
        try {
            Log.d(tag, message)
        } catch (_: Throwable) {
            // Running inside plain JVM unit tests where android.util.Log is stubbed
        }
    }

    fun w(tag: String = DEFAULT_TAG, message: String, throwable: Throwable? = null) {
        try {
            if (throwable != null) {
                Log.w(tag, message, throwable)
            } else {
                Log.w(tag, message)
            }
        } catch (_: Throwable) {
            // Running inside plain JVM unit tests
        }
    }
}
