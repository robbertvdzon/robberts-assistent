package nl.vdzon.robbertsassistent.activity

import java.time.LocalDate
import org.junit.jupiter.api.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WeightTrendTest {
    private val start = LocalDate.parse("2026-10-01")

    @Test
    fun `een piek telt niet mee in de trend maar blijft als meting staan`() {
        val weights = (0L..20L).associate { start.plusDays(it) to 82.0 + if (it % 2 == 0L) 0.1 else -0.1 } +
            (start.plusDays(10) to 84.5)
        val trend = weightTrend(weights)

        val peak = trend.single { it.date == start.plusDays(10) }
        assertTrue(peak.outlier)
        assertEquals(84.5, peak.weightKg)
        assertTrue(abs(peak.trendKg - 82.0) < 0.15, "trend bij de piek: ${peak.trendKg}")
        assertEquals(1, trend.count { it.outlier })
    }

    @Test
    fun `een gestage daling wordt gevolgd tot aan het eind van de reeks`() {
        val trend = weightTrend((0L..30L).associate { start.plusDays(it) to 85.0 - it * 0.1 })

        assertFalse(trend.any { it.outlier })
        trend.forEach { assertTrue(abs(it.trendKg - it.weightKg) < 0.05, "${it.date}: ${it.trendKg} tegen ${it.weightKg}") }
    }

    @Test
    fun `losse metingen krijgen zichzelf als trend en de volgorde is oplopend`() {
        val trend = weightTrend(mapOf(start.plusDays(200) to 80.0, start to 83.0))

        assertEquals(listOf(start, start.plusDays(200)), trend.map { it.date })
        assertEquals(listOf(83.0, 80.0), trend.map { it.trendKg })
        assertEquals(emptyList(), weightTrend(emptyMap()))
    }

    @Test
    fun `de dienst geeft alleen dagen met een weging binnen de periode`() {
        val repository = InMemoryActivityDayRepository()
        val service = ActivityService(repository)
        val today = LocalDate.parse("2026-12-07")
        service.setWeight(today, 81.0)
        service.setWeight(today.minusDays(29), 82.0)
        service.setWeight(today.minusDays(30), 83.0)
        service.sync(listOf(ActivityDay(date = today.minusDays(1), steps = 5000)), "health-connect")

        assertEquals(listOf(today.minusDays(29), today), service.weights(30, today).map { it.date })
        assertFailsWith<IllegalArgumentException> { service.weights(0, today) }
    }
}
