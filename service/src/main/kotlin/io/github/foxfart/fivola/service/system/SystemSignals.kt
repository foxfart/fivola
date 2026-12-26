// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.foxfart.fivola.service.system

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.view.accessibility.AccessibilityManager
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.foxfart.fivola.service.engine.SystemPermissions
import io.github.foxfart.fivola.service.keys.VolumeKeyService

/** Runtime permission for talking to devices in the local network (Android 17, API 37, and newer). */
const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"
private const val LOCAL_NETWORK_PERMISSION_SDK = 37

/** Whether Android asks the user for local network access (Android 17 and newer). */
@get:ChecksSdkIntAtLeast(api = LOCAL_NETWORK_PERMISSION_SDK)
val localNetworkPermissionRequired: Boolean get() = Build.VERSION.SDK_INT >= LOCAL_NETWORK_PERMISSION_SDK

/** Whether FIVOLA may talk to devices in the local network. Always true before Android 17. */
fun hasLocalNetworkAccess(context: Context): Boolean =
    !localNetworkPermissionRequired ||
        ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

/** Whether FIVOLA's volume key service is switched on in the accessibility settings. */
fun isKeyServiceEnabled(context: Context): Boolean {
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
    val ours = ComponentName(context, VolumeKeyService::class.java)
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { info ->
        val service = info.resolveInfo.serviceInfo
        service.packageName == ours.packageName && service.name == ours.className
    }
}

/** Reads every permission the engine cares about, except notification access. */
fun readSystemPermissions(context: Context) = SystemPermissions(
    localNetworkRequired = localNetworkPermissionRequired,
    localNetworkAccess = hasLocalNetworkAccess(context),
    keyServiceEnabled = isKeyServiceEnabled(context),
    postNotifications = NotificationManagerCompat.from(context).areNotificationsEnabled(),
)

/** Whether the screen is on. Only then do volume keys reach the accessibility service. */
fun isScreenOn(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isInteractive != false

/**
 * Calls [onScreenOn] and [onScreenOff] on the main thread every time the screen turns on or off,
 * for as long as the process lives.
 */
fun registerScreenListener(context: Context, onScreenOn: () -> Unit, onScreenOff: () -> Unit) {
    ContextCompat.registerReceiver(
        context,
        object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    Intent.ACTION_SCREEN_ON -> onScreenOn()
                    Intent.ACTION_SCREEN_OFF -> onScreenOff()
                }
            }
        },
        IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) },
        ContextCompat.RECEIVER_NOT_EXPORTED,
    )
}
