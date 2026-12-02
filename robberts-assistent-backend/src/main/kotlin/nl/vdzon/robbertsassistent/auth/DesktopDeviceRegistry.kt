package nl.vdzon.robbertsassistent.auth

/** Auth kent alleen deze poort; opslag mag geen afhankelijkheidscyclus met auth creëren. */
interface DesktopDeviceRegistry {
    fun register(token: String, identity: String, scope: String)
    fun accepts(token: String): Boolean
}
