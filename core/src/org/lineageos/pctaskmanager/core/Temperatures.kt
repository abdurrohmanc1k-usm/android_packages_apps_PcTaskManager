package org.lineageos.pctaskmanager.core

/** What a temperature sensor measures, in the order the widget lists them. BATTERY comes from the battery service, not hwmon. */
enum class SensorKind { CPU, GPU, DISK, BOARD, WIFI, BATTERY }

data class TemperatureReading(val kind: SensorKind, val celsius: Double)

/**
 * The PC's temperatures from hwmon (/sys/class/hwmon/hwmonN): each driver's `name` tells what it measures, and its first
 * input is the summary sensor (coretemp's package, k10temp's Tctl, amdgpu's edge, an NVMe drive's composite). With two of
 * a kind (two drives), the hotter one is kept.
 */
class HwmonReader(private val source: ProcSource) {
    // Driver name prefixes: pch_cannonlake, iwlwifi_1, mt7921_phy0 and the like carry a suffix.
    private val kindByDriver = listOf(
        "coretemp" to SensorKind.CPU,
        "k10temp" to SensorKind.CPU,
        "zenpower" to SensorKind.CPU,
        "cpu_thermal" to SensorKind.CPU,
        "amdgpu" to SensorKind.GPU,
        "radeon" to SensorKind.GPU,
        "nouveau" to SensorKind.GPU,
        "i915" to SensorKind.GPU,
        "xe" to SensorKind.GPU,
        "nvme" to SensorKind.DISK,
        "drivetemp" to SensorKind.DISK,
        "acpitz" to SensorKind.BOARD,
        "pch_" to SensorKind.BOARD,
        "thinkpad" to SensorKind.BOARD,
        "dell_smm" to SensorKind.BOARD,
        "asus" to SensorKind.BOARD,
        "iwlwifi" to SensorKind.WIFI,
        "mt79" to SensorKind.WIFI,
        "ath1" to SensorKind.WIFI,
    )

    fun read(): List<TemperatureReading> = (0 until MAX_HWMONS)
        .mapNotNull(::readHwmon)
        .groupBy { it.kind }
        .mapNotNull { (_, readings) -> readings.maxByOrNull { it.celsius } }
        .sortedBy { it.kind.ordinal }

    private fun readHwmon(index: Int): TemperatureReading? {
        val dir = "/sys/class/hwmon/hwmon$index"
        val name = source.read("$dir/name")?.trim() ?: return null
        val kind = kindByDriver.firstOrNull { (prefix, _) -> name.startsWith(prefix) }?.second ?: return null
        val celsius = (1..MAX_INPUTS).firstNotNullOfOrNull { readCelsius("$dir/temp${it}_input") } ?: return null
        return TemperatureReading(kind, celsius)
    }

    /** Millidegrees; 0 and values out of a PC's range are sensors that are not wired. */
    private fun readCelsius(path: String): Double? = source.read(path)?.trim()?.toDoubleOrNull()
        ?.div(MILLIDEGREES)
        ?.takeIf { it > MIN_CELSIUS && it < MAX_CELSIUS }

    private companion object {
        const val MAX_HWMONS = 32
        const val MAX_INPUTS = 16
        const val MILLIDEGREES = 1000.0
        const val MIN_CELSIUS = 0.0
        const val MAX_CELSIUS = 150.0
    }
}
