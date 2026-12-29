package org.lineageos.pctaskmanager.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/**
 * The desktop widgets of the task manager. Every provider redraws all of them: they share one reading of the machine
 * and one timer (WidgetTicker), so two widgets on the desktop cost the same as one.
 */
abstract class SystemWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        SystemWidgetUpdater.refreshAsync(context, goAsync())
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        SystemWidgetUpdater.refreshAsync(context, goAsync())
    }

    /** The last widget of this kind left the desktop: the timer stops when no other kind is left either. */
    override fun onDisabled(context: Context) {
        SystemWidgetUpdater.refreshAsync(context, goAsync())
    }
}

class CpuWidgetProvider : SystemWidgetProvider()

class MemoryWidgetProvider : SystemWidgetProvider()

class DiskWidgetProvider : SystemWidgetProvider()

class NetworkWidgetProvider : SystemWidgetProvider()

class BatteryWidgetProvider : SystemWidgetProvider()

class TemperatureWidgetProvider : SystemWidgetProvider()
