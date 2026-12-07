package nl.vdzon.robbertsassistent.mcp

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import nl.vdzon.robbertsassistent.banking.BankCategory
import nl.vdzon.robbertsassistent.banking.BankFlowService
import nl.vdzon.robbertsassistent.banking.BankForecastService
import nl.vdzon.robbertsassistent.banking.BankJustification
import nl.vdzon.robbertsassistent.banking.BankMailService
import nl.vdzon.robbertsassistent.banking.BankNeed
import nl.vdzon.robbertsassistent.banking.BankNeedRequest
import nl.vdzon.robbertsassistent.banking.BankReviewClassifyRequest
import nl.vdzon.robbertsassistent.banking.BankReviewRef
import nl.vdzon.robbertsassistent.banking.BankReviewScope
import nl.vdzon.robbertsassistent.banking.BankService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.time.YearMonth
import java.time.ZoneId

/**
 * Bankzaken zoals het scherm Bankzaken ze toont: categorieën over een periode, waar het geld heen
 * gaat, noodzaak of luxe, de saldoprognose en de maandmail. Alles komt uit de opgeslagen
 * administratie; er wordt niets bij de bank opgehaald en er start geen AI. Rekeningnummers gaan
 * niet mee naar buiten. Schrijven is alleen het eigen indelen en beoordelen, nooit een betaling.
 */
