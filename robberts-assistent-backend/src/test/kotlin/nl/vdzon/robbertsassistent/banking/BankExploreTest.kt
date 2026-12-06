package nl.vdzon.robbertsassistent.banking

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

class BankExploreTest {
    private val owner = "owner@example.invalid"
    private val mapper = jacksonObjectMapper().findAndRegisterModules()
    private val store = MemoryBankStore(mapper)
    private val settings = BankSettings("test-app", "unused", "unused", owner, "https://example.invalid/callback")
    private val bank = BankService(settings, store, mock(BankingGateway::class.java))

    private fun id(n: Int) = bankHash("t$n")
    private fun pin(n: Int, date: String, merchant: String, amount: String = "-10.00", category: BankCategory = BankCategory.REVIEW, manual: Boolean = false) =
        BankTransaction(id(n), "account", date, amount.toBigDecimal(), "EUR", merchant, "", "BEA, Betaalpas $merchant,PAS001", category, manual)
    private fun seed() {
        store.write(owner, "month-2026-10", BankTransactions(listOf(
            pin(1, "2026-10-03", "Jumbo Teststad", "-40.00"), pin(2, "2026-10-09", "Testslijter", "-30.00", BankCategory.GROCERIES, true),
            pin(3, "2026-10-12", "Testsportzaak"))))
        store.write(owner, "month-2026-11", BankTransactions(listOf(
            pin(4, "2026-11-02", "Jumbo Teststad", "-60.00"), pin(5, "2026-11-05", "Testslijter", "-20.00", BankCategory.GROCERIES, true),
            pin(6, "2026-11-20", "Testslijter", "5.00", BankCategory.GROCERIES, true))))
    }
    private fun groceries() = bank.explore(owner, BankCategory.GROCERIES, "2026-10", "2026-11")

    @Test fun `categorie over een periode toont herkomst en regel per boeking`() {
        seed()
        val result = groceries()
        assertEquals(5, result.count)
        assertEquals(BigDecimal("145.00"), result.net)
        assertEquals(BigDecimal("72.50"), result.perMonth)
        assertEquals(listOf(BigDecimal("70.00"), BigDecimal("75.00")), result.months.map { it.net })
        assertEquals(mapOf("RULE" to 2, "USER" to 3, "AI" to 0, "AUTO" to 0), result.sources)
        assertEquals(BUILTIN_RULE, result.rows.single { it.transaction.id == id(1) }.transaction.ruleId)
        assertEquals(2, result.rules.single { it.builtin }.count)
        assertEquals("Testslijter", result.suggestions.single().merchant)
    }

    @Test fun `verplaatsen van losse boekingen zet ze handmatig vast in elke categorie`() {
        seed()
        assertEquals(2, bank.move(owner, BankReviewClassifyRequest(BankCategory.EXTRA, BankReviewScope.ONLY,
            listOf(BankReviewRef("2026-10", id(1)), BankReviewRef("2026-11", id(5))))).count)
        val moved = bank.explore(owner, BankCategory.EXTRA, "2026-10", "2026-11")
        assertEquals(setOf(id(1), id(5)), moved.rows.map { it.transaction.id }.toSet())
        assertTrue(moved.rows.all { it.source == "USER" })
        assertEquals(3, groceries().count)
    }

    @Test fun `verplaatsen met winkelregel pakt ook eerder handmatige en volgende boekingen`() {
        seed()
        bank.move(owner, BankReviewClassifyRequest(BankCategory.EXTRA, BankReviewScope.MERCHANT, listOf(BankReviewRef("2026-10", id(2)))))
        store.write(owner, "month-2026-12", BankTransactions(listOf(pin(7, "2026-12-01", "Testslijter"))))
        val extra = bank.explore(owner, BankCategory.EXTRA, "2026-10", "2026-12")
        // Boeking 2 volgt de nieuwe regel; 5 en 6 waren handmatig gekozen en blijven staan.
        assertEquals(setOf(id(2), id(7)), extra.rows.map { it.transaction.id }.toSet())
        assertEquals("RULE", extra.rows.first().source)
        assertEquals(2, extra.rules.single().count)
    }

