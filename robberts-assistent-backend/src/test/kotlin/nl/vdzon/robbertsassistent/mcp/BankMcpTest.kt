package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import nl.vdzon.robbertsassistent.banking.*
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock

class BankMcpTest {
    private val owner = "owner@example.invalid"
    private val mapper = jacksonObjectMapper().findAndRegisterModules()
    private val store = MemoryBankStore(mapper)
    private val settings = BankSettings("test-app", "unused", "unused", owner, "https://example.invalid/callback")
    private val bank = BankService(settings, store, mock(BankingGateway::class.java))
    private val tools = McpTools(listOf(BankMcpTools(mapper, bank, forecasts = BankForecastService(bank, store),
        mails = BankMailService(settings, bank, store))), mapper)

    private fun id(n: Int) = bankHash("t$n")
    private fun pin(n: Int, date: String, merchant: String, amount: String, category: BankCategory = BankCategory.REVIEW, manual: Boolean = false) =
        BankTransaction(id(n), "account", date, amount.toBigDecimal(), "EUR", merchant, "NL00TEST0123456789", "BEA, Betaalpas $merchant,PAS001", category, manual)
    private fun seed() {
        store.write(owner, "month-2026-10", BankTransactions(listOf(
            pin(1, "2026-10-03", "Jumbo Teststad", "-40.00"), pin(2, "2026-10-09", "Testslijter", "-30.00", BankCategory.GROCERIES, true))))
        store.write(owner, "month-2026-11", BankTransactions(listOf(pin(3, "2026-11-02", "Jumbo Teststad", "-60.00"))))
    }
    private fun call(name: String, args: String): JsonNode {
        val action = tools.find(name)!!
        val node = mapper.readTree(args)
        assertTrue(tools.validate(action, node), "$name weigert $args")
        return mapper.readTree(action.execute(node, owner).content.single().getValue("text").toString())
    }
    private val period = """"from":"2026-10","to":"2026-11""""

    @Test fun `categorie over een periode geeft boekingen zonder rekeningnummers`() {
        seed()
        val result = call("bank_category_period", """{"category":"GROCERIES",$period}""")
        assertEquals(3, result.path("count").asInt())
        assertEquals(0, "130.00".toBigDecimal().compareTo(result.path("net").decimalValue()))
        assertEquals(listOf("2026-11", "2026-10", "2026-10"), result.path("transactions").map { it.path("month").asText() })
        assertFalse(result.toString().contains("NL00TEST"))
        assertTrue(result.has("lastSync"))
    }
    @Test fun `periode-overzicht noemt elke categorie met laagste en hoogste maand`() {
        seed()
        val row = call("bank_period_overview", "{$period}").path("rows").single { it.path("category").asText() == "GROCERIES" }
        assertEquals(0, "65.00".toBigDecimal().compareTo(row.path("perMonth").decimalValue()))
        assertEquals(0, "60.00".toBigDecimal().compareTo(row.path("min").decimalValue()))
        assertEquals(0, "70.00".toBigDecimal().compareTo(row.path("max").decimalValue()))
    }
    @Test fun `verplaatsen en labelen werken via dezelfde dienst als de app`() {
        seed()
        assertEquals(1, call("bank_transactions_move",
            """{"requestId":"move-1","category":"HOLIDAY","transactions":[{"month":"2026-10","id":"${id(2)}"}]}""").path("count").asInt())
        assertEquals(1, call("bank_category_period", """{"category":"HOLIDAY",$period}""").path("count").asInt())

        call("bank_need_set", """{"requestId":"need-1","need":"LUXURY","category":"HOLIDAY"}""")
        assertEquals("LUXURY", call("bank_needs", "{}").path("categories").path("HOLIDAY").asText())
        call("bank_need_set", """{"requestId":"need-2","need":"NONE","category":"HOLIDAY"}""")
        assertTrue(call("bank_needs", "{}").path("categories").isEmpty)

        call("bank_category_note_set", """{"requestId":"note-1","category":"HOLIDAY","note":"Bewust","verdict":"CHOICE"}""")
        assertEquals("Bewust", bank.insights(owner).justifications.getValue(BankCategory.HOLIDAY).note)
    }
    @Test fun `schrijfacties vragen bank write en weigeren onvolledige of dubbelzinnige opdrachten`() {
        tools.actions.forEach { assertEquals(if (it.write) "bank:write" else "bank:read", it.scope, it.name) }
        fun valid(name: String, args: String) = tools.validate(tools.find(name)!!, mapper.readTree(args))
        assertFalse(valid("bank_need_set", """{"requestId":"a","need":"LUXURY"}"""))
        assertFalse(valid("bank_need_set", """{"requestId":"a","need":"LUXURY","category":"HOLIDAY","vendorKey":"${id(1)}"}"""))
        assertFalse(valid("bank_need_set", """{"need":"LUXURY","category":"HOLIDAY"}"""))
        assertFalse(valid("bank_transactions_move", """{"requestId":"a","category":"REVIEW","transactions":[{"month":"2026-10","id":"${id(1)}"}]}"""))
        assertFalse(valid("bank_transactions_move", """{"requestId":"a","category":"HOLIDAY","transactions":[]}"""))
        assertFalse(valid("bank_category_period", """{"category":"GROCERIES","from":"2026-13"}"""))
        assertFalse(tools.find("bank_category_flow")!!.available())
    }
    @Test fun `andere login krijgt geen bankgegevens`() {
        seed()
        assertThrows(Exception::class.java) { tools.find("bank_needs")!!.execute(mapper.createObjectNode(), "ander@example.invalid") }
    }
}