@Component
@ConditionalOnProperty(name = ["RA_MCP_ENABLED"], havingValue = "true")
class BankMcpTools(
    private val mapper: ObjectMapper,
    private val bank: BankService,
    private val flows: BankFlowService? = null,
    private val forecasts: BankForecastService? = null,
    private val mails: BankMailService? = null,
) : McpToolProvider {
    private val zone = ZoneId.of("Europe/Amsterdam")
    private val hidden = setOf("iban", "counterpartyIban", "targetIban")
    private val categories = BankCategory.entries.joinToString(", ") { "${it.name} = ${it.label}" }

    private fun text(description: String, max: Int = 200) = mapper.mcpString(description, max)
    private fun choice(description: String, values: List<String>) =
        text(description, 40).also { it.set<JsonNode>("enum", mapper.valueToTree(values)) }
    private fun month(description: String) = text("$description, JJJJ-MM", 7).put("pattern", "^\\d{4}-(0[1-9]|1[0-2])$")
    private fun category(skip: Set<BankCategory> = emptySet()) =
        choice("Categorie. $categories", BankCategory.entries.filter { it !in skip }.map { it.name })
    private fun hash(description: String) = text(description, 64).put("pattern", "^[a-f0-9]{64}$")

    private fun categoryOf(a: JsonNode) = BankCategory.valueOf(a.path("category").asText())
    /** Zonder periode: de vijf laatste afgesloten maanden, net als in de app. */
    private fun period(a: JsonNode): Pair<String, String> {
        val to = a.get("to")?.asText() ?: YearMonth.now(zone).minusMonths(1).toString()
        return (a.get("from")?.asText() ?: YearMonth.parse(to).minusMonths(4).toString()) to to
    }
    private fun scrub(node: JsonNode): JsonNode = node.also {
        if (it is ObjectNode) it.remove(hidden)
        it.forEach(::scrub)
    }
    private fun action(name: String, scope: String, description: String, schema: JsonNode, write: Boolean = false,
        available: () -> Boolean = { true }, perform: (JsonNode, String) -> Any?) =
        McpAction(name, scope, description, schema, write = write, available = available, execute = { a, identity ->
            val owner = bank.resolveOwner(identity)
            val tree = scrub(mapper.valueToTree(perform(a, owner)))
            if (tree is ObjectNode) {
                tree.put("lastSync", bank.connection(owner).lastSync?.toString())
                tree.put("note", "Alleen opgeslagen bankgegevens tot lastSync; latere betalingen ontbreken.")
            }
            McpOutput.text(mapper.writeValueAsString(tree))
        })

    override fun tools(): List<McpAction> = listOf(
        action("bank_period_overview", "bank:read",
            "Alle uitgavencategorieën over een periode: gemiddeld per maand, per maand apart, laagste, hoogste en typische maand, " +
                "het budget, de verdeling noodzaak/tussenin/luxe, het Nibud-referentiebedrag, de eigen toelichting en de bespaartips. " +
                "Zonder periode de vijf laatste afgesloten maanden; hooguit 60 maanden.",
            mapper.mcpSchema("from" to month("Eerste maand"), "to" to month("Laatste maand"))) { a, owner ->
            period(a).let { (from, to) -> bank.compare(owner, from, to) }
        },
        action("bank_category_period", "bank:read",
            "Eén categorie over een periode: totaal en per maand, de aanbieders met hun bedrag en label, de regels die boekingen " +
                "hier indelen, de herkomst van de indeling (RULE, USER, AI, AUTO) en de boekingen zelf (nieuwste eerst, hooguit " +
                "$MAX_ROWS). De ids, maanden en vendorKeys zijn te gebruiken in bank_transactions_move en bank_need_set. " +
                "Bedragen zijn netto uitgaven: positief is uitgegeven.",
            mapper.mcpSchema("category" to category(), "from" to month("Eerste maand"), "to" to month("Laatste maand"), required = listOf("category"))) { a, owner ->
            val (from, to) = period(a)
            val e = bank.explore(owner, categoryOf(a), from, to)
            mapOf("category" to e.category, "label" to e.label, "from" to e.from, "to" to e.to, "months" to e.months, "net" to e.net,
                "received" to e.received, "perMonth" to e.perMonth, "count" to e.count, "sources" to e.sources,
                "needTotals" to e.needTotals, "categoryNeed" to e.categoryNeed, "vendors" to e.vendors.take(MAX_ROWS), "rules" to e.rules,
                "transactions" to e.rows.take(MAX_ROWS).map { row ->
                    mapOf("id" to row.transaction.id, "month" to row.transaction.date.take(7), "date" to row.transaction.date,
                        "amount" to row.transaction.amount, "merchant" to row.merchant, "description" to row.transaction.description.take(300),
                        "vendorKey" to row.vendorKey, "source" to row.source, "canLearnMerchant" to row.canLearn,
                        "need" to row.need, "needSource" to row.needSource)
                }, "truncated" to (e.rows.size > MAX_ROWS))
        },
        action("bank_category_flow", "bank:read",
            "Waar het geld van één categorie heen gaat, over de twaalf laatste afgesloten maanden: vaste maandbedragen, " +
                "terugkerende wisselende posten, periodieke betalingen met de volgende verwachte maand, losse uitgaven, de " +
                "verwachting voor de komende zes maanden, budget, referentiebedrag en het laatst opgeslagen overzicht met tips. " +
                "Leest alleen; het overzicht wordt hier niet opnieuw geschreven.",
            mapper.mcpSchema("category" to category(setOf(BankCategory.INTERNAL, BankCategory.INCOME, BankCategory.REVIEW)), required = listOf("category")),
            available = { flows != null }) { a, owner -> flows!!.flow(owner, categoryOf(a)) },
        action("bank_forecast", "bank:read",
            "Saldoprognose per rekening en in totaal voor de komende dagen (standaard 90, 7 tot 400): verwacht saldo per dag, " +
                "het laagste punt, de datum waarop de buffer wordt geraakt, verwachte boekingen, vaste posten, afroomregels en " +
                "openstaande facturen. Een verwachting op basis van eerdere boekingen en de planning, geen zekerheid.",
            mapper.mcpSchema("days" to mapper.createObjectNode().put("type", "integer").put("minimum", 7).put("maximum", 400).put("description", "Aantal dagen vooruit")),
            available = { forecasts != null }) { a, owner ->
            val forecast = forecasts!!.forecast(owner, a.get("days")?.asInt() ?: 90)
            // Het verloop tot vandaag staat al in bank_transactions; hier gaat het om wat komt.
            mapper.valueToTree<ObjectNode>(forecast).apply {
                remove("totalHistory")
                path("accounts").forEach { (it as ObjectNode).remove("history") }
            }
        },
        action("bank_month_mails", "bank:read",
            "De maandmails over de bankzaken die klaarstaan (nieuwste eerst, hooguit zes), elk met uitgegeven tegen budget, de " +
                "categorieën, opvallende punten, de vooruitblik en de volledige tekst. Met month alleen die maand. Versturen bestaat niet.",
            mapper.mcpSchema("month" to month("Alleen deze maand")), available = { mails != null }) { a, owner ->
            val outbox = mails!!.outbox(owner)
            mapOf("recipients" to outbox.recipients,
                "mails" to outbox.mails.filter { a.get("month") == null || it.month == a.path("month").asText() }.take(6))
        },
        action("bank_needs", "bank:read",
            "De labels noodzaak (NECESSARY), tussenin (MIDDLE) en luxe (LUXURY) per categorie, per aanbieder (vendorKey) en per " +
                "losse boeking. Een label op een boeking gaat voor de aanbieder, de aanbieder voor de categorie.",
            mapper.mcpSchema()) { _, owner -> bank.needs(owner) },
        action("bank_transactions_move", "bank:write",
            "Verplaats op expliciet verzoek boekingen naar een andere categorie; geen betaling of bankopdracht. ONLY zet alleen " +
                "de gekozen boekingen vast. MERCHANT onthoudt de winkel als regel, ook voor latere boekingen; alle gekozen " +
                "boekingen moeten dan van dezelfde winkel zijn. TEXT maakt een regel op de opgegeven tekst. Gebruik month en id " +
                "uit bank_category_period. Het antwoord geeft het aantal geraakte boekingen.",
            mapper.mcpSchema("category" to category(setOf(BankCategory.REVIEW)),
                "scope" to choice("Bereik; standaard ONLY", BankReviewScope.entries.map { it.name }),
                "text" to text("Alleen bij TEXT: tekst van 3 tot 200 tekens waarop de regel zoekt", 200),
                "transactions" to mapper.createObjectNode().put("type", "array").put("minItems", 1).put("maxItems", 200).also {
                    it.set<JsonNode>("items", mapper.mcpSchema("month" to month("Maand van de boeking"), "id" to hash("Boeking-id"), required = listOf("month", "id")))
                }, required = listOf("category", "transactions")), write = true) { a, owner ->
            bank.move(owner, BankReviewClassifyRequest(categoryOf(a),
                a.get("scope")?.asText()?.let(BankReviewScope::valueOf) ?: BankReviewScope.ONLY,
                a.path("transactions").map { BankReviewRef(it.path("month").asText(), it.path("id").asText()) }, a.path("text").asText()))
        },
        action("bank_need_set", "bank:write",
            "Zet op expliciet verzoek het label noodzaak, tussenin of luxe op precies één categorie, aanbieder of boeking; " +
                "NONE haalt het eigen label weg, zodat het bovenliggende label weer geldt.",
            mapper.mcpSchema("need" to choice("Label", BankNeed.entries.map { it.name } + "NONE"),
                "category" to category(setOf(BankCategory.INTERNAL, BankCategory.INCOME, BankCategory.REVIEW)),
                "vendorKey" to hash("vendorKey uit bank_category_period"), "transactionId" to hash("Boeking-id"), required = listOf("need")).also {
                it.set<JsonNode>("oneOf", mapper.valueToTree(listOf("category", "vendorKey", "transactionId").map { key -> mapOf("required" to listOf(key)) }))
            }, write = true) { a, owner ->
            bank.saveNeed(owner, BankNeedRequest(a.path("need").asText().takeIf { it != "NONE" }?.let(BankNeed::valueOf),
                a.get("category")?.asText()?.let(BankCategory::valueOf), a.get("vendorKey")?.asText(), a.get("transactionId")?.asText()))
        },
        action("bank_category_note_set", "bank:write",
            "Leg op expliciet verzoek de eigen toelichting en het oordeel bij een categorie vast: CHOICE (bewuste keuze), LESS " +
                "(kan minder), MUST (moet) of leeg. Vervangt de vorige toelichting; lees die eerst met bank_period_overview.",
            mapper.mcpSchema("category" to category(), "note" to text("Toelichting", 2000),
                "verdict" to choice("Oordeel", listOf("", "CHOICE", "LESS", "MUST")), required = listOf("category", "note", "verdict")), write = true) { a, owner ->
            bank.saveJustification(owner, categoryOf(a), BankJustification(a.path("note").asText(), a.path("verdict").asText()))
            mapOf("saved" to true)
        },
        action("bank_tip_status_set", "bank:write",
            "Markeer op expliciet verzoek een bespaartip als overgenomen (ADOPTED), afgewezen (REJECTED) of weer open (NEW). " +
                "Het tip-id staat in bank_period_overview en bank_category_flow.",
            mapper.mcpSchema("category" to category(), "id" to text("Tip-id", 80).put("pattern", "^[a-zA-Z0-9-]{1,80}$"),
                "status" to choice("Status", listOf("NEW", "ADOPTED", "REJECTED")), required = listOf("category", "id", "status")), write = true) { a, owner ->
            bank.tipStatus(owner, categoryOf(a), a.path("id").asText(), a.path("status").asText())
            mapOf("saved" to true)
        },
    )

    private companion object {
        const val MAX_ROWS = 300
    }
}
