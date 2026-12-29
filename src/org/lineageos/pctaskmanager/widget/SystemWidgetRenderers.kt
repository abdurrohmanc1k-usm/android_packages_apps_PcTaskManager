package org.lineageos.pctaskmanager.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import kotlin.math.roundToInt
import org.lineageos.pctaskmanager.MainActivity
import org.lineageos.pctaskmanager.R
import org.lineageos.pctaskmanager.core.Formats
import org.lineageos.pctaskmanager.core.RateScale
import org.lineageos.pctaskmanager.core.SensorKind
import org.lineageos.pctaskmanager.core.TemperatureReading
import org.lineageos.pctaskmanager.core.WidgetReadings

/** What one refresh read, shared by every widget. Each part is read only when a widget on the desktop needs it. */
class WidgetSnapshot(
    context: Context,
    sampleMachine: () -> WidgetReadings?,
    readTemperatures: () -> List<TemperatureReading>,
) {
    val machine: WidgetReadings? by lazy(sampleMachine)
    val battery: BatteryReading by lazy { BatteryReader.read(context) }
    val temperatures: List<TemperatureReading> by lazy(readTemperatures)
    val formats = Formats(context.resources.configuration.locales[0])
}

/** How one widget draws a snapshot. */
interface SystemWidgetRenderer {
    fun render(context: Context, snapshot: WidgetSnapshot): RemoteViews
}

/**
 * One layout in two sizes: the launcher picks the full one from [FULL_HEIGHT_DP] up, and below it the compact one,
 * where [compactHiddenIds] (the graph, the list) are gone and only the title, the value and a line of detail stay.
 */
abstract class ResponsiveRenderer(private val layoutId: Int) : SystemWidgetRenderer {
    protected open val compactHiddenIds = intArrayOf(R.id.graph)

    final override fun render(context: Context, snapshot: WidgetSnapshot): RemoteViews {
        val full = buildViews(context, snapshot)
        val compact = buildViews(context, snapshot)
        compactHiddenIds.forEach { compact.setViewVisibility(it, View.GONE) }
        return RemoteViews(mapOf(SizeF(MIN_DP, MIN_DP) to compact, SizeF(MIN_DP, FULL_HEIGHT_DP) to full))
    }

    private fun buildViews(context: Context, snapshot: WidgetSnapshot) = RemoteViews(context.packageName, layoutId).apply {
        setOnClickPendingIntent(android.R.id.background, buildOpenIntent(context))
        fill(context, snapshot)
    }

    protected abstract fun RemoteViews.fill(context: Context, snapshot: WidgetSnapshot)

    /** A click opens the task manager. */
    protected open fun buildTarget(context: Context) = Intent(context, MainActivity::class.java)

    private fun buildOpenIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        buildTarget(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    protected companion object {
        const val MIN_DP = 40f
        const val FULL_HEIGHT_DP = 100f
        const val PERCENT = 100.0
        /** Shown while there is no reading yet. */
        const val NO_VALUE = "-"
    }
}

/** The machine's readings, or a dash and empty bars when /proc could not be read. */
abstract class MachineRenderer(layoutId: Int) : ResponsiveRenderer(layoutId) {
    final override fun RemoteViews.fill(context: Context, snapshot: WidgetSnapshot) {
        val machine = snapshot.machine ?: return setTextViewText(R.id.value, NO_VALUE)
        fillMachine(context, machine, snapshot.formats)
    }

    protected abstract fun RemoteViews.fillMachine(context: Context, machine: WidgetReadings, formats: Formats)

    protected fun Context.formatPercent(percent: Double): String = getString(R.string.widget_percent, percent.roundToInt())
}

object CpuRenderer : MachineRenderer(R.layout.widget_cpu) {
    override fun RemoteViews.fillMachine(context: Context, machine: WidgetReadings, formats: Formats) {
        setTextViewText(R.id.value, context.formatPercent(machine.cpuPercent))
        val speed = machine.cpuSpeedMhz.takeIf { it > 0 }?.let { context.getString(R.string.widget_cpu_speed, formats.formatSpeed(it)) }
        setTextViewText(R.id.detail, speed.orEmpty())
        Bars.fill(this, Bars.IDS, machine.cpuHistory, PERCENT)
    }
}

object MemoryRenderer : MachineRenderer(R.layout.widget_memory) {
    override fun RemoteViews.fillMachine(context: Context, machine: WidgetReadings, formats: Formats) {
        val memory = machine.memory
        setTextViewText(R.id.value, context.formatPercent(PERCENT * memory.usedFraction))
        setTextViewText(
            R.id.detail,
            context.getString(R.string.widget_used_of_total, formats.formatMemory(memory.usedKb), formats.formatMemory(memory.totalKb)),
        )
        Bars.fill(this, Bars.IDS, machine.memoryHistory, PERCENT)
    }
}

/** Disk activity of the busiest disk, the read and write rates of all of them, and the free space of the user's data. */
object DiskRenderer : MachineRenderer(R.layout.widget_disk) {
    override val compactHiddenIds = intArrayOf(R.id.graph, R.id.detail_extra)

