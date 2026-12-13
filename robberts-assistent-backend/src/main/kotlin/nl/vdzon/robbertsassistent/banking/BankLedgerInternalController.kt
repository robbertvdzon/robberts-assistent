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

data class InternalLedgerAccount(val id: String, val iban: String, val name: String,
    val balance: BigDecimal?, val balanceAt: String?)
data class InternalLedgerTransaction(val id: String, val accountId: String, val date: String, val amount: BigDecimal,
    val counterparty: String, val counterpartyIban: String, val description: String,
    /** De rubricering van robberts-assistent; de budget-app gebruikt die alleen als voorstel. */
    val category: String, val source: String)
data class InternalLedger(val accounts: List<InternalLedgerAccount>, val ownIbans: List<String>,
    val lastSync: String?, val transactions: List<InternalLedgerTransaction>)

/**
 * Alleen-lezen ingang voor de budget-app (`git/budget`): alle opgeslagen transacties van alle
 * gekoppelde rekeningen, met saldo en de eigen rekeningnummers (voor het herkennen van interne
 * overboekingen). Indelen, regels en budgetten doet de budget-app zelf; hier wordt niets
 * teruggeschreven. Beveiligd met een eigen gedeeld geheim (`RA_BUDGET_TOKEN`) in `X-Service-Token`;
 * zonder ingesteld geheim staat de ingang dicht. De frontend-nginx geeft `/api/v1/internal/`
 * niet door, dus dit is alleen binnen het cluster bereikbaar.
 */
@RestController
@RequestMapping("/api/v1/internal/banking/ledger")
class BankLedgerInternalController(
    private val bank: BankService,
    private val settings: BankSettings,
    @Value("\${RA_BUDGET_TOKEN:}") private val token: String,
) {
    /** Alle transacties vanaf [from] (jjjj-mm-dd); zonder [from] alles wat is opgeslagen. */
    @GetMapping
    fun ledger(@RequestHeader("X-Service-Token", required = false) header: String?,
        @RequestParam(required = false) from: String?): ResponseEntity<InternalLedger> {
        val valid = token.length >= 32 && header != null &&
            MessageDigest.isEqual(header.toByteArray(), token.toByteArray())
        if (!valid) throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid service token")
        if (!settings.configured) throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Bankkoppeling is nog niet ingesteld.")
        if (from != null && !from.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Gebruik een datum als 2026-01-31.")
        val connection = bank.connection(settings.owner)
        val accounts = connection.accounts.map { account ->
            val balance = connection.balances[account.id]
            InternalLedgerAccount(account.id, account.iban, account.name, balance?.amount, balance?.at?.toString())
        }
        val transactions = bank.allTransactions(settings.owner)
            .filter { from == null || it.date >= from }
            .sortedWith(compareBy<BankTransaction> { it.date }.thenBy { it.id })
            .map { InternalLedgerTransaction(it.id, it.accountId, it.date, it.amount, it.counterparty, it.counterpartyIban,
                it.description.take(1000), it.category.name, it.classificationSource) }
        val ownIbans = (bank.rules(settings.owner).ownIbans + connection.accounts.map { it.iban })
            .map(::normalizeIban).filter { it.isNotBlank() }.distinct()
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(InternalLedger(accounts, ownIbans, connection.lastSync?.toString(), transactions))
    }
}
