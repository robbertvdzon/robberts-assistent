package nl.vdzon.robbertsassistent.banking

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

data class BankMailCategory(val category: BankCategory, val label: String, val spent: BigDecimal, val budget: BigDecimal?)
/** Een maandmail die klaarstaat. Versturen bestaat nog niet: status blijft OUTBOX. */
data class BankMail(val id: String, val month: String, val createdAt: String, val subject: String, val recipients: List<String>,
    val spent: BigDecimal, val budget: BigDecimal?, val needs: Map<String, BigDecimal>, val categories: List<BankMailCategory>,
    val highlights: List<String>, val outlook: String, val reviewCount: Int, val text: String, val status: String = "OUTBOX")
data class BankOutbox(val mails: List<BankMail> = emptyList(), val recipients: List<String> = listOf("Robbert", "Karen"))

private val monthNames = listOf("januari", "februari", "maart", "april", "mei", "juni", "juli", "augustus", "september", "oktober", "november", "december")
fun bankMonthName(month: String): String = YearMonth.parse(month).let { "${monthNames[it.monthValue - 1]} ${it.year}" }
fun bankEuro(value: BigDecimal): String = (if (value.signum() < 0) "-" else "") + "€ " +
    DecimalFormat("#,##0", DecimalFormatSymbols(Locale.forLanguageTag("nl-NL"))).format(value.abs().setScale(0, RoundingMode.HALF_UP))

/** Geen uitgave: geld dat tussen eigen rekeningen beweegt, binnenkomt of opzij wordt gezet. */
private val notSpending = setOf(BankCategory.INTERNAL, BankCategory.INCOME, BankCategory.PENSION)

fun bankMail(id: String, report: BankMonth, budgets: Map<BankCategory, BigDecimal>, needs: BankNeeds,
    forecast: BankForecast?, recipients: List<String>, now: Instant): BankMail {
    val rows = report.transactions.filter { it.category !in notSpending }
    val categories = rows.groupBy { it.category }.map { (category, ts) ->
        BankMailCategory(category, category.label, ts.sumOf { it.amount }.negate(), budgets[category]) }.sortedByDescending { it.spent }
    val spent = categories.sumOf { it.spent }
    val budget = budgets.filterKeys { it !in notSpending }.values.takeIf { it.isNotEmpty() }?.fold(BigDecimal.ZERO, BigDecimal::add)
    val highlights = buildList {
        rows.filter { it.amount.signum() < 0 }.minByOrNull { it.amount }?.let {
            add("Grootste uitgave: ${bankMerchantLabel(it.counterparty).ifBlank { "onbekende tegenpartij" }}, ${bankEuro(it.amount.negate())} (${it.category.label}).") }
        val compared = categories.filter { it.budget != null }
        compared.maxByOrNull { it.spent - it.budget!! }?.takeIf { it.spent > it.budget!! }?.let {
            add("${it.label} zat ${bankEuro(it.spent - it.budget!!)} boven het budget van ${bankEuro(it.budget)}.") }
        compared.minByOrNull { it.spent - it.budget!! }?.takeIf { it.spent < it.budget!! }?.let {
            add("${it.label} bleef ${bankEuro(it.budget!! - it.spent)} onder het budget.") }
    }
    val outlook = when {
        forecast == null || forecast.totalForecast.isEmpty() -> ""
        forecast.shortfallDate != null -> "Rond ${forecast.shortfallDate} zakt het totaal op alle rekeningen onder ${bankEuro(forecast.buffer)}. " +
            "Het laagste punt is ${bankEuro(forecast.lowest!!.balance)} op ${forecast.lowest.date}; er is ${bankEuro(forecast.needed)} extra nodig."
        else -> "De komende ${forecast.days} dagen blijft het totaal op alle rekeningen boven ${bankEuro(forecast.buffer)}."
    }
    val difference = budget?.let { spent - it }
    val name = bankMonthName(report.month)
    val subject = "Uitgaven $name: ${bankEuro(spent)}" + when {
        difference == null -> ""
        difference.signum() > 0 -> ", ${bankEuro(difference)} boven budget"
        else -> ", ${bankEuro(difference.negate())} onder budget"
    }
    val split = bankNeedTotals(rows, needs)
    val review = report.transactions.count { it.category == BankCategory.REVIEW }
    val text = buildString {
        appendLine("Uitgaven $name").appendLine("Alle rekeningen samen, zonder onderlinge overboekingen, inkomsten en sparen.").appendLine()
        appendLine("Uitgegeven: ${bankEuro(spent)}")
        if (budget != null) appendLine("Budget: ${bankEuro(budget)}  Verschil: ${bankEuro(difference!!)}")
        appendLine("Noodzakelijk ${bankEuro(split.getValue("NECESSARY"))} · tussenin ${bankEuro(split.getValue("MIDDLE"))} · " +
            "luxe ${bankEuro(split.getValue("LUXURY"))} · nog zonder label ${bankEuro(split.getValue("NONE"))}").appendLine()
        categories.forEach { appendLine("${it.label}: ${bankEuro(it.spent)}" + (it.budget?.let { b -> " (budget ${bankEuro(b)})" } ?: "")) }
        if (highlights.isNotEmpty()) { appendLine().appendLine("Viel op"); highlights.forEach { appendLine("- $it") } }
        if (outlook.isNotBlank()) appendLine().appendLine("Vooruitblik: $outlook")
        if (review > 0) appendLine().appendLine("$review boekingen zijn nog niet ingedeeld.")
    }.trim()
    return BankMail(id, report.month, now.toString(), subject, recipients, spent, budget, split, categories, highlights, outlook, review, text)
}

@Component
class BankMailService(private val settings: BankSettings, private val bank: BankService, private val store: BankStore,
    private val forecasts: BankForecastService? = null) {
    private val logger = org.slf4j.LoggerFactory.getLogger(javaClass)
    fun outbox(owner: String): BankOutbox {
        bank.requireOwner(owner)
        return store.read(owner, "outbox", BankOutbox::class.java) ?: BankOutbox()
    }
    /** Maakt de mail over [month] en zet hem in de outbox; een eerdere mail over die maand wordt vervangen. */
    fun generate(owner: String, month: String): BankMail {
        val report = bank.month(owner, month)
        val forecast = runCatching { forecasts?.forecast(owner, 90) }.getOrNull()
        val current = outbox(owner)
        val mail = bankMail(java.util.UUID.randomUUID().toString(), report, bank.planning(owner, YearMonth.parse(month).year).budgets,
            bank.needs(owner), forecast, current.recipients, Instant.now())
        store.exclusive(owner) {
            val latest = store.read(owner, "outbox", BankOutbox::class.java) ?: BankOutbox()
            store.write(owner, "outbox", latest.copy(mails = (listOf(mail) + latest.mails.filter { it.month != month }).take(36)))
        }
        return mail
    }
    /** De tweede van de maand: dan zijn ook de laatste pinbetalingen van de vorige maand binnen. */
    @Scheduled(cron = "0 0 7 2 * *", zone = "Europe/Amsterdam")
    fun monthly() {
        if (!settings.configured) return
        val month = YearMonth.now(ZoneId.of("Europe/Amsterdam")).minusMonths(1).toString()
        runCatching { if (outbox(settings.owner).mails.none { it.month == month }) generate(settings.owner, month) }
            .onSuccess { logger.info("Maandmail bankzaken klaargezet in de outbox") }
            .onFailure { logger.warn("Maandmail bankzaken niet klaargezet: {}", it.javaClass.simpleName) }
    }
}