    override fun RemoteViews.fillMachine(context: Context, machine: WidgetReadings, formats: Formats) {
        setTextViewText(R.id.value, context.formatPercent(machine.diskActivePercent))
        setTextViewText(
            R.id.detail,
            context.getString(
                R.string.widget_disk_rates,
                formats.formatRate(machine.diskReadBytesPerSecond),
                formats.formatRate(machine.diskWriteBytesPerSecond),
            ),
        )
        val data = StatFs(Environment.getDataDirectory().path)
        setTextViewText(
            R.id.detail_extra,
            context.getString(R.string.widget_disk_free, formats.formatBytes(data.availableBytes), formats.formatBytes(data.totalBytes)),
        )
        setViewVisibility(R.id.detail_extra, View.VISIBLE)
        Bars.fill(this, Bars.IDS, machine.diskHistory, PERCENT)
    }
}

/** Receive and send on one scale, so the two graphs compare. */
object NetworkRenderer : MachineRenderer(R.layout.widget_network) {
    override fun RemoteViews.fillMachine(context: Context, machine: WidgetReadings, formats: Formats) {
        setTextViewText(R.id.value, context.getString(R.string.widget_receive, formats.formatRate(machine.receiveBytesPerSecond)))
        setTextViewText(R.id.detail, context.getString(R.string.widget_send, formats.formatRate(machine.sendBytesPerSecond)))
        val peak = (machine.receiveHistory + machine.sendHistory).maxOrNull() ?: 0.0
        val ceiling = RateScale.ceiling(peak)
        Bars.fill(this, Bars.RECEIVE_IDS, machine.receiveHistory, ceiling)
        Bars.fill(this, Bars.SEND_IDS, machine.sendHistory, ceiling)
    }
}

/** Charge, what the battery is doing with the time left, and its health. A click opens the battery settings. */
object BatteryRenderer : ResponsiveRenderer(R.layout.widget_battery) {
    override val compactHiddenIds = intArrayOf(R.id.level, R.id.detail_extra)

    private val STATUS_TEXT: Map<Int, (Context, BatteryReading) -> String> = mapOf(
        BatteryManager.BATTERY_STATUS_CHARGING to { context: Context, battery: BatteryReading ->
            battery.timeLeftMillis?.let { context.getString(R.string.widget_battery_full_in, formatDuration(context, it)) }
                ?: context.getString(R.string.widget_battery_charging)
        },
        BatteryManager.BATTERY_STATUS_DISCHARGING to { context: Context, battery: BatteryReading ->
            battery.timeLeftMillis?.let { context.getString(R.string.widget_battery_time_left, formatDuration(context, it)) }
                ?: context.getString(R.string.widget_battery_on_battery)
        },
        BatteryManager.BATTERY_STATUS_FULL to { context: Context, _: BatteryReading -> context.getString(R.string.widget_battery_full) },
        BatteryManager.BATTERY_STATUS_NOT_CHARGING to { context: Context, _: BatteryReading ->
            context.getString(R.string.widget_battery_not_charging)
        },
    )

    /** Problems the battery service reports; without one, the measured health or "good". */
    private val HEALTH_PROBLEMS = mapOf(
        BatteryManager.BATTERY_HEALTH_OVERHEAT to R.string.widget_battery_overheat,
        BatteryManager.BATTERY_HEALTH_COLD to R.string.widget_battery_cold,
        BatteryManager.BATTERY_HEALTH_DEAD to R.string.widget_battery_dead,
        BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE to R.string.widget_battery_over_voltage,
        BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE to R.string.widget_battery_failure,
    )

    private val PLUGGED_TEXT = mapOf(true to R.string.widget_battery_charging, false to R.string.widget_battery_on_battery)

    private const val MINUTES_PER_HOUR = 60L
    private const val MILLIS_PER_MINUTE = 60_000L

    override fun buildTarget(context: Context) = Intent(Intent.ACTION_POWER_USAGE_SUMMARY)

