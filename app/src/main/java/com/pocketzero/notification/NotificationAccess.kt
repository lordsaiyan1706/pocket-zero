package com.pocketzero.notification

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pocketzero.R
import com.pocketzero.notification.filters.NotificationExtractor
import com.pocketzero.notification.listener.TransactionNotificationListener

object NotificationAccess {
    private const val TEST_CHANNEL = "detection_test"
    private const val TEST_ID = 4242

    fun isGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun settingsIntent(context: Context): Intent {
        val component = ComponentName(context, TransactionNotificationListener::class.java)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component.flattenToString())
        } else {
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun fallbackSettingsIntent(): Intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Asks the system to rebind the listener if it was killed (e.g. by aggressive battery management). */
    fun requestRebind(context: Context) {
        if (isGranted(context)) {
            runCatching { NotificationListenerService.requestRebind(ComponentName(context, TransactionNotificationListener::class.java)) }
        }
    }

    fun canPostNotifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: false

    /** Opens the system list; we do not request the restricted direct-exemption permission. */
    fun batterySettingsIntent(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Posts a local notification that the listener recognises as a test. It goes through the full pipeline in
     * dry-run mode, proving end to end that notifications reach the app. Nothing is saved.
     */
    fun postTestNotification(context: Context, text: String): Boolean {
        if (!canPostNotifications(context)) return false
        val nm = context.getSystemService(NotificationManager::class.java) ?: return false
        nm.createNotificationChannel(
            NotificationChannel(TEST_CHANNEL, context.getString(R.string.channel_test_name), NotificationManager.IMPORTANCE_LOW).apply {
                description = context.getString(R.string.channel_test_desc)
            },
        )
        val notification = NotificationCompat.Builder(context, TEST_CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Detection test")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setTimeoutAfter(30_000)
            .addExtras(android.os.Bundle().apply { putBoolean(NotificationExtractor.TEST_EXTRA, true) })
            .build()
        return runCatching { nm.notify(TEST_ID, notification); true }.getOrDefault(false)
    }
}