    @Test fun `label volgt boeking dan aanbieder dan categorie`() {
        seed()
        bank.saveNeed(owner, BankNeedRequest(BankNeed.NECESSARY, category = BankCategory.GROCERIES))
        val slijter = groceries().vendors.single { it.name == "Testslijter" }
        bank.saveNeed(owner, BankNeedRequest(BankNeed.LUXURY, vendorKey = slijter.key))
        bank.saveNeed(owner, BankNeedRequest(BankNeed.MIDDLE, transactionId = id(5)))
        val result = groceries()
        assertEquals(BigDecimal("100.00"), result.needTotals["NECESSARY"])
        assertEquals(BigDecimal("25.00"), result.needTotals["LUXURY"])
        assertEquals(BigDecimal("20.00"), result.needTotals["MIDDLE"])
        assertEquals(1, result.vendors.single { it.name == "Testslijter" }.overrides)
        bank.saveNeed(owner, BankNeedRequest(null, vendorKey = slijter.key))
        assertNull(groceries().vendors.single { it.name == "Testslijter" }.need)
    }

    @Test fun `vergelijking geeft gemiddelde per maand met referentie en eigen uitleg`() {
        seed()
        bank.saveJustification(owner, BankCategory.GROCERIES, BankJustification(" Bewust biologisch ", "CHOICE"))
        bank.saveTips(owner, BankCategory.GROCERIES, listOf(BankTip("tip-1", "Minder bezorgen", "Vier keer per maand", BigDecimal("25"), "ADOPTED")))
        val result = bank.compare(owner, "2026-10", "2026-11")
        val row = result.rows.single { it.category == BankCategory.GROCERIES }
        assertEquals(BigDecimal("72.50"), row.perMonth)
        assertEquals(BigDecimal("390"), row.referenceModal)
        assertEquals("Bewust biologisch", row.justification.note)
        assertEquals(BigDecimal("25"), result.adoptedSaving)
        assertEquals(2, row.monthly.size)
        assertEquals(BigDecimal("145.00"), row.min + row.max)
        assertEquals(row.max, row.typical)
        assertNull(row.budget)
        bank.savePlanning(owner, 2027, BankPlanning(2027, budgets = mapOf(BankCategory.GROCERIES to BigDecimal("60"))))
        val budgeted = bank.compare(owner, "2026-10", "2026-11")
        assertEquals(BigDecimal("60.00"), budgeted.rows.single { it.category == BankCategory.GROCERIES }.budget)
        assertEquals(2027, budgeted.budgetYear)
    }

    @Test fun `typische maand laat de hoogste en laagste maand weg`() {
        assertEquals(BigDecimal("110.00"), bankTypical(listOf("100", "900", "120", "0", "110").map(::BigDecimal)))
        assertEquals(BigDecimal("120"), bankTypical(listOf("100", "900", "120").map(::BigDecimal)))
    }

    private fun tx(n: Int, account: String, date: LocalDate, amount: String, party: String, iban: String = "", category: BankCategory = BankCategory.EXTRA) =
        BankTransaction(id(n), account, date.toString(), amount.toBigDecimal(), "EUR", party, iban, "", category)

