package nl.vdzon.robbertsassistent.banking

import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import java.math.BigDecimal
import java.time.Instant

class BankInternalControllerTest {
    private val token = "t".repeat(40)
    private val settings = BankSettings("test", "unused", "unused", "owner@example.invalid", "https://example.invalid/callback")
    private val store = MemoryBankStore(jacksonObjectMapper().findAndRegisterModules())
    private val bank = BankService(settings, store, mock(BankingGateway::class.java))
    private fun mvc(configuredToken: String = token) =
        MockMvcBuilders.standaloneSetup(BankInternalController(bank, settings, configuredToken)).build()

    private fun seed() {
        store.write(settings.owner, "connection", BankConnection(listOf(
            BankAccount("zakelijk", "uid1", "NL00TEST0000000001", "Zakelijk", "sessie", Instant.now().plusSeconds(600)),
            BankAccount("prive", "uid2", "NL00TEST0000000002", "Privé", "sessie", Instant.now().plusSeconds(600)))))
        fun tx(id: String, account: String, amount: String) = BankTransaction(id, account, "2026-05-10", BigDecimal(amount), "EUR",
            "Klant B.V.", "NL00KLNT0000000009", "Factuur 2026040004")
        store.write(settings.owner, "month-2026-05", BankTransactions(listOf(
            tx("a", "zakelijk", "14645.84"), tx("b", "zakelijk", "-20.00"), tx("c", "prive", "100.00"))))
    }

    @Test fun `zonder of met verkeerd geheim blijft de ingang dicht`() {
        seed()
        mvc().perform(get("/api/v1/internal/banking/accounts")).andExpect(status().isUnauthorized)
        mvc().perform(get("/api/v1/internal/banking/accounts").header("X-Service-Token", "x".repeat(40))).andExpect(status().isUnauthorized)
        // Geen ingesteld geheim: ook een lege header geeft geen toegang.
        mvc("").perform(get("/api/v1/internal/banking/accounts").header("X-Service-Token", "")).andExpect(status().isUnauthorized)
    }

    @Test fun `geeft rekeningen zonder sessiegegevens`() {
        seed()
        mvc().perform(get("/api/v1/internal/banking/accounts").header("X-Service-Token", token))
            .andExpect(status().isOk).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.accounts.length()").value(2))
            .andExpect(jsonPath("$.accounts[0].iban").value("NL00TEST0000000001"))
            .andExpect(jsonPath("$.accounts[0].sessionId").doesNotExist())
    }

    @Test fun `geeft alleen bijschrijvingen op de gevraagde rekening`() {
        seed()
        mvc().perform(get("/api/v1/internal/banking/credits").param("iban", "NL00 TEST 0000 0000 01").param("from", "2026-01-01")
            .header("X-Service-Token", token))
            .andExpect(status().isOk).andExpect(jsonPath("$.credits.length()").value(1))
            .andExpect(jsonPath("$.credits[0].id").value("a")).andExpect(jsonPath("$.credits[0].amount").value(14645.84))
        mvc().perform(get("/api/v1/internal/banking/credits").param("iban", "NL00TEST0000000001").param("from", "2026-06-01")
            .header("X-Service-Token", token)).andExpect(jsonPath("$.credits.length()").value(0))
        mvc().perform(get("/api/v1/internal/banking/credits").param("iban", "NL99ONBEKEND").header("X-Service-Token", token))
            .andExpect(jsonPath("$.credits.length()").value(0))
    }
}
