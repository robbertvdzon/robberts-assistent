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

class BankLedgerInternalControllerTest {
    private val token = "b".repeat(40)
    private val settings = BankSettings("test", "unused", "unused", "owner@example.invalid", "https://example.invalid/callback")
    private val store = MemoryBankStore(jacksonObjectMapper().findAndRegisterModules())
    private val bank = BankService(settings, store, mock(BankingGateway::class.java))
    private fun mvc(configuredToken: String = token) =
        MockMvcBuilders.standaloneSetup(BankLedgerInternalController(bank, settings, configuredToken)).build()

    private fun seed() {
        store.write(settings.owner, "connection", BankConnection(
            listOf(BankAccount("prive", "uid1", "NL00TEST0000000001", "Privé", "sessie", Instant.now().plusSeconds(600)),
                BankAccount("samen", "uid2", "NL00TEST0000000002", "Samen", "sessie", Instant.now().plusSeconds(600))),
            balances = mapOf("prive" to BankBalance(BigDecimal("1234.56"), "CLBD", Instant.parse("2026-12-01T05:00:00Z")))))
        fun tx(id: String, date: String, amount: String, iban: String = "NL00WNKL0000000009") =
            BankTransaction(id, "prive", date, BigDecimal(amount), "EUR", "Testwinkel", iban, "BEA, Betaalpas Testwinkel,PAS001")
        store.write(settings.owner, "month-2026-10", BankTransactions(listOf(tx("oud", "2026-10-03", "-10.00"))))
        store.write(settings.owner, "month-2026-11", BankTransactions(listOf(
            tx("af", "2026-11-05", "-25.50"), tx("bij", "2026-11-06", "100.00"),
            tx("intern", "2026-11-07", "-500.00", "NL00TEST0000000002"))))
    }

    @Test fun `zonder of met verkeerd geheim blijft de ingang dicht`() {
        seed()
        mvc().perform(get("/api/v1/internal/banking/ledger")).andExpect(status().isUnauthorized)
        mvc().perform(get("/api/v1/internal/banking/ledger").header("X-Service-Token", "x".repeat(40))).andExpect(status().isUnauthorized)
        mvc("").perform(get("/api/v1/internal/banking/ledger").header("X-Service-Token", "")).andExpect(status().isUnauthorized)
    }

    @Test fun `geeft rekeningen met saldo, eigen rekeningnummers en alle transacties`() {
        seed()
        mvc().perform(get("/api/v1/internal/banking/ledger").header("X-Service-Token", token))
            .andExpect(status().isOk).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.accounts.length()").value(2))
            .andExpect(jsonPath("$.accounts[0].balance").value(1234.56))
            .andExpect(jsonPath("$.accounts[0].sessionId").doesNotExist())
            .andExpect(jsonPath("$.accounts[1].balance").doesNotExist())
            .andExpect(jsonPath("$.ownIbans.length()").value(2))
            .andExpect(jsonPath("$.transactions.length()").value(4))
            .andExpect(jsonPath("$.transactions[0].id").value("oud"))
            .andExpect(jsonPath("$.transactions[1].amount").value(-25.5))
            .andExpect(jsonPath("$.transactions[3].category").value("INTERNAL"))
    }

    @Test fun `filtert op begindatum en weigert een ongeldige datum`() {
        seed()
        mvc().perform(get("/api/v1/internal/banking/ledger").param("from", "2026-11-06").header("X-Service-Token", token))
            .andExpect(status().isOk).andExpect(jsonPath("$.transactions.length()").value(2))
        mvc().perform(get("/api/v1/internal/banking/ledger").param("from", "november").header("X-Service-Token", token))
            .andExpect(status().isBadRequest)
    }
}
