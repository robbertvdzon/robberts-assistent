package nl.vdzon.robbertsassistent.banking

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.YearMonth

/** Hoe hard een uitgave nodig is. Geen label betekent: nog niet beoordeeld, nooit automatisch luxe. */
enum class BankNeed { NECESSARY, MIDDLE, LUXURY }

/** Een label op een losse boeking gaat voor de aanbieder, en de aanbieder voor de categorie. */
data class BankNeeds(
    val categories: Map<BankCategory, BankNeed> = emptyMap(),
    val vendors: Map<String, BankNeed> = emptyMap(),
    val transactions: Map<String, BankNeed> = emptyMap(),
) {
    fun of(t: BankTransaction): Pair<BankNeed?, String> =
        transactions[t.id]?.let { it to "TRANSACTION" }
            ?: vendors[bankVendorKey(t)]?.let { it to "VENDOR" }
            ?: categories[t.category]?.let { it to "CATEGORY" }
            ?: (null to "")
}
data class BankNeedRequest(val need: BankNeed? = null, val category: BankCategory? = null,
    val vendorKey: String? = null, val transactionId: String? = null)

/** Zelfde aanbieder, ook als de boeking handmatig is ingedeeld; zonder naam telt elke boeking apart. */
fun bankVendorKey(t: BankTransaction): String = bankMerchantIdentity(t.counterparty).let {
    if (it.isBlank()) bankHash("transaction:" + t.id) else bankHash("vendor:$it")
}
/** RULE, USER, AI of AUTO (interne overboeking, inkomsten zonder regel, nog open). */
fun bankSourceKind(t: BankTransaction): String = when (t.classificationSource) {
    "RULE", "LEARNED" -> "RULE"
    "USER" -> "USER"
    "AI" -> "AI"
    else -> "AUTO"
}
fun bankRuleText(r: BankRule): String = listOfNotNull(
    r.merchant.takeIf { it.isNotBlank() }?.let { "Winkel $it" },
    r.contains.takeIf { it.isNotBlank() }?.let { "Tekst bevat “$it”" },
    r.iban.takeIf { it.isNotBlank() }?.let { "Tegenrekening …${normalizeIban(it).takeLast(4)}" },
    r.required.takeIf { it.isNotEmpty() }?.let { "met ${it.joinToString(" en ")}" },
    r.forbidden.takeIf { it.isNotEmpty() }?.let { "zonder ${it.joinToString(" of ")}" },
    when (r.direction) { "DBIT" -> "alleen afschrijvingen"; "CRDT" -> "alleen bijschrijvingen"; else -> null },
).joinToString(" · ").ifBlank { r.label.ifBlank { "Regel" } }

data class BankExploreRow(val transaction: BankTransaction, val merchant: String, val vendorKey: String,
    val canLearn: Boolean, val source: String, val need: BankNeed?, val needSource: String)
data class BankExploreRule(val id: String, val text: String, val label: String, val count: Int, val net: BigDecimal,
    val builtin: Boolean, val learned: Boolean)
data class BankExploreVendor(val key: String, val name: String, val count: Int, val net: BigDecimal,
    /** Eigen label van de aanbieder; null als hij het label van de categorie volgt. */
    val need: BankNeed?, val effectiveNeed: BankNeed?, val overrides: Int, val source: String)
data class BankExploreMonth(val month: String, val net: BigDecimal)
data class BankExploreSuggestion(val vendorKey: String, val merchant: String, val count: Int, val net: BigDecimal, val refs: List<BankReviewRef>)
data class BankExplore(val category: BankCategory, val label: String, val from: String, val to: String,
    val months: List<BankExploreMonth>, val net: BigDecimal, val received: BigDecimal, val perMonth: BigDecimal, val count: Int,
    val sources: Map<String, Int>, val needTotals: Map<String, BigDecimal>, val categoryNeed: BankNeed?,
    val rows: List<BankExploreRow>, val rules: List<BankExploreRule>, val vendors: List<BankExploreVendor>,
    val suggestions: List<BankExploreSuggestion>)

