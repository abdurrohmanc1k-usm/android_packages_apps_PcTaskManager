package org.lineageos.pctaskmanager.widget

import android.widget.RemoteViews
import kotlin.math.roundToInt
import org.lineageos.pctaskmanager.R

/**
 * The widgets' graphs: a row of thin progress bars, one per reading, oldest on the left. Bars instead of a drawn
 * picture keep the update small, take the layout's colors (light or dark at once) and stretch with the widget.
 */
internal object Bars {
    private const val SCALE = 1000

    val RECEIVE_IDS = intArrayOf(
        R.id.bar_00,
        R.id.bar_01,
        R.id.bar_02,
        R.id.bar_03,
        R.id.bar_04,
        R.id.bar_05,
        R.id.bar_06,
        R.id.bar_07,
        R.id.bar_08,
        R.id.bar_09,
        R.id.bar_10,
        R.id.bar_11,
        R.id.bar_12,
        R.id.bar_13,
        R.id.bar_14,
        R.id.bar_15,
        R.id.bar_16,
        R.id.bar_17,
        R.id.bar_18,
        R.id.bar_19,
        R.id.bar_20,
        R.id.bar_21,
        R.id.bar_22,
        R.id.bar_23,
    )

    /** The network widget's send graph, under the receive one. */
    val SEND_IDS = intArrayOf(
        R.id.send_bar_00,
        R.id.send_bar_01,
        R.id.send_bar_02,
        R.id.send_bar_03,
        R.id.send_bar_04,
        R.id.send_bar_05,
        R.id.send_bar_06,
        R.id.send_bar_07,
        R.id.send_bar_08,
        R.id.send_bar_09,
        R.id.send_bar_10,
        R.id.send_bar_11,
        R.id.send_bar_12,
        R.id.send_bar_13,
        R.id.send_bar_14,
        R.id.send_bar_15,
        R.id.send_bar_16,
        R.id.send_bar_17,
        R.id.send_bar_18,
        R.id.send_bar_19,
        R.id.send_bar_20,
        R.id.send_bar_21,
        R.id.send_bar_22,
        R.id.send_bar_23,
    )

    /** The CPU, memory and disk graphs use the same bars as the network's receive graph. */
    val IDS = RECEIVE_IDS

    fun fill(views: RemoteViews, ids: IntArray, history: List<Double>, maxValue: Double) {
        val visible = history.takeLast(ids.size)
        val emptySlots = ids.size - visible.size
        ids.forEachIndexed { index, id ->
            val value = visible.getOrNull(index - emptySlots) ?: 0.0
            views.setProgressBar(id, SCALE, scale(value, maxValue), false)
        }
    }

    private fun scale(value: Double, maxValue: Double): Int {
        if (maxValue <= 0.0) return 0
        return (SCALE * value / maxValue).roundToInt().coerceIn(0, SCALE)
    }
}
