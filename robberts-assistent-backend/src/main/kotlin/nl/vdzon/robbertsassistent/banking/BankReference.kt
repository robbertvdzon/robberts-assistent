package nl.vdzon.robbertsassistent.banking

import java.math.BigDecimal

/** Referentiebedrag per maand voor een vergelijkbaar huishouden; null als de bron geen cijfer geeft. */
data class BankReferenceAmount(val modal: BigDecimal?, val high: BigDecimal?, val note: String = "")

/**
 * Vaste referentiecijfers. Alleen cijfers die letterlijk of met een eenvoudige omrekening uit een
 * openbare bron komen; een categorie zonder bruikbaar cijfer blijft leeg.
 */
object BankReference {
    const val SOURCE = "Nibud-voorbeeldbegrotingen voor een paar zonder thuiswonende kinderen. Modaal: 2019, samen bruto 55.000, " +
        "huurwoning (bedragen van toen, niet geïndexeerd). Ruim: november 2025, paar van 55, samen bruto 80.000, koopwoning. " +
        "Het zijn voorbeelden, geen gemiddelden, en de posten sluiten niet precies aan op onze categorieën."
    private fun amount(modal: Int, high: Int, note: String = "") = BankReferenceAmount(BigDecimal(modal), BigDecimal(high), note)
    private val amounts: Map<BankCategory, BankReferenceAmount> = mapOf(
        BankCategory.GROCERIES to amount(390, 520, "Voeding."),
        BankCategory.HOUSING to amount(912, 1795, "Huur of hypotheek, energie, water en telecom. Modaal is huur en inclusief lokale lasten; ruim is koop en zonder lokale lasten."),
        BankCategory.INSURANCE to amount(371, 485, "Inclusief zorgpremie."),
        BankCategory.TRANSPORT to amount(429, 555),
        BankCategory.HEALTH to amount(74, 75, "Alleen eigen zorgkosten; de premie staat bij verzekeringen."),
        BankCategory.CLOTHING to amount(145, 210),
        BankCategory.DIY to amount(37, 350, "Onderhoud huis en tuin; modaal is een huurwoning."),
        BankCategory.EXTRA to amount(575, 870, "Vrije tijd inclusief vakantie. Vergelijk met Overig / extra en Vakantie samen."),
    )
    fun of(category: BankCategory): BankReferenceAmount? = amounts[category]
}
