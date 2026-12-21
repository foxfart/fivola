// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.system

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import io.github.foxfart.fivola.heos.DebugLog

/**
 * Writes the developer log to logcat with the tag [TAG], in debuggable (debug) builds only.
 * Release builds drop every message without building it.
 *
 * Read it with `adb logcat -s FIVOLA`.
 */
class LogcatDebugLog(override val enabled: Boolean) : DebugLog {

    override fun write(message: String) {
        if (enabled) Log.d(TAG, message)
    }

    companion object {
        const val TAG = "FIVOLA"

        /** Switched on exactly when the app is debuggable, i.e. in the debug build. */
        fun forApp(context: Context) =
            LogcatDebugLog(enabled = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
    }
}
