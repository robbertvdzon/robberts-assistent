package nl.vdzon.robbertsassistent.banking

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

/** Vraagt de AI om bezuinigingstips voor één categorie en bewaart ze naast de eerdere keuzes. */
@Component
class BankAdvisor(private val bank: BankService, private val ai: BankAiPort) {
    fun tips(owner: String, category: BankCategory, from: String, to: String): List<BankTip> {
        require(category !in setOf(BankCategory.INTERNAL, BankCategory.INCOME, BankCategory.REVIEW))
        val explore = bank.explore(owner, category, from, to)
        val months = BigDecimal(explore.months.size)
        fun perMonth(value: BigDecimal) = value.divide(months, 0, RoundingMode.HALF_UP).toPlainString()
        val reference = BankReference.of(category)
        val insights = bank.insights(owner)
        val drafts = ai.tips(BankTipRequest(category.label, explore.months.size, perMonth(explore.net),
            reference?.modal?.toPlainString(), reference?.high?.toPlainString(),
            explore.needTotals.mapValues { perMonth(it.value) },
            explore.vendors.take(20).map { BankTipVendor(bankAiText(it.name).take(60), it.count, perMonth(it.net), it.effectiveNeed?.name ?: "NONE") },
            insights.justifications[category]?.note.orEmpty().take(500)))
        if (drafts.isEmpty()) throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "De AI gaf geen tips terug. Probeer het later opnieuw.")
        // Tips die je al hebt meegenomen of afgewezen blijven staan; alleen onbesliste worden vervangen.
        val kept = insights.tips[category].orEmpty().filter { it.status != "NEW" }
        val fresh = drafts.take(5).map {
            BankTip(UUID.randomUUID().toString(), it.title.trim().take(160), it.reasoning.trim().take(600),
                it.monthlySaving.max(BigDecimal.ZERO).min(explore.perMonth.max(BigDecimal.ZERO)).setScale(0, RoundingMode.HALF_UP))
        }
        return bank.saveTips(owner, category, kept + fresh).tips[category].orEmpty()
    }
}
