package nl.vdzon.robbertsassistent.banking

import nl.vdzon.robbertsassistent.facturatie.FacturatieClient
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

/** [disabled] bevat sleutels van uitgezette bronnen, vaste boekingen en afroomregels. */
data class BankForecastSettings(val buffer: BigDecimal = BigDecimal("2000"), val disabled: Set<String> = emptySet(),
    val invoiceAccounts: Map<String, String> = emptyMap(), val planAccountId: String = "")
data class BankForecastPoint(val date: String, val balance: BigDecimal)
data class BankForecastEvent(val date: String, val accountId: String, val title: String, val source: String, val amount: BigDecimal)
/** kind: DAILY, WEEKDAYS of MONTHLY. */
data class BankForecastRecurring(val key: String, val accountId: String, val title: String, val kind: String,
    val amount: BigDecimal, val day: Int?, val enabled: Boolean, val internal: Boolean)
/** Bankregel: wat boven [threshold] staat gaat aan het eind van de dag naar een andere eigen rekening. */
data class BankForecastSweep(val key: String, val accountId: String, val threshold: BigDecimal, val targetIban: String,
    val targetAccountId: String?, val seen: Int, val enabled: Boolean)
data class BankForecastAccount(val id: String, val name: String, val iban: String, val balance: BigDecimal?,
    val history: List<BankForecastPoint>, val forecast: List<BankForecastPoint>, val lowest: BankForecastPoint?,
    val variablePerDay: BigDecimal)
data class BankForecastInvoice(val owner: String, val company: String, val number: String, val customer: String,
    val dueDate: String, val amount: BigDecimal, val accountId: String?)
data class BankForecastInvoiceOwner(val owner: String, val company: String, val accountId: String?, val detected: Boolean, val open: Int)
data class BankForecast(val today: String, val days: Int, val buffer: BigDecimal, val accounts: List<BankForecastAccount>,
    val totalHistory: List<BankForecastPoint>, val totalForecast: List<BankForecastPoint>, val events: List<BankForecastEvent>,
    val recurring: List<BankForecastRecurring>, val sweeps: List<BankForecastSweep>, val invoices: List<BankForecastInvoice>,
    val invoiceOwners: List<BankForecastInvoiceOwner>, val shortfallDate: String?, val lowest: BankForecastPoint?,
    val needed: BigDecimal, val warnings: List<String>, val settings: BankForecastSettings)
data class BankForecastInput(val today: LocalDate, val days: Int, val accounts: List<BankAccount>,
    val balances: Map<String, BigDecimal>, val transactions: List<BankTransaction>, val plans: List<BankPlanning>,
    val invoices: List<BankForecastInvoice>, val invoiceOwners: List<BankForecastInvoiceOwner>, val settings: BankForecastSettings)

private const val HISTORY_DAYS = 120L
private fun median(values: List<BigDecimal>): BigDecimal = values.sorted()[values.size / 2]
private fun <T> mode(values: List<T>): Pair<T, Int> = values.groupingBy { it }.eachCount().maxBy { it.value }.toPair()

/**
 * Verwachting per rekening: vaste boekingen die uit de historie blijken, gemiddelde losse uitgaven,
 * geplande posten, openstaande facturen en de afroomregels van de bank. Niets hiervan is zeker.
 */
