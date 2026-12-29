package org.lineageos.pctaskmanager.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The widgets' clock. While the screen is on they are redrawn every 30 seconds; with it off nothing is read and the
 * alarm only comes back every 5 minutes to see whether the screen is on again. The alarms are inexact and do not wake
 * the PC: the system batches them with others, and one missed during sleep fires right after the PC wakes up.
 */
object WidgetTicker {
    private const val SCREEN_ON_MILLIS = 30_000L
    private const val SCREEN_OFF_MILLIS = 5 * 60_000L
    private val DELAY_BY_SCREEN = mapOf(true to SCREEN_ON_MILLIS, false to SCREEN_OFF_MILLIS)

    private val screenListening = AtomicBoolean(false)

    fun scheduleNext(context: Context, isScreenOn: Boolean) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val delay = DELAY_BY_SCREEN.getValue(isScreenOn)
        alarms.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + delay, buildTick(context))
        if (!isScreenOn) listenForScreenOn(context)
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(buildTick(context))
    }

    private fun buildTick(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, WidgetTickReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * Redraws as soon as the screen comes back on, without waiting for the next check. Only a running process can
     * hear the screen turn on (the system does not start an app for it), so the 5 minute check stays as the fallback.
     */
    private fun listenForScreenOn(context: Context) {
        if (!screenListening.compareAndSet(false, true)) return
        context.applicationContext.registerReceiver(
            ScreenOnReceiver(),
            IntentFilter(Intent.ACTION_SCREEN_ON),
            Context.RECEIVER_NOT_EXPORTED,
        )
    }

    private class ScreenOnReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            SystemWidgetUpdater.refreshAsync(context, goAsync())
        }
    }
}

/** The alarm of [WidgetTicker]. */
class WidgetTickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        SystemWidgetUpdater.refreshAsync(context, goAsync())
    }
}
