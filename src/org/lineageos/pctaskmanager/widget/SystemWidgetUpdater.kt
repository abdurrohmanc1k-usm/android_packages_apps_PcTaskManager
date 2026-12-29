package org.lineageos.pctaskmanager.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.Executors
import org.lineageos.pctaskmanager.ProcFileSource
import org.lineageos.pctaskmanager.core.HwmonReader
import org.lineageos.pctaskmanager.core.WidgetMonitor
import org.lineageos.pctaskmanager.core.WidgetReadings

/** A widget kind: its provider (what the launcher lists) and how it draws. */
class SystemWidget(val provider: Class<out SystemWidgetProvider>, val renderer: SystemWidgetRenderer)

/**
 * Redraws every system widget on the desktop from one reading, on one background thread so readings never overlap.
 * With no widget left it stops the timer; with the screen off it reads nothing.
 */
object SystemWidgetUpdater {
    private const val TAG = "PcTaskManagerWidgets"
    /** CPU and rates need two readings: the first refresh after start takes the second one this much later. */
    private const val PRIME_MILLIS = 1000L

    private val executor = Executors.newSingleThreadExecutor()
    private val source = ProcFileSource()
    private val monitor = WidgetMonitor(source)
    private val hwmon = HwmonReader(source)

    private val widgets = listOf(
        SystemWidget(CpuWidgetProvider::class.java, CpuRenderer),
        SystemWidget(MemoryWidgetProvider::class.java, MemoryRenderer),
        SystemWidget(DiskWidgetProvider::class.java, DiskRenderer),
        SystemWidget(NetworkWidgetProvider::class.java, NetworkRenderer),
        SystemWidget(BatteryWidgetProvider::class.java, BatteryRenderer),
        SystemWidget(TemperatureWidgetProvider::class.java, TemperatureRenderer),
    )

    fun refreshAsync(context: Context, pending: BroadcastReceiver.PendingResult) {
        val appContext = context.applicationContext
        executor.execute {
            try {
                refresh(appContext)
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not update the widgets", e)
            } finally {
                pending.finish()
            }
        }
    }

    private fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val placed = widgets
            .map { it to manager.getAppWidgetIds(ComponentName(context, it.provider)) }
            .filter { (_, ids) -> ids.isNotEmpty() }
        if (placed.isEmpty()) {
            WidgetTicker.cancel(context)
            return
        }
        val isScreenOn = context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        WidgetTicker.scheduleNext(context, isScreenOn)
        if (!isScreenOn) return
        val snapshot = WidgetSnapshot(context, ::sampleMachine, hwmon::read)
        placed.forEach { (widget, ids) ->
            val views = widget.renderer.render(context, snapshot)
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }

    private fun sampleMachine(): WidgetReadings? = monitor.sample(SystemClock.elapsedRealtime()) ?: run {
        Thread.sleep(PRIME_MILLIS)
        monitor.sample(SystemClock.elapsedRealtime())
    }
}
