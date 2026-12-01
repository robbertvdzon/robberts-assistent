package nl.vdzon.robbertsassistent.banking

import com.fasterxml.jackson.databind.JsonNode
import java.time.Instant
import java.time.LocalDate

interface BankingGateway {
    fun start(state: String, accounts: List<String> = emptyList()): String
    fun session(code: String): JsonNode
    fun transactions(uid: String, from: LocalDate, to: LocalDate): List<JsonNode>
    /** Saldi van één rekening; leeg als de bank of de toestemming ze niet geeft. */
    fun balances(uid: String): List<JsonNode> = emptyList()
    fun check(): Boolean
}
class DisabledBankingGateway : BankingGateway {
    override fun start(state: String, accounts: List<String>): String = error("Bankkoppeling is nog niet ingesteld")
    override fun session(code: String): JsonNode = error("Bankkoppeling is nog niet ingesteld")
    override fun transactions(uid: String, from: LocalDate, to: LocalDate): List<JsonNode> = error("Bankkoppeling is nog niet ingesteld")
    override fun check() = false
}
