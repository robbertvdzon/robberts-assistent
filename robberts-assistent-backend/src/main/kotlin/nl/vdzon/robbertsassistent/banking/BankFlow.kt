package nl.vdzon.robbertsassistent.banking

import org.springframework.http.HttpStatus
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.UUID

/**
 * Waar het geld van één categorie heen gaat. De bedragen en de indeling in vast, terugkerend,
 * periodiek en los worden uit de boekingen berekend; de AI schrijft er alleen tekst en tips bij.
 */
data class BankFlowItem(val vendorKey: String, val name: String,
    /** MONTHLY: vast bedrag per maand. REGULAR: elke maand, wisselend. PERIODIC: om de zoveel maanden. LOOSE: zonder patroon. */
    val kind: String, val perMonth: BigDecimal, val amount: BigDecimal, val everyMonths: Int, val count: Int,
    val total: BigDecimal, val last: String, val nextMonth: String? = null)
data class BankFlowMonth(val month: String, val fixed: BigDecimal, val regular: BigDecimal, val periodic: BigDecimal,
    val loose: BigDecimal, val total: BigDecimal, val periodicNames: List<String>)
data class BankStory(val summary: String = "", val generatedAt: Instant? = null)
data class BankFlow(val category: BankCategory, val label: String, val from: String, val to: String, val months: Int,
    val perMonth: BigDecimal, val monthly: List<BankFlowItem>, val monthlyTotal: BigDecimal,
    val regular: List<BankFlowItem>, val regularTotal: BigDecimal,
    val periodic: List<BankFlowItem>, val periodicPerMonth: BigDecimal,
    val loose: List<BankFlowItem>, val looseCount: Int, val looseTotal: BigDecimal, val loosePerMonth: BigDecimal,
    val looseTypical: BigDecimal, val forecast: List<BankFlowMonth>, val forecastPerMonth: BigDecimal,
    val referenceModal: BigDecimal? = null, val referenceHigh: BigDecimal? = null, val referenceNote: String = "",
    val budget: BigDecimal? = null, val budgetYear: Int? = null,
    val story: BankStory = BankStory(), val tips: List<BankTip> = emptyList())

private fun index(month: String) = YearMonth.parse(month).let { it.year * 12 + it.monthValue - 1 }
private fun monthOf(index: Int) = YearMonth.of(index / 12, index % 12 + 1).toString()
private fun cents(value: BigDecimal) = value.setScale(2, RoundingMode.HALF_UP)
private fun mean(values: List<BigDecimal>) = if (values.isEmpty()) BigDecimal.ZERO.setScale(2) else
    values.fold(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal(values.size), 2, RoundingMode.HALF_UP)

/** Om de hoeveel maanden deze aanbieder terugkomt, of 0 als er geen ritme in zit. */
internal fun bankCycle(present: List<Int>): Int {
    val gaps = present.zipWithNext { a, b -> b - a }
    val recent = gaps.takeLast(3)
    return when {
        gaps.size >= 2 && gaps.takeLast(6).all { it == 1 } -> 1
        gaps.size >= 3 && recent.all { it == 2 } -> 2
        gaps.size >= 2 && recent.all { it in 2..4 } && recent.sum() * 2 >= recent.size * 5 -> 3
        gaps.size >= 2 && gaps.takeLast(2).all { it in 5..7 } -> 6
        gaps.isNotEmpty() && gaps.last() in 11..13 -> 12
        else -> 0
    }
}

/**
 * [rows] zijn de boekingen van één categorie, liefst over ruim twee jaar zodat jaarbetalingen opvallen.
 * Gerekend wordt over de twaalf afgesloten maanden vóór [today]; de prognose begint bij de lopende maand.
 */
