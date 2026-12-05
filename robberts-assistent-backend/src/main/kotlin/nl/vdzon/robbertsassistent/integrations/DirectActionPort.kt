package nl.vdzon.robbertsassistent.integrations

/** Dezelfde getypeerde applicatieacties voor de eigen app-chat; geen tweede AI-router. */
interface DirectActionPort {
    fun catalog(domain: String?): Any
    fun execute(identity: String, name: String, arguments: Map<String, Any?>): Any
}
