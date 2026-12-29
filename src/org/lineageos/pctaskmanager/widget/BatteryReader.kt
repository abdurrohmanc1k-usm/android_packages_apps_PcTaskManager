package org.lineageos.pctaskmanager.widget

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** The battery as the widget shows it. [timeLeftMillis] is to full while charging and to empty on battery. */
data class BatteryReading(
    val isPresent: Boolean,
    val level: Int,
    val status: Int,
    val isPlugged: Boolean,
    val health: Int,
    val stateOfHealthPercent: Int?,
    val temperatureCelsius: Double?,
    val timeLeftMillis: Long?,
)

/**
 * Reads the battery from the system's last battery broadcast and BatteryManager's properties. On a PC they come from our
 * health HAL (device/pc/pc_x86_64/health), which works out charge, current and state of health from the ACPI battery's
 * energy files.
 */
object BatteryReader {
    /** BatteryManager.BATTERY_PROPERTY_STATE_OF_HEALTH, behind a feature flag in the SDK. */
    private const val PROPERTY_STATE_OF_HEALTH = 10
    private const val PERCENT = 100
    private const val TENTHS = 10.0
    private const val MILLIS_PER_HOUR = 3_600_000.0
    /** Longer estimates come from a current too small to measure. */
    private const val MAX_TIME_LEFT_MILLIS = 48 * 3_600_000L

    private val TIME_LEFT_BY_STATUS: Map<Int, (BatteryManager, Int) -> Long?> = mapOf(
        BatteryManager.BATTERY_STATUS_CHARGING to ::estimateTimeToFull,
        BatteryManager.BATTERY_STATUS_DISCHARGING to { manager: BatteryManager, _: Int -> estimateTimeToEmpty(manager) },
    )

    fun read(context: Context): BatteryReading {
        val battery = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return BatteryReading(false, 0, BatteryManager.BATTERY_STATUS_UNKNOWN, false, BatteryManager.BATTERY_HEALTH_UNKNOWN, null, null, null)
        val manager = context.getSystemService(BatteryManager::class.java)
        val level = levelOf(battery)
        val status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        return BatteryReading(
            isPresent = battery.getBooleanExtra(BatteryManager.EXTRA_PRESENT, false),
            level = level,
            status = status,
            isPlugged = battery.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            health = battery.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN),
            stateOfHealthPercent = manager?.let(::readStateOfHealth),
            temperatureCelsius = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0).takeIf { it > 0 }?.div(TENTHS),
            timeLeftMillis = manager?.let { TIME_LEFT_BY_STATUS[status]?.invoke(it, level) }
                ?.takeIf { it in 1L..MAX_TIME_LEFT_MILLIS },
        )
    }

    private fun levelOf(battery: Intent): Int {
        val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, PERCENT).takeIf { it > 0 } ?: PERCENT
        return (PERCENT * level / scale).coerceIn(0, PERCENT)
    }

    private fun readStateOfHealth(manager: BatteryManager): Int? =
        runCatching { manager.getIntProperty(PROPERTY_STATE_OF_HEALTH) }.getOrNull()?.takeIf { it in 1..PERCENT }

    /** The system's own estimate first; without one, the charge still missing at the current going in. */
    private fun estimateTimeToFull(manager: BatteryManager, level: Int): Long? {
        val system = runCatching { manager.computeChargeTimeRemaining() }.getOrNull()?.takeIf { it > 0 }
        if (system != null) return system
        val charge = readMicro(manager, BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: return null
        val current = readCurrent(manager)?.takeIf { it > 0 } ?: return null
        if (level <= 0) return null
        val missing = charge.toDouble() * (PERCENT - level) / level
        return (MILLIS_PER_HOUR * missing / current).toLong()
    }

    /** The charge left at the current going out. */
    private fun estimateTimeToEmpty(manager: BatteryManager): Long? {
        val charge = readMicro(manager, BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: return null
        val current = readCurrent(manager)?.takeIf { it < 0 } ?: return null
        return (MILLIS_PER_HOUR * charge / -current).toLong()
    }

    /** The average current is steadier; the health HAL fills it where the battery reports only the current one. */
    private fun readCurrent(manager: BatteryManager): Int? =
        readSigned(manager, BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE)
            ?: readSigned(manager, BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)

    private fun readMicro(manager: BatteryManager, property: Int): Int? =
        manager.getIntProperty(property).takeIf { it > 0 }

    /** Integer.MIN_VALUE means the property is not supported, 0 that it was not measured. */
    private fun readSigned(manager: BatteryManager, property: Int): Int? =
        manager.getIntProperty(property).takeIf { it != Int.MIN_VALUE && it != 0 }
}
