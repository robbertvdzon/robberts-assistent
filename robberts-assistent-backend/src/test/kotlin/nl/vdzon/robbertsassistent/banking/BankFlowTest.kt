package nl.vdzon.robbertsassistent.banking

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

class BankFlowTest {
    private val today = LocalDate.parse("2026-12-06")
    private var n = 0
    private fun pay(date: String, merchant: String, amount: String, category: BankCategory = BankCategory.CHARITY) =
        BankTransaction(bankHash("f${n++}"), "account", date, amount.toBigDecimal().negate(), "EUR", merchant, "", "Incasso $merchant", category, true)
    private fun months(from: String, to: String) = generateSequence(YearMonth.parse(from)) { it.plusMonths(1) }
        .takeWhile { !it.isAfter(YearMonth.parse(to)) }.map { it.toString() }.toList()

    private fun rows() = months("2025-01", "2026-11").flatMap { listOf(pay("$it-03", "Testfonds Natuur", "15.00"), pay("$it-05", "Testfonds Zorg", "20.00")) } +
        listOf(pay("2025-03-10", "Jaarclub Test", "120.00"), pay("2026-03-11", "Jaarclub Test", "132.00"),
            pay("2026-06-14", "Collecte Teststraat", "10.00"), pay("2026-09-02", "Collecte Teststraat", "25.00"), pay("2026-10-20", "Eenmalig Testdoel", "50.00")) +
        months("2025-06", "2026-11").flatMap { listOf(pay("$it-08", "Testmarkt", "${30 + it.takeLast(2).toInt() * 4}.00"), pay("$it-18", "Testmarkt", "22.00"), pay("$it-25", "Testmarkt", "41.00")) }

    @Test fun `vaste, wisselende, periodieke en losse betalingen worden uit elkaar gehaald`() {
        val flow = bankFlow(BankCategory.CHARITY, rows(), today)
        assertEquals("2025-12" to "2026-11", flow.from to flow.to)
        assertEquals(listOf("Testfonds Zorg" to BigDecimal("20.00"), "Testfonds Natuur" to BigDecimal("15.00")), flow.monthly.map { it.name to it.perMonth })
        assertEquals(BigDecimal("35.00"), flow.monthlyTotal)
        assertEquals(listOf("Testmarkt"), flow.regular.map { it.name })
        val yearly = flow.periodic.single()
        assertEquals(listOf("Jaarclub Test", 12, BigDecimal("132.00"), BigDecimal("11.00"), "2027-03"),
            listOf(yearly.name, yearly.everyMonths, yearly.amount, yearly.perMonth, yearly.nextMonth))
        assertEquals(listOf("Eenmalig Testdoel" to BigDecimal("50.00"), "Collecte Teststraat" to BigDecimal("35.00")), flow.loose.map { it.name to it.total })
        assertEquals(3, flow.looseCount)
        assertEquals(BigDecimal("85.00"), flow.looseTotal)
    }

    @Test fun `prognose telt de jaarbetaling in de juiste maand`() {
        val flow = bankFlow(BankCategory.CHARITY, rows(), today)
        assertEquals(months("2026-12", "2027-05"), flow.forecast.map { it.month })
        val march = flow.forecast.single { it.month == "2027-03" }
        assertEquals(BigDecimal("132.00"), march.periodic)
        assertEquals(listOf("Jaarclub Test"), march.periodicNames)
        assertTrue(flow.forecast.filter { it.month != "2027-03" }.all { it.periodic.signum() == 0 && it.fixed == BigDecimal("35.00") })
        assertEquals(march.total, march.fixed + march.regular + march.periodic + march.loose)
    }

    @Test fun `een gestopt abonnement en een enkele betaling zijn los`() {
        val stopped = months("2025-10", "2026-04").map { pay("$it-03", "Gestopt Testblad", "9.00") } + pay("2026-08-01", "Eenmalig Testdoel", "40.00")
        val flow = bankFlow(BankCategory.CHARITY, stopped, today)
        assertTrue(flow.monthly.isEmpty() && flow.periodic.isEmpty())
        assertEquals(listOf("Gestopt Testblad" to 5, "Eenmalig Testdoel" to 1), flow.loose.map { it.name to it.count })
        assertEquals(listOf(1, 3, 12, 0), listOf(listOf(1, 2, 3), listOf(10, 13, 16), listOf(3, 15), listOf(1, 2, 7, 8)).map(::bankCycle))
    }

    @Test fun `de AI-samenvatting wordt bewaard en besliste tips blijven staan`() {
        val owner = "owner@example.invalid"
        val store = MemoryBankStore(jacksonObjectMapper().findAndRegisterModules())
        val settings = BankSettings("test-app", "unused", "unused", owner, "https://example.invalid/callback")
        val bank = BankService(settings, store, mock(BankingGateway::class.java))
        rows().groupBy { it.date.take(7) }.forEach { (month, ts) -> store.write(owner, "month-$month", BankTransactions(ts)) }
        bank.saveTips(owner, BankCategory.CHARITY, listOf(BankTip("oud", "Oude tip", "", BigDecimal.ONE, "ADOPTED"), BankTip("nieuw", "Onbeslist", "", BigDecimal.ONE)))
        var seen: BankStoryRequest? = null
        val ai = object : BankAiPort {
            override fun assess(items: List<BankAiItem>) = emptyList<BankAiDecision>()
            override fun story(request: BankStoryRequest): BankStoryDraft {
                seen = request
                return BankStoryDraft("Vooral vaste donaties.", listOf(BankTipDraft("Stop één fonds", "Scheelt 15 euro.", BigDecimal("9999"))))
            }
        }
        val flow = BankFlowService(settings, bank, ai).refresh(owner, BankCategory.CHARITY, today)
        assertEquals("Vooral vaste donaties.", flow.story.summary)
        assertEquals(listOf("Oude tip", "Stop één fonds"), flow.tips.map { it.title })
        assertTrue(flow.tips.last().monthlySaving <= flow.perMonth)
        assertEquals(listOf("Testfonds Zorg", "Testfonds Natuur"), seen!!.fixedMonthly.map { it.name })
        assertEquals("132", seen!!.periodic.single().amount)
    }
}
