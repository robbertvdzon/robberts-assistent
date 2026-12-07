package nl.vdzon.robbertsassistent.activity

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Eén weging met de trend op die dag. [outlier] is een piek of dal: die meting staat wel in de
 * lijst en de grafiek, maar telt niet mee in de trend.
 */
data class WeightTrendPoint(val date: LocalDate, val weightKg: Double, val trendKg: Double, val outlier: Boolean)

private const val NEIGHBOUR_DAYS = 7L
private const val MIN_DEVIATION_KG = 0.6
private const val SMOOTHING_DAYS = 6.0
private const val REACH_DAYS = 21L

private fun median(values: List<Double>): Double = values.sorted().let {
    if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2
}

/**
 * De trend door de wegingen, zonder de pieken. Eerst vallen metingen af die duidelijk afwijken van
 * de wegingen in de week ervoor en erna (een zware avond, een andere weegschaal); daarna volgt per
 * dag een rechte lijn door de omliggende weken, waarin dichtbije dagen het zwaarst wegen. Daardoor
 * loopt de trend ook aan het begin en het eind van de reeks mee met de richting.
 */
fun weightTrend(weights: Map<LocalDate, Double>): List<WeightTrendPoint> {
    val points = weights.toSortedMap().toList()
    fun days(a: LocalDate, b: LocalDate) = ChronoUnit.DAYS.between(a, b)
    val outliers = points.map { (date, kg) ->
        val near = points.filter { abs(days(date, it.first)) <= NEIGHBOUR_DAYS }.map { it.second }
        if (near.size < 4) return@map false
        val middle = median(near)
        val spread = median(near.map { abs(it - middle) }) * 1.4826
        abs(kg - middle) > max(MIN_DEVIATION_KG, 2.5 * spread)
    }
    val kept = points.filterIndexed { i, _ -> !outliers[i] }
    return points.mapIndexed { i, (date, kg) ->
        val near = kept.filter { abs(days(date, it.first)) <= REACH_DAYS }
        var sw = 0.0; var sx = 0.0; var sy = 0.0; var sxx = 0.0; var sxy = 0.0
        for ((d, value) in near) {
            val x = days(date, d).toDouble()
            val w = exp(-x * x / (2 * SMOOTHING_DAYS * SMOOTHING_DAYS))
            sw += w; sx += w * x; sy += w * value; sxx += w * x * x; sxy += w * x * value
        }
        val spreadX = sw * sxx - sx * sx
        val trend = when {
            near.isEmpty() -> kg
            // Te weinig spreiding in de tijd voor een richting: dan het gewogen gemiddelde.
            near.size < 3 || spreadX < 1e-6 * sw * sw -> sy / sw
            else -> (sy - (sw * sxy - sx * sy) / spreadX * sx) / sw
        }
        WeightTrendPoint(date, kg, (trend * 100).roundToInt() / 100.0, outliers[i])
    }
}