fun bankForecast(input: BankForecastInput): BankForecast {
    val today = input.today
    val settings = input.settings
    fun on(key: String) = key !in settings.disabled
    val active = input.accounts.filter { it.id in input.balances }
    val byAccount = input.transactions.groupBy { it.accountId }
    val warnings = mutableListOf<String>()
    input.accounts.filter { it.id !in input.balances }.forEach { warnings += "Van ${it.name} is geen saldo bekend; deze rekening telt niet mee." }

    // Saldo aan het eind van elke dag, teruggerekend vanaf het huidige saldo.
    val endOfDay = active.associate { account ->
        val perDay = byAccount[account.id].orEmpty().groupBy { it.date }.mapValues { (_, ts) -> ts.sumOf { it.amount } }
        var balance = input.balances.getValue(account.id)
        val values = linkedMapOf<LocalDate, BigDecimal>()
        var day = today
        repeat(HISTORY_DAYS.toInt() + 1) {
            values[day] = balance
            balance -= perDay[day.toString()] ?: BigDecimal.ZERO
            day = day.minusDays(1)
        }
        account.id to values
    }
    val since = today.minusDays(HISTORY_DAYS).toString()
    val ownIbans = input.accounts.associate { normalizeIban(it.iban) to it.id }

    // Afromen: interne afschrijvingen waarna het dagsaldo steeds op hetzelfde bedrag eindigt.
    val sweeps = active.mapNotNull { account ->
        byAccount[account.id].orEmpty()
            .filter { it.category == BankCategory.INTERNAL && it.amount.signum() < 0 && it.date >= since && it.counterpartyIban.isNotBlank() }
            .groupBy { it.counterpartyIban }.mapNotNull { (iban, ts) ->
                val days = ts.map { it.date }.distinct()
                val (threshold, seen) = mode(days.mapNotNull { endOfDay.getValue(account.id)[LocalDate.parse(it)] })
                if (seen >= 3 && seen * 2 >= days.size && threshold.signum() >= 0)
                    BankForecastSweep("sweep:${account.id}", account.id, threshold, iban, ownIbans[iban], seen, on("sweep:${account.id}")) else null
            }.maxByOrNull { it.seen }
    }
    val sweepPairs = sweeps.flatMap { s ->
        listOf(s.accountId to s.targetIban) + listOfNotNull(s.targetAccountId?.let { target ->
            target to normalizeIban(input.accounts.first { it.id == s.accountId }.iban) })
    }.toSet()

    // Vaste boekingen per rekening en tegenpartij.
    data class Found(val view: BankForecastRecurring, val ids: Set<String>, val seenThisMonth: Boolean)
    val fullMonths = (1L..4L).map { YearMonth.from(today).minusMonths(it).toString() }
    val thisMonth = YearMonth.from(today).toString()
    val lastThirty = today.minusDays(30).toString()
    val found = active.flatMap { account ->
        byAccount[account.id].orEmpty().filter { it.date >= fullMonths.last() + "-01" && (account.id to it.counterpartyIban) !in sweepPairs }
            .groupBy { t -> (if (t.amount.signum() < 0) "D" else "C") + "|" + t.counterpartyIban.ifBlank { bankMerchantIdentity(t.counterparty) } }
            .filterKeys { !it.endsWith("|") }.mapNotNull { (group, ts) ->
                val key = bankHash("recurring:${account.id}|$group")
                val latest = ts.maxBy { it.date }
                val title = bankMerchantLabel(latest.counterparty).ifBlank { latest.description.take(40) }
                val internal = latest.category == BankCategory.INTERNAL
                val recent = ts.filter { it.date > lastThirty }.groupBy { it.date }.mapValues { (_, day) -> day.sumOf { it.amount } }
                if (recent.size >= 20) {
                    val weekend = recent.keys.any { LocalDate.parse(it).dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY) }
                    return@mapNotNull Found(BankForecastRecurring(key, account.id, title, if (weekend) "DAILY" else "WEEKDAYS",
                        mode(recent.values.toList()).first, null, on(key), internal), ts.map { it.id }.toSet(), false)
                }
                val months = ts.groupBy { it.date.take(7) }
                val present = fullMonths.filter { it in months }
                if (present.size < 3 || present.any { months.getValue(it).size > 2 }) return@mapNotNull null
                if (fullMonths.first() !in months && thisMonth !in months) return@mapNotNull null
                val sums = present.map { m -> months.getValue(m).sumOf { it.amount } }
                val middle = median(sums)
                if (middle.signum() == 0 || (sums.max() - sums.min()).abs() > middle.abs().multiply(BigDecimal("0.35"))) return@mapNotNull null
                val amount = if (sums.max().compareTo(sums.min()) == 0) middle else months[present.first()]!!.sumOf { it.amount }.takeIf {
                    (it - middle).abs() <= middle.abs().multiply(BigDecimal("0.05")) } ?: middle
                val day = present.map { m -> months.getValue(m).minOf { it.date }.takeLast(2).toInt() }.sorted().let { it[it.size / 2] }
                Found(BankForecastRecurring(key, account.id, title, "MONTHLY", amount, day, on(key), internal), ts.map { it.id }.toSet(), thisMonth in months)
            }
    }
    val recurringIds = found.flatMap { it.ids }.toSet()

    // Losse uitgaven: gemiddelde per dag over de laatste drie volle maanden.
    val variableMonths = fullMonths.take(3)
    val variableDays = variableMonths.sumOf { YearMonth.parse(it).lengthOfMonth() }
    val variable = active.associate { account ->
        account.id to byAccount[account.id].orEmpty().filter { it.date.take(7) in variableMonths && it.id !in recurringIds &&
            it.category !in setOf(BankCategory.INTERNAL, BankCategory.INCOME, BankCategory.HOLIDAY) }
            .sumOf { it.amount }.divide(BigDecimal(variableDays), 2, RoundingMode.HALF_UP)
    }

    val end = today.plusDays(input.days.toLong())
    val events = mutableListOf<BankForecastEvent>()
    val planAccount = settings.planAccountId.takeIf { id -> active.any { it.id == id } }
        ?: active.minByOrNull { variable.getValue(it.id) }?.id
    fun date(year: Int, month: Int, day: Int) = YearMonth.of(year, month).let { it.atDay(minOf(day, it.lengthOfMonth())) }
    if (on("source:plan") && planAccount != null) input.plans.forEach { plan ->
        plan.items.forEach { item ->
            val moment = date(plan.year, item.month, item.day ?: 15)
            if (moment.isAfter(today) && !moment.isAfter(end)) events += BankForecastEvent(moment.toString(),
                item.accountId.takeIf { id -> active.any { it.id == id } } ?: planAccount, item.title,
                if (item.holiday) "HOLIDAY" else "PLAN", if (item.kind == BankPlanKind.INCOME) item.amount else item.amount.negate())
        }
    }
    if (on("source:invoices")) input.invoices.filter { invoice -> active.any { it.id == invoice.accountId } }.forEach { invoice ->
        val due = runCatching { LocalDate.parse(invoice.dueDate) }.getOrDefault(today)
        val moment = if (due.isAfter(today)) due else today.plusDays(1)
        if (!moment.isAfter(end)) events += BankForecastEvent(moment.toString(), invoice.accountId!!,
            "Factuur ${invoice.number} · ${invoice.customer}".trim(), "INVOICE", invoice.amount)
    }
    if (on("source:estimate")) input.plans.forEach { plan ->
        plan.incomes.filter { it.estimate }.forEach { income ->
            val account = income.accountId.takeIf { id -> active.any { it.id == id } } ?: planAccount ?: return@forEach
            // Zolang er facturen openstaan op deze rekening telt de schatting nog niet mee.
            val covered = events.filter { it.source == "INVOICE" && it.accountId == account }.maxOfOrNull { it.date }
                ?.let { YearMonth.from(LocalDate.parse(it)) } ?: YearMonth.from(today)
            (1..12).forEach { month ->
                val moment = date(plan.year, month, income.day)
                if (moment.isAfter(today) && !moment.isAfter(end) && YearMonth.from(moment).isAfter(covered))
                    events += BankForecastEvent(moment.toString(), account, income.title, "ESTIMATE", income.amount)
            }
        }
    }

    // Dag voor dag vooruit rekenen.
    val balances = active.associate { it.id to input.balances.getValue(it.id) }.toMutableMap()
    val forecast = active.associate { it.id to mutableListOf<BankForecastPoint>() }
    val total = mutableListOf<BankForecastPoint>()
    val recurring = if (on("source:recurring")) found.filter { it.view.enabled } else emptyList()
    var day = today
    repeat(input.days) {
        day = day.plusDays(1)
        val weekend = day.dayOfWeek in setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        recurring.forEach { r ->
            val due = when (r.view.kind) {
                "DAILY" -> true
                "WEEKDAYS" -> !weekend
                else -> day.dayOfMonth == minOf(r.view.day!!, day.lengthOfMonth()) && !(r.seenThisMonth && YearMonth.from(day).toString() == thisMonth)
            }
            if (due) {
                balances[r.view.accountId] = balances.getValue(r.view.accountId) + r.view.amount
                if (r.view.kind == "MONTHLY") events += BankForecastEvent(day.toString(), r.view.accountId, r.view.title, "RECURRING", r.view.amount)
            }
        }
        if (on("source:variable")) active.forEach { balances[it.id] = balances.getValue(it.id) + variable.getValue(it.id) }
        events.filter { it.date == day.toString() && it.source != "RECURRING" }.forEach { balances[it.accountId] = balances.getValue(it.accountId) + it.amount }
        if (on("source:sweeps")) sweeps.filter { it.enabled }.forEach { sweep ->
            val over = balances.getValue(sweep.accountId) - sweep.threshold
            if (over.signum() > 0) {
                balances[sweep.accountId] = sweep.threshold
                sweep.targetAccountId?.takeIf { it in balances }?.let { balances[it] = balances.getValue(it) + over }
            }
        }
        active.forEach { forecast.getValue(it.id) += BankForecastPoint(day.toString(), balances.getValue(it.id)) }
        total += BankForecastPoint(day.toString(), balances.values.fold(BigDecimal.ZERO, BigDecimal::add))
    }
    if (sweeps.any { it.targetAccountId == null }) warnings += "Een afroomregel boekt naar een rekening die niet gekoppeld is; dat geld verdwijnt uit het totaal."
    val shown = (0L..90L).map { today.minusDays(90 - it) }
    val lowest = total.minByOrNull { it.balance }
    return BankForecast(today.toString(), input.days, settings.buffer,
        input.accounts.map { account ->
            val points = forecast[account.id].orEmpty()
            BankForecastAccount(account.id, account.name, account.iban, input.balances[account.id],
                endOfDay[account.id]?.let { values -> shown.map { BankForecastPoint(it.toString(), values.getValue(it)) } }.orEmpty(),
                points, points.minByOrNull { it.balance }, variable[account.id] ?: BigDecimal.ZERO)
        },
        shown.map { d -> BankForecastPoint(d.toString(), endOfDay.values.fold(BigDecimal.ZERO) { sum, values -> sum + values.getValue(d) }) },
        total, events.sortedWith(compareBy<BankForecastEvent> { it.date }.thenBy { it.title }).take(500),
        found.map { it.view }.sortedWith(compareBy<BankForecastRecurring> { it.kind }.thenBy { it.amount }), sweeps,
        input.invoices, input.invoiceOwners, total.firstOrNull { it.balance < settings.buffer }?.date, lowest,
        lowest?.let { (settings.buffer - it.balance).max(BigDecimal.ZERO) } ?: BigDecimal.ZERO, warnings, settings)
}

