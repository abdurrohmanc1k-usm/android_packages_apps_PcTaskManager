package org.lineageos.pctaskmanager.core

/** The whole machine's counters at one moment, for the desktop widgets: no per process reading. */
private data class MachineCounters(
    val timeMillis: Long,
    val cpu: CpuTimes?,
    val disks: List<DiskCounters>,
    val networks: List<NetCounters>,
)

/** What the desktop widgets show, each measure with its recent history, newest last. */
data class WidgetReadings(
    val cpuPercent: Double,
    val cpuHistory: List<Double>,
    val cpuSpeedMhz: Double,
    val memory: MemoryBar,
    val memoryHistory: List<Double>,
    val diskActivePercent: Double,
    val diskReadBytesPerSecond: Double,
    val diskWriteBytesPerSecond: Double,
    val diskHistory: List<Double>,
    val receiveBytesPerSecond: Double,
    val sendBytesPerSecond: Double,
    val receiveHistory: List<Double>,
    val sendHistory: List<Double>,
)

/**
 * Samples the machine for the desktop widgets. Rates need two samples: the first call only keeps the counters and
 * returns null. A sample older than [staleMillis] (the screen was off, the PC slept) is not compared to: its rates would
 * be an average over minutes, so the next call starts over.
 */
class WidgetMonitor(
    private val source: ProcSource,
    private val historySize: Int = HISTORY_SIZE,
    private val staleMillis: Long = STALE_MILLIS,
) {
    private var previous: MachineCounters? = null
    private val cpuTrail = Trail(historySize)
    private val memoryTrail = Trail(historySize)
    private val diskTrail = Trail(historySize)
    private val receiveTrail = Trail(historySize)
    private val sendTrail = Trail(historySize)

    fun sample(nowMillis: Long): WidgetReadings? {
        val now = readCounters(nowMillis)
        val before = previous?.takeIf { nowMillis - it.timeMillis in 1L..staleMillis }
        previous = now
        return before?.let { buildReadings(it, now) }
    }

    private fun readCounters(nowMillis: Long) = MachineCounters(
        nowMillis,
        CpuTimes.parse(source.read("/proc/stat").orEmpty()),
        DiskStats.parse(source.read("/proc/diskstats").orEmpty()),
        NetDev.parse(source.read("/proc/net/dev").orEmpty()),
    )

    private fun buildReadings(before: MachineCounters, now: MachineCounters): WidgetReadings {
        val seconds = (now.timeMillis - before.timeMillis) / MILLIS_PER_SECOND
        val cpu = cpuPercentOf(before.cpu, now.cpu)
        val memory = MemInfo.parse(source.read("/proc/meminfo").orEmpty()).memory()
        val diskActive = now.disks.maxOfOrNull { diskActiveOf(before.disks, it, seconds) } ?: 0.0
        val receive = now.networks.sumOf { rateOf(before.networks.findNamed(it.name)?.rxBytes, it.rxBytes, seconds) }
        val send = now.networks.sumOf { rateOf(before.networks.findNamed(it.name)?.txBytes, it.txBytes, seconds) }
        return WidgetReadings(
            cpuPercent = cpu,
            cpuHistory = cpuTrail.add(cpu),
            cpuSpeedMhz = readSpeed(),
            memory = memory,
            memoryHistory = memoryTrail.add(PERCENT * memory.usedFraction),
            diskActivePercent = diskActive,
            diskReadBytesPerSecond = now.disks.sumOf { rateOf(before.disks.findDisk(it.name)?.readBytes, it.readBytes, seconds) },
            diskWriteBytesPerSecond = now.disks.sumOf { rateOf(before.disks.findDisk(it.name)?.writeBytes, it.writeBytes, seconds) },
            diskHistory = diskTrail.add(diskActive),
            receiveBytesPerSecond = receive,
            sendBytesPerSecond = send,
            receiveHistory = receiveTrail.add(receive),
            sendHistory = sendTrail.add(send),
        )
    }

    private fun cpuPercentOf(before: CpuTimes?, now: CpuTimes?): Double {
        if (before == null || now == null) return 0.0
        return CpuUsage.between(before, now).totalPercent.coerceIn(0.0, PERCENT)
    }

    /** The busiest disk's share of time with requests in flight: busy milliseconds per second, as a percentage. */
    private fun diskActiveOf(before: List<DiskCounters>, now: DiskCounters, seconds: Double): Double =
        (rateOf(before.findDisk(now.name)?.busyMillis, now.busyMillis, seconds) / BUSY_MILLIS_PER_PERCENT).coerceIn(0.0, PERCENT)

    private fun readSpeed(): Double {
        val speeds = CpuSpeeds.parse(source.read("/proc/cpuinfo").orEmpty())
        return speeds.takeIf { it.isNotEmpty() }?.average() ?: 0.0
    }

    private fun rateOf(before: Long?, now: Long, seconds: Double): Double {
        if (before == null || seconds <= 0) return 0.0
        return (now - before).coerceAtLeast(0) / seconds
    }

    private fun List<DiskCounters>.findDisk(name: String) = firstOrNull { it.name == name }

    private fun List<NetCounters>.findNamed(name: String) = firstOrNull { it.name == name }

    private companion object {
        /** 24 bars a widget draws: twelve minutes at one sample every thirty seconds. */
        const val HISTORY_SIZE = 24
        const val STALE_MILLIS = 3 * 60 * 1000L
        const val MILLIS_PER_SECOND = 1000.0
        const val BUSY_MILLIS_PER_PERCENT = 10.0
        const val PERCENT = 100.0
    }
}