internal fun bankMonths(from: String, to: String): List<String> {
    val first = YearMonth.parse(from)
    val last = YearMonth.parse(to)
    require(first.year in 1900..2200 && !last.isBefore(first) && first.plusMonths(60).isAfter(last))
    return generateSequence(first) { it.plusMonths(1) }.takeWhile { !it.isAfter(last) }.map { it.toString() }.toList()
}
private fun net(rows: List<BankTransaction>): BigDecimal = rows.sumOf { it.amount }.negate()
internal fun bankNeedTotals(rows: List<BankTransaction>, needs: BankNeeds): Map<String, BigDecimal> =
    (BankNeed.entries.map { it.name } + "NONE").associateWith { key ->
        net(rows.filter { (needs.of(it).first?.name ?: "NONE") == key })
    }

/** [all] is al gerubriceerd en beperkt tot de gekozen periode. */
fun bankExplore(category: BankCategory, from: String, to: String, all: List<BankTransaction>,
    rules: List<BankRule>, needs: BankNeeds): BankExplore {
    val months = bankMonths(from, to)
    val rows = all.filter { it.category == category && it.date.take(7) in months }
        .sortedWith(compareByDescending<BankTransaction> { it.date }.thenBy { it.id })
    val byMonth = rows.groupBy { it.date.take(7) }
    val total = net(rows)
    val ruleViews = rules.filter { it.category == category }.map { r ->
        val hits = rows.filter { it.ruleId == r.id }
        BankExploreRule(r.id, bankRuleText(r), r.label, hits.size, net(hits), false, r.learned)
    }.sortedWith(compareByDescending<BankExploreRule> { it.count }.thenBy { it.text }) +
        rows.filter { it.ruleId == BUILTIN_RULE }.takeIf { it.isNotEmpty() }?.let {
            listOf(BankExploreRule(BUILTIN_RULE, "Ingebouwde herkenning van bekende winkels en vaste lasten", "", it.size, net(it), true, false))
        }.orEmpty()
    val groups = rows.groupBy(::bankVendorKey)
    fun name(t: BankTransaction) = bankMerchantLabel(t.counterparty).ifBlank { "Onbekende tegenpartij" }
    val vendors = groups.map { (key, ts) ->
        val kinds = ts.map(::bankSourceKind).distinct()
        BankExploreVendor(key, name(ts.first()), ts.size, net(ts), needs.vendors[key],
            needs.vendors[key] ?: needs.categories[category], ts.count { it.id in needs.transactions },
            if (kinds.size == 1) kinds.single() else "MIXED")
    }.sortedWith(compareByDescending<BankExploreVendor> { it.net }.thenBy { it.name })
    val suggestions = groups.filter { (_, ts) ->
        ts.size >= 3 && ts.none { it.ruleId.isNotBlank() } && ts.all { bankCanLearnMerchant(it.copy(manual = false)) }
    }.map { (key, ts) -> BankExploreSuggestion(key, name(ts.first()), ts.size, net(ts), ts.map { BankReviewRef(it.date.take(7), it.id) }) }
        .sortedByDescending { it.count }.take(8)
    return BankExplore(category, category.label, from, to,
        months.map { BankExploreMonth(it, net(byMonth[it].orEmpty())) }, total,
        rows.filter { it.amount.signum() > 0 }.sumOf { it.amount },
        total.divide(BigDecimal(months.size), 2, RoundingMode.HALF_UP), rows.size,
        listOf("RULE", "USER", "AI", "AUTO").associateWith { kind -> rows.count { bankSourceKind(it) == kind } },
        bankNeedTotals(rows, needs), needs.categories[category],
        rows.map { t ->
            val (need, source) = needs.of(t)
            BankExploreRow(t, name(t), bankVendorKey(t), bankCanLearnMerchant(t.copy(manual = false)), bankSourceKind(t), need, source)
        }, ruleViews, vendors, suggestions)
}
const val BUILTIN_RULE = "builtin"

/** Eigen uitleg bij een categorie: waarom dit bedrag, en wat we ervan vinden. */
data class BankJustification(val note: String = "", val verdict: String = "")
data class BankTip(val id: String, val title: String, val reasoning: String, val monthlySaving: BigDecimal, val status: String = "NEW")
data class BankInsights(val justifications: Map<BankCategory, BankJustification> = emptyMap(),
    val tips: Map<BankCategory, List<BankTip>> = emptyMap(), val stories: Map<BankCategory, BankStory> = emptyMap())