/** De rekening waarop iemands facturen meestal betaald worden, afgeleid uit al betaalde facturen. */
fun bankInvoiceAccount(paid: List<Pair<String, BigDecimal>>, transactions: List<BankTransaction>): String? =
    paid.flatMap { (paidOn, amount) ->
        val day = runCatching { LocalDate.parse(paidOn.take(10)) }.getOrNull() ?: return@flatMap emptyList()
        transactions.filter { it.amount.compareTo(amount) == 0 && runCatching { LocalDate.parse(it.date) }.getOrNull()
            ?.let { date -> !date.isBefore(day.minusDays(3)) && !date.isAfter(day.plusDays(3)) } == true }.map { it.accountId }.distinct()
    }.takeIf { it.isNotEmpty() }?.let { mode(it).first }

@Component
class BankForecastService(private val bank: BankService, private val store: BankStore, private val facturatie: FacturatieClient? = null) {
    private val logger = org.slf4j.LoggerFactory.getLogger(javaClass)
    fun settings(owner: String): BankForecastSettings = store.read(owner, "forecast", BankForecastSettings::class.java) ?: BankForecastSettings()
    fun saveSettings(owner: String, value: BankForecastSettings): BankForecastSettings = store.exclusive(owner) {
        bank.requireOwner(owner)
        require(value.buffer.signum() >= 0 && value.buffer <= BigDecimal("10000000") && value.disabled.size <= 500 &&
            value.disabled.all { it.length <= 120 } && value.invoiceAccounts.size <= 20 && value.planAccountId.length <= 64)
        value.also { store.write(owner, "forecast", it) }
    }
    fun forecast(owner: String, days: Int, today: LocalDate = LocalDate.now(ZoneId.of("Europe/Amsterdam"))): BankForecast {
        bank.requireOwner(owner)
        require(days in 7..400)
        val connection = bank.connection(owner)
        val settings = settings(owner)
        val transactions = bank.allTransactions(owner)
        val all = facturatie?.takeIf { it.configured }?.let { client -> runCatching { client.invoices() }
            .onFailure { logger.warn("Facturen voor de saldoprognose niet opgehaald: {}", it.javaClass.simpleName) }.getOrNull() }.orEmpty()
        val owners = all.groupBy { it.owner }.map { (invoiceOwner, invoices) ->
            val chosen = settings.invoiceAccounts[invoiceOwner]?.takeIf { id -> connection.accounts.any { it.id == id } }
            val detected = if (chosen == null) bankInvoiceAccount(invoices.filter { it.status == "PAID" && it.paidOn != null }
                .map { it.paidOn!! to it.totalIncl }, transactions.filter { it.amount.signum() > 0 }) else null
            BankForecastInvoiceOwner(invoiceOwner, invoices.first().company, chosen ?: detected, chosen == null && detected != null,
                invoices.count { it.status in setOf("OPEN", "OVERDUE") })
        }
        val open = all.filter { it.status in setOf("OPEN", "OVERDUE") }.map { invoice ->
            BankForecastInvoice(invoice.owner, invoice.company, invoice.number.orEmpty(), invoice.customer, invoice.dueDate,
                invoice.totalIncl, owners.firstOrNull { it.owner == invoice.owner }?.accountId)
        }
        val years = (today.year..today.plusDays(days.toLong()).year).toList()
        return bankForecast(BankForecastInput(today, days, connection.accounts, connection.balances.mapValues { it.value.amount },
            transactions, years.map { bank.planning(owner, it) }, open, owners, settings))
    }
}