fun bankFlow(category: BankCategory, rows: List<BankTransaction>, today: LocalDate, forecastMonths: Int = 6): BankFlow {
    val current = index(YearMonth.from(today).toString())
    val last = current - 1
    val window = (last - 11..last).toList()
    val history = rows.filter { index(it.date.take(7)) <= last }
    fun name(t: BankTransaction) = bankMerchantLabel(t.counterparty).ifBlank { "Onbekende tegenpartij" }

    val items = history.groupBy(::bankVendorKey).mapNotNull { (key, ts) ->
        val sums = ts.groupBy { index(it.date.take(7)) }.mapValues { (_, v) -> v.sumOf { it.amount }.negate() }
        val present = sums.keys.sorted()
        val inWindow = ts.filter { index(it.date.take(7)) in window }
        val total = inWindow.sumOf { it.amount }.negate()
        val cycle = bankCycle(present)
        val active = cycle > 0 && present.last() + cycle >= last
        val recent = present.takeLast(6).map { sums.getValue(it) }
        val median = recent.sorted().let { it[it.size / 2] }
        val stable = median.signum() > 0 && recent.max().subtract(recent.min()) <= median.multiply(BigDecimal("0.35")) &&
            ts.count { index(it.date.take(7)) in present.takeLast(6) } <= recent.size * 2
        val average = mean(window.map { sums[it] ?: BigDecimal.ZERO })
        val latest = sums.getValue(present.last())
        fun item(kind: String, perMonth: BigDecimal, amount: BigDecimal = latest, every: Int = 0, next: String? = null) =
            BankFlowItem(key, name(ts.maxBy { it.date }), kind, cents(perMonth), cents(amount), every, inWindow.size, cents(total),
                ts.maxOf { it.date }, next)
        when {
            active && cycle == 1 && stable -> item("MONTHLY", latest, every = 1)
            active && cycle == 1 || present.last() >= last - 1 && window.count { it in sums } >= 9 -> item("REGULAR", average, average)
            active && latest.signum() > 0 -> item("PERIODIC", latest.divide(BigDecimal(cycle), 2, RoundingMode.HALF_UP), every = cycle,
                next = monthOf(generateSequence(present.last() + cycle) { it + cycle }.first { it >= current }))
            inWindow.isNotEmpty() -> item("LOOSE", total.divide(BigDecimal(12), 2, RoundingMode.HALF_UP), total)
            else -> null
        }
    }
    fun of(kind: String) = items.filter { it.kind == kind }.sortedWith(compareByDescending<BankFlowItem> { it.perMonth }.thenBy { it.name })
    val loose = of("LOOSE").sortedWith(compareByDescending<BankFlowItem> { it.total }.thenBy { it.name })
    val looseKeys = loose.map { it.vendorKey }.toSet()
    val looseRows = history.filter { index(it.date.take(7)) in window && bankVendorKey(it) in looseKeys }
    val looseMonthly = window.map { m -> looseRows.filter { index(it.date.take(7)) == m }.sumOf { it.amount }.negate() }
    val looseTypical = bankTypical(looseMonthly).max(BigDecimal.ZERO)
    val monthlyTotal = of("MONTHLY").sumOf { it.perMonth }
    val regularTotal = of("REGULAR").sumOf { it.perMonth }
    val periodic = of("PERIODIC")
    val forecast = (current until current + forecastMonths).map { m ->
        val due = periodic.filter { p -> p.nextMonth != null && index(p.nextMonth).let { m >= it && (m - it) % p.everyMonths == 0 } }
        val sum = due.sumOf { it.amount }
        BankFlowMonth(monthOf(m), cents(monthlyTotal), cents(regularTotal), cents(sum), cents(looseTypical),
            cents(monthlyTotal + regularTotal + sum + looseTypical), due.map { it.name })
    }
    val reference = BankReference.of(category)
    val windowTotal = history.filter { index(it.date.take(7)) in window }.sumOf { it.amount }.negate()
    return BankFlow(category, category.label, monthOf(window.first()), monthOf(last), 12,
        windowTotal.divide(BigDecimal(12), 2, RoundingMode.HALF_UP), of("MONTHLY"), cents(monthlyTotal), of("REGULAR"), cents(regularTotal),
        periodic, cents(periodic.sumOf { it.perMonth }), loose.take(25), looseRows.size, cents(looseRows.sumOf { it.amount }.negate()),
        mean(looseMonthly), cents(looseTypical), forecast, mean(forecast.map { it.total }),
        reference?.modal, reference?.high, reference?.note.orEmpty())
}

/** Wat de AI ziet: namen van aanbieders en bedragen, geen rekeningnummers of losse omschrijvingen. */
data class BankStoryLine(val name: String, val perMonth: String, val amount: String, val everyMonths: Int, val count: Int, val need: String)
data class BankStoryRequest(val category: String, val perMonth: String, val fixedMonthly: List<BankStoryLine>, val regular: List<BankStoryLine>,
    val periodic: List<BankStoryLine>, val loose: List<BankStoryLine>, val looseCount: Int, val loosePerMonth: String,
    val forecastPerMonth: String, val referenceModal: String?, val referenceHigh: String?, val budget: String?, val note: String)
