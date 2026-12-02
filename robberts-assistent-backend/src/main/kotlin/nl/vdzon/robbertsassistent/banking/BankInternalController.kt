package nl.vdzon.robbertsassistent.banking

import org.springframework.beans.factory.annotation.Value
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.math.BigDecimal
import java.security.MessageDigest

data class InternalBankAccount(val iban: String, val name: String)
data class InternalBankCredit(val id: String, val iban: String, val date: String, val amount: BigDecimal,
    val counterparty: String, val description: String)

/**
 * Alleen-lezen ingang voor de facturatie-app: die controleert met de bijschrijvingen of facturen
 * betaald zijn. Geen gebruikerslogin maar een gedeeld geheim (`RA_FACTURATIE_TOKEN`) in de header
 * `X-Service-Token`; zonder ingesteld geheim staat de ingang dicht. De frontend-nginx geeft
 * `/api/v1/internal/` niet door, dus dit is alleen binnen het cluster bereikbaar.
 */
@RestController
@RequestMapping("/api/v1/internal/banking")
class BankInternalController(
    private val bank: BankService,
    private val settings: BankSettings,
    @Value("\${RA_FACTURATIE_TOKEN:}") private val token: String,
) {
    private fun authorize(header: String?) {
        val valid = token.length >= 32 && header != null &&
            MessageDigest.isEqual(header.toByteArray(), token.toByteArray())
        if (!valid) throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid service token")
        if (!settings.configured) throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Bankkoppeling is nog niet ingesteld.")
    }
    private fun <T> privateResponse(body: T) = ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body)

    /** De gekoppelde rekeningen, zodat een gebruiker kan kiezen waarop de facturen binnenkomen. */
    @GetMapping("/accounts")
    fun accounts(@RequestHeader("X-Service-Token", required = false) header: String?): ResponseEntity<Map<String, List<InternalBankAccount>>> {
        authorize(header)
        return privateResponse(mapOf("accounts" to bank.connection(settings.owner).accounts.map { InternalBankAccount(it.iban, it.name) }))
    }

    /** Bijschrijvingen op één rekening vanaf [from] (jjjj-mm-dd); interne overboekingen tellen niet mee. */
    @GetMapping("/credits")
    fun credits(@RequestHeader("X-Service-Token", required = false) header: String?, @RequestParam iban: String,
        @RequestParam(required = false) from: String?): ResponseEntity<Map<String, List<InternalBankCredit>>> {
        authorize(header)
        val wanted = normalizeIban(iban)
        val accounts = bank.connection(settings.owner).accounts.filter { normalizeIban(it.iban) == wanted }.associateBy { it.id }
        val credits = if (accounts.isEmpty()) emptyList() else bank.allTransactions(settings.owner)
            .filter { it.accountId in accounts && it.amount.signum() > 0 && it.category != BankCategory.INTERNAL &&
                (from.isNullOrBlank() || it.date >= from) }
            .sortedBy { it.date }
            .map { InternalBankCredit(it.id, accounts.getValue(it.accountId).iban, it.date, it.amount, it.counterparty, it.description.take(500)) }
        return privateResponse(mapOf("credits" to credits))
    }
}