    override fun RemoteViews.fill(context: Context, snapshot: WidgetSnapshot) {
        val battery = snapshot.battery
        if (!battery.isPresent) return fillWithoutBattery(context)
        setTextViewText(R.id.value, context.getString(R.string.widget_percent, battery.level))
        setProgressBar(R.id.level, PERCENT.toInt(), battery.level, false)
        setTextViewText(R.id.detail, buildStatus(context, battery))
        setTextViewText(R.id.detail_extra, buildHealth(context, battery))
    }

    private fun RemoteViews.fillWithoutBattery(context: Context) {
        setTextViewText(R.id.value, NO_VALUE)
        setTextViewText(R.id.detail, context.getString(R.string.widget_battery_none))
        setViewVisibility(R.id.level, View.GONE)
        setViewVisibility(R.id.detail_extra, View.GONE)
    }

    private fun buildStatus(context: Context, battery: BatteryReading): String =
        STATUS_TEXT[battery.status]?.invoke(context, battery) ?: context.getString(PLUGGED_TEXT.getValue(battery.isPlugged))

    private fun buildHealth(context: Context, battery: BatteryReading): String {
        HEALTH_PROBLEMS[battery.health]?.let { return context.getString(it) }
        return battery.stateOfHealthPercent?.let { context.getString(R.string.widget_battery_health_percent, it) }
            ?: context.getString(R.string.widget_battery_health_good)
    }

    private fun formatDuration(context: Context, millis: Long): String {
        val minutes = millis / MILLIS_PER_MINUTE
        val hours = minutes / MINUTES_PER_HOUR
        if (hours == 0L) return context.getString(R.string.widget_duration_minutes, minutes.toInt())
        return context.getString(R.string.widget_duration_hours, hours.toInt(), (minutes % MINUTES_PER_HOUR).toInt())
    }
}

/** The hottest sensor in the header, then one row per kind; the battery's own sensor comes from the battery service. */
object TemperatureRenderer : ResponsiveRenderer(R.layout.widget_temperatures) {
    private val ROW_IDS = intArrayOf(R.id.temp_row_0, R.id.temp_row_1, R.id.temp_row_2, R.id.temp_row_3, R.id.temp_row_4, R.id.temp_row_5)
    private val LABEL_IDS =
        intArrayOf(R.id.temp_label_0, R.id.temp_label_1, R.id.temp_label_2, R.id.temp_label_3, R.id.temp_label_4, R.id.temp_label_5)
    private val VALUE_IDS =
        intArrayOf(R.id.temp_value_0, R.id.temp_value_1, R.id.temp_value_2, R.id.temp_value_3, R.id.temp_value_4, R.id.temp_value_5)

    private val LABELS = mapOf(
        SensorKind.CPU to R.string.widget_sensor_cpu,
        SensorKind.GPU to R.string.widget_sensor_gpu,
        SensorKind.DISK to R.string.widget_sensor_disk,
        SensorKind.BOARD to R.string.widget_sensor_board,
        SensorKind.WIFI to R.string.widget_sensor_wifi,
        SensorKind.BATTERY to R.string.widget_sensor_battery,
    )

    override fun RemoteViews.fill(context: Context, snapshot: WidgetSnapshot) {
        val readings = (snapshot.temperatures + readBattery(snapshot)).take(ROW_IDS.size)
        val hottest = readings.maxOfOrNull { it.celsius }
            ?: return fillWithoutSensors(context)
        setTextViewText(R.id.value, formatCelsius(context, hottest))
        readings.forEachIndexed { index, reading ->
            setViewVisibility(ROW_IDS[index], View.VISIBLE)
            setTextViewText(LABEL_IDS[index], context.getString(LABELS.getValue(reading.kind)))
            setTextViewText(VALUE_IDS[index], formatCelsius(context, reading.celsius))
        }
    }

    private fun readBattery(snapshot: WidgetSnapshot): List<TemperatureReading> {
        val battery = snapshot.battery
        val celsius = battery.temperatureCelsius?.takeIf { battery.isPresent } ?: return emptyList()
        return listOf(TemperatureReading(SensorKind.BATTERY, celsius))
    }

    private fun RemoteViews.fillWithoutSensors(context: Context) {
        setTextViewText(R.id.value, NO_VALUE)
        setTextViewText(R.id.detail, context.getString(R.string.widget_temperatures_none))
        setViewVisibility(R.id.detail, View.VISIBLE)
    }

    private fun formatCelsius(context: Context, celsius: Double) = context.getString(R.string.value_celsius, celsius.roundToInt())
}