    @Test fun `prognose herkent vaste boekingen en afromen en meldt een tekort`() {
        val today = LocalDate.of(2026, 12, 6)
        val pay = BankAccount("pay", "u1", "NL01TEST0000000001", "Betaal", "s", Instant.MAX)
        val save = BankAccount("save", "u2", "NL01TEST0000000002", "Spaar", "s", Instant.MAX)
        var n = 0
        val rows = mutableListOf<BankTransaction>()
        // Salaris op de 25e, hypotheek op de 1e, en vier maanden lang elke dag 150 naar een budgetrekening.
        (1L..4L).forEach { back ->
            val month = today.withDayOfMonth(1).minusMonths(back)
            rows += tx(++n, "pay", month.withDayOfMonth(25), "3000.00", "Werkgever BV", "NL01TEST0000000009", BankCategory.INCOME)
            rows += tx(++n, "pay", month.withDayOfMonth(1), "-1200.00", "Hypotheekbank", "NL01TEST0000000008", BankCategory.HOUSING)
        }
        (1L..40L).forEach { back -> rows += tx(++n, "pay", today.minusDays(back), "-150.00", "Budget", "NL01TEST0000000007", BankCategory.INTERNAL) }
        // Afromen: het saldo eindigt telkens op 1000 na een overboeking naar de spaarrekening.
        val balances = mapOf("pay" to BigDecimal("6000.00"), "save" to BigDecimal("500.00"))
        val result = bankForecast(BankForecastInput(today, 60, listOf(pay, save), balances, rows,
            listOf(BankPlanning(2027, items = listOf(BankPlanItem("ski", "Wintersport", BigDecimal("4000"), 1, day = 10, holiday = true, accountId = "pay")))),
            emptyList(), emptyList(), BankForecastSettings()))
        assertEquals(setOf("WEEKDAYS", "DAILY", "MONTHLY").intersect(result.recurring.map { it.kind }.toSet()).size, 2)
        assertEquals(BigDecimal("-150.00"), result.recurring.single { it.kind != "MONTHLY" }.amount)
        assertEquals(setOf(25, 1), result.recurring.filter { it.kind == "MONTHLY" }.map { it.day }.toSet())
        assertTrue(result.events.any { it.source == "HOLIDAY" && it.date == "2027-01-10" })
        assertEquals("2027-01-10", result.shortfallDate)
        assertTrue(result.needed > BigDecimal.ZERO)
        assertEquals(60, result.totalForecast.size)
        assertEquals(91, result.accounts.first().history.size)
    }

    @Test fun `afroomregel wordt herkend aan het vaste eindsaldo`() {
        val today = LocalDate.of(2026, 12, 6)
        val pay = BankAccount("pay", "u1", "NL01TEST0000000001", "Betaal", "s", Instant.MAX)
        val save = BankAccount("save", "u2", "NL01TEST0000000002", "Spaar", "s", Instant.MAX)
        // Elke week komt er 400 bij en gaat diezelfde dag 400 naar sparen: het dagsaldo blijft 1000.
        val rows = (1..5).flatMap { week ->
            val day = today.minusDays(week * 7L)
            listOf(tx(week * 2, "pay", day, "400.00", "Klant $week", "", BankCategory.INCOME),
                tx(week * 2 + 1, "pay", day, "-400.00", "Spaar", "NL01TEST0000000002", BankCategory.INTERNAL))
        }
        val result = bankForecast(BankForecastInput(today, 30, listOf(pay, save),
            mapOf("pay" to BigDecimal("1000.00"), "save" to BigDecimal("0.00")), rows,
            listOf(BankPlanning(2026, items = listOf(BankPlanItem("bonus", "Bonus", BigDecimal("700"), 12, BankPlanKind.INCOME, day = 20, accountId = "pay")))),
            emptyList(), emptyList(), BankForecastSettings()))
        val sweep = result.sweeps.single()
        assertEquals(BigDecimal("1000.00"), sweep.threshold)
        assertEquals("save", sweep.targetAccountId)
        // De bonus wordt direct afgeroomd naar de spaarrekening.
        assertEquals(BigDecimal("1000.00"), result.accounts.single { it.id == "pay" }.forecast.last().balance)
        assertEquals(BigDecimal("700.00"), result.accounts.single { it.id == "save" }.forecast.last().balance)
    }

    @Test fun `maandmail vat uitgaven budget en vooruitblik samen`() {
        seed()
        bank.savePlanning(owner, 2026, BankPlanning(2026, budgets = mapOf(BankCategory.GROCERIES to BigDecimal("50"))))
        val mail = BankMailService(settings, bank, store).generate(owner, "2026-11")
        assertEquals("Uitgaven november 2026: € 75, € 25 boven budget", mail.subject)
        assertEquals(listOf("Robbert", "Karen"), mail.recipients)
        assertTrue(mail.text.contains("Boodschappen: € 75 (budget € 50)"))
        assertTrue(mail.highlights.first().startsWith("Grootste uitgave: Jumbo Teststad, € 60"))
        BankMailService(settings, bank, store).generate(owner, "2026-11")
        assertEquals(1, BankMailService(settings, bank, store).outbox(owner).mails.size)
    }
}