data class BankCompareRow(val category: BankCategory, val label: String, val perMonth: BigDecimal,
    val needs: Map<String, BigDecimal>, val referenceModal: BigDecimal?, val referenceHigh: BigDecimal?,
    val referenceNote: String, val justification: BankJustification, val tips: List<BankTip>,
    /** Netto per maand van de periode, oudste eerst; daaruit volgen laagste, hoogste en typische maand. */
    val monthly: List<BigDecimal> = emptyList(), val min: BigDecimal = BigDecimal.ZERO, val max: BigDecimal = BigDecimal.ZERO,
    val typical: BigDecimal = BigDecimal.ZERO, val budget: BigDecimal? = null)
data class BankCompare(val from: String, val to: String, val months: Int, val rows: List<BankCompareRow>,
    val total: BigDecimal, val referenceSource: String, val adoptedSaving: BigDecimal, val budgetYear: Int? = null)

/** Gemiddelde zonder uitschieters: vanaf vier maanden zonder de hoogste en de laagste maand, anders de middelste. */
internal fun bankTypical(monthly: List<BigDecimal>): BigDecimal = monthly.sorted().let { sorted ->
    when {
        sorted.isEmpty() -> BigDecimal.ZERO
        sorted.size >= 4 -> sorted.subList(1, sorted.size - 1).let { it.fold(BigDecimal.ZERO, BigDecimal::add).divide(BigDecimal(it.size), 2, RoundingMode.HALF_UP) }
        else -> sorted[sorted.size / 2]
    }
}

fun bankCompare(from: String, to: String, all: List<BankTransaction>, needs: BankNeeds, insights: BankInsights,
    budgets: Map<BankCategory, BigDecimal> = emptyMap(), budgetYear: Int? = null): BankCompare {
    val months = bankMonths(from, to)
    val count = BigDecimal(months.size)
    val rows = all.filter { it.date.take(7) in months && it.category !in setOf(BankCategory.INTERNAL, BankCategory.INCOME) }
    val compared = BankCategory.entries.filter { it !in setOf(BankCategory.INTERNAL, BankCategory.INCOME) }.mapNotNull { category ->
        val own = rows.filter { it.category == category }
        if (own.isEmpty() && BankReference.of(category) == null && budgets[category] == null) return@mapNotNull null
        val reference = BankReference.of(category)
        val byMonth = own.groupBy { it.date.take(7) }
        val monthly = months.map { net(byMonth[it].orEmpty()) }
        BankCompareRow(category, category.label, net(own).divide(count, 2, RoundingMode.HALF_UP),
            bankNeedTotals(own, needs).mapValues { it.value.divide(count, 2, RoundingMode.HALF_UP) },
            reference?.modal, reference?.high, reference?.note.orEmpty(),
            insights.justifications[category] ?: BankJustification(), insights.tips[category].orEmpty(),
            monthly, monthly.min(), monthly.max(), bankTypical(monthly), budgets[category])
    }.sortedByDescending { it.perMonth }
    // Pensioen en sparen is geld opzij zetten, geen uitgave: het telt niet mee in het totaal.
    return BankCompare(from, to, months.size, compared, compared.filter { it.category != BankCategory.PENSION }.sumOf { it.perMonth }, BankReference.SOURCE,
        insights.tips.values.flatten().filter { it.status == "ADOPTED" }.sumOf { it.monthlySaving }, budgetYear)
}

/** Wat de AI over één categorie te zien krijgt: aanbieders en bedragen, geen rekeningnummers. */
data class BankTipVendor(val name: String, val count: Int, val perMonth: String, val need: String)
data class BankTipRequest(val category: String, val months: Int, val perMonth: String, val referenceModal: String?,
    val referenceHigh: String?, val needs: Map<String, String>, val vendors: List<BankTipVendor>, val note: String)
data class BankTipDraft(val title: String, val reasoning: String, val monthlySaving: BigDecimal)