data class BankStoryDraft(val summary: String = "", val tips: List<BankTipDraft> = emptyList())

@Component
class BankFlowService(private val settings: BankSettings, private val bank: BankService, private val ai: BankAiPort) {
    private val logger = org.slf4j.LoggerFactory.getLogger(javaClass)
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val skipped = setOf(BankCategory.INTERNAL, BankCategory.INCOME, BankCategory.REVIEW)

    fun flow(owner: String, category: BankCategory, today: LocalDate = LocalDate.now(zone)): BankFlow {
        require(category !in skipped)
        val month = YearMonth.from(today)
        val rows = bank.explore(owner, category, month.minusMonths(30).toString(), month.toString()).rows.map { it.transaction }
        val plan = listOf(today.year + 1, today.year).map { bank.planning(owner, it) }.firstOrNull { it.budgets.isNotEmpty() }
        val insights = bank.insights(owner)
        return bankFlow(category, rows, today).copy(budget = plan?.budgets?.get(category), budgetYear = plan?.year,
            story = insights.stories[category] ?: BankStory(), tips = insights.tips[category].orEmpty())
    }

    /** Laat de AI de samenvatting en de tips van één categorie opnieuw schrijven. */
    fun refresh(owner: String, category: BankCategory, today: LocalDate = LocalDate.now(zone)): BankFlow {
        val flow = flow(owner, category, today)
        val needs = bank.needs(owner)
        fun euro(value: BigDecimal) = value.setScale(0, RoundingMode.HALF_UP).toPlainString()
        fun lines(items: List<BankFlowItem>) = items.take(15).map {
            BankStoryLine(bankAiText(it.name).take(60), euro(it.perMonth), euro(it.amount), it.everyMonths, it.count,
                (needs.vendors[it.vendorKey] ?: needs.categories[category])?.name ?: "NONE")
        }
        val draft = ai.story(BankStoryRequest(category.label, euro(flow.perMonth), lines(flow.monthly), lines(flow.regular),
            lines(flow.periodic), lines(flow.loose), flow.looseCount, euro(flow.loosePerMonth), euro(flow.forecastPerMonth),
            flow.referenceModal?.let(::euro), flow.referenceHigh?.let(::euro), flow.budget?.let(::euro),
            bank.insights(owner).justifications[category]?.note.orEmpty().take(500)))
        if (draft.summary.isBlank()) throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "De AI gaf geen overzicht terug. Probeer het later opnieuw.")
        // Tips die al zijn meegenomen of afgewezen blijven staan; alleen onbesliste worden vervangen.
        val kept = bank.insights(owner).tips[category].orEmpty().filter { it.status != "NEW" }
        val fresh = draft.tips.filter { it.title.isNotBlank() }.take(5).map {
            BankTip(UUID.randomUUID().toString(), it.title.trim().take(160), it.reasoning.trim().take(600),
                it.monthlySaving.max(BigDecimal.ZERO).min(flow.perMonth.max(BigDecimal.ZERO)).setScale(0, RoundingMode.HALF_UP))
        }
        bank.saveTips(owner, category, kept + fresh)
        bank.saveStory(owner, category, BankStory(draft.summary.trim().take(2000), Instant.now()))
        return flow(owner, category, today)
    }

    /** Elke maandagochtend, na de nachtelijke banksync: alle categorieën waar het afgelopen jaar geld naartoe ging. */
    @Scheduled(cron = "0 30 5 * * MON", zone = "Europe/Amsterdam")
    fun weekly() {
        if (!settings.configured) return
        val done = BankCategory.entries.filter { it !in skipped }.count { category ->
            runCatching {
                val flow = flow(settings.owner, category)
                if (flow.perMonth.signum() > 0 || flow.periodic.isNotEmpty()) refresh(settings.owner, category).let { true } else false
            }.onFailure { logger.warn("Weekoverzicht bankzaken niet bijgewerkt voor {}: {}", category, it.javaClass.simpleName) }.getOrDefault(false)
        }
        logger.info("Weekoverzicht bankzaken bijgewerkt voor {} categorieën", done)
    }
}
