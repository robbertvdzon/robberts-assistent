package nl.vdzon.robbertsassistent.auth

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.http.HttpServletResponse
import nl.vdzon.robbertsassistent.config.AppSecrets
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.*
import org.springframework.web.server.ResponseStatusException
import java.security.SecureRandom
import java.time.Clock
import java.time.Instant
import java.util.Base64

data class DesktopPairRequest(val deviceSecret: String)
data class DesktopApproveRequest(val code: String, val idToken: String = "")
data class DesktopKind(val kind: String = "chat")
data class DesktopPairStarted(val deviceSecret: String, val code: String, val expiresIn: Int = 600)

/** Kortlevende device-code-uitwisseling. Een code is niet de credential waarmee de CLI pollt. */
@Component
class DesktopPairing {
    private data class Pending(val code: String, val expiresAt: Instant, val scope: String, var session: LoginResponse? = null)
    private val pending = mutableMapOf<String, Pending>()
    private val random = SecureRandom()
    internal var clock: Clock = Clock.systemUTC()

    private fun secret(bytes: Int): String = ByteArray(bytes).also(random::nextBytes)
        .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
    private fun cleanup() { pending.entries.removeIf { !it.value.expiresAt.isAfter(clock.instant()) } }

    @Synchronized
    fun start(scope: String = "assistant-chat"): DesktopPairStarted {
        cleanup()
        if (pending.size >= 100) throw ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Probeer later opnieuw")
        val deviceSecret = secret(32)
        val code = secret(16)
        pending[deviceSecret] = Pending(code, clock.instant().plusSeconds(600), scope)
        return DesktopPairStarted(deviceSecret, code)
    }

    @Synchronized
    fun approve(code: String, session: (String) -> LoginResponse) {
        cleanup()
        val entry = pending.values.singleOrNull { it.code == code }
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Koppelverzoek verlopen of onbekend")
        if (entry.session != null) throw ResponseStatusException(HttpStatus.CONFLICT, "Al gekoppeld")
        entry.session = session(entry.scope)
    }

    @Synchronized fun scope(code: String): String {
        cleanup()
        return pending.values.singleOrNull { it.code == code }?.scope
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Koppelverzoek verlopen of onbekend")
    }

    @Synchronized
    fun poll(deviceSecret: String): LoginResponse? {
        cleanup()
        val entry = pending[deviceSecret]
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Koppelverzoek verlopen of onbekend")
        val session = entry.session ?: return null
        pending.remove(deviceSecret) // Credentials zijn slechts één keer op te halen.
        return session
    }
}

@RestController
class DesktopPairingController(
    private val pairing: DesktopPairing,
    private val auth: AuthService,
    private val secrets: AppSecrets,
    private val mapper: ObjectMapper,
) {
    private fun privateResponse(response: HttpServletResponse) {
        response.setHeader("Cache-Control", "no-store")
        response.setHeader("Referrer-Policy", "no-referrer")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("X-Content-Type-Options", "nosniff")
    }

    @PostMapping("/api/v1/auth/desktop-pair")
    fun start(response: HttpServletResponse, @RequestBody(required = false) body: DesktopKind? = null): DesktopPairStarted {
        privateResponse(response)
        val scope = when (body?.kind ?: "chat") {
            "chat" -> "assistant-chat"
            "assistant" -> "assistant-access"
            "worker" -> "desktop-worker"
            else -> throw ResponseStatusException(HttpStatus.BAD_REQUEST)
        }
        return pairing.start(scope)
    }

    @GetMapping("/api/v1/auth/desktop-pair/details")
    fun details(@RequestParam code: String, response: HttpServletResponse): Map<String, String> {
        privateResponse(response)
        return mapOf("scope" to pairing.scope(code))
    }

    @PostMapping("/api/v1/auth/desktop-pair/poll")
    fun poll(@RequestBody body: DesktopPairRequest, response: HttpServletResponse): Map<String, Any> {
        privateResponse(response)
        val session = pairing.poll(body.deviceSecret) ?: return mapOf("status" to "PENDING")
        return mapOf("status" to "CONNECTED", "token" to session.token)
    }

    @PostMapping("/api/v1/auth/desktop-pair/approve")
    fun approve(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestBody body: DesktopApproveRequest,
        response: HttpServletResponse,
    ): Map<String, Boolean> {
        privateResponse(response)
        // Alleen een normale gebruikerssessie of een echt geverifieerde Google-login kan koppelen.
        // Een chat-only desktopsessie kan dus geen nieuwe desktopsessies uitgeven.
        val identity = if (body.idToken.isNotBlank()) auth.loginWithGoogle(body.idToken).username
            else auth.requireAuthorization(authorization)
        pairing.approve(body.code) { scope -> auth.desktopSession(identity, scope) }
        return mapOf("connected" to true)
    }

    @GetMapping("/api/v1/auth/desktop-login", produces = ["text/html"])
    fun page(response: HttpServletResponse): String {
        privateResponse(response)
        val clientId = mapper.writeValueAsString(secrets.googleClientId).replace("<", "\\u003c")
        return """<!doctype html><html lang="nl"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width"><meta name="referrer" content="no-referrer">
<title>Laptop koppelen — Robberts assistent</title>
<style>body{font:18px system-ui;max-width:640px;margin:60px auto;padding:24px;color:#eee;background:#161616}button{padding:14px;font:inherit;cursor:pointer}code{overflow-wrap:anywhere}#status{white-space:pre-wrap}</style></head>
<body><main><h1>Laptop koppelen</h1>
<p id="permissions">De rechten van dit koppelverzoek worden opgehaald.</p>
<p>Controleer dat deze code ook in jouw terminal staat:</p><p><code id="code"></code></p>
<p>Start dit alleen als je zelf net het koppelcommando op je laptop hebt uitgevoerd.
De sessie geldt 30 dagen; het koppelverzoek verloopt na 10 minuten.</p>
<div id="google"></div><p><button id="approve" disabled>Deze laptop koppelen</button></p>
<p id="status" role="status">Bezig met laden…</p></main>
<script>
const code=new URLSearchParams(location.search).get('code')||'';
document.getElementById('code').textContent=code;
let idToken='';let session='';let validRequest=false;
fetch('/api/v1/auth/desktop-pair/details?'+new URLSearchParams({code})).then(async r=>{
 if(!r.ok)throw Error('Koppelverzoek verlopen. Start het commando opnieuw.');const data=await r.json();
 document.getElementById('permissions').textContent=data.scope==='desktop-worker'?
 'Deze Mac mag codeopdrachten voor jouw account ophalen en sessiestatus terugmelden. Geen toegang tot bankgegevens of andere applicatiegegevens.':data.scope==='assistant-access'?
 'Deze verbinding mag jouw gesprekken, bankgegevens en toegestane infrastructuurgegevens lezen en codeopdrachten voor Codex of Claude starten. Opdrachten kunnen wijzigingen uitvoeren. Bankgegevens wijzigen en beheer van applicatie-instellingen zijn uitgesloten.':
 'Deze verbinding mag assistentgesprekken lezen en berichten sturen. Berichten kunnen bestaande assistentacties uitvoeren. Geen rechtstreekse bank- of beheertoegang.';
 validRequest=true;button.disabled=!(session||idToken);
}).catch(e=>{status.textContent=e.message;button.disabled=true});
try{session=JSON.parse(localStorage.getItem('flutter.robberts_assistent_token')||'""')}catch(_){}
const status=document.getElementById('status');const button=document.getElementById('approve');
function googleReady(){if(!code){status.textContent='Start eerst het koppelcommando op je laptop.';return}
if(session){button.disabled=!validRequest;status.textContent='Je bent al aangemeld. Bevestig om deze laptop te koppelen.'}
else{status.textContent='Meld je aan met je gewone Google-account.'}
google.accounts.id.initialize({client_id:$clientId,callback:r=>{idToken=r.credential;session='';button.disabled=!validRequest;status.textContent='Google-login geslaagd. Bevestig nu de koppeling.'}});
google.accounts.id.renderButton(document.getElementById('google'),{theme:'outline',size:'large'});}
button.onclick=async()=>{button.disabled=true;try{
const headers={'Content-Type':'application/json'};if(session)headers.Authorization='Bearer '+session;
const result=await fetch('/api/v1/auth/desktop-pair/approve',{method:'POST',headers,body:JSON.stringify({code,idToken})});
if(!result.ok)throw new Error('Koppelen mislukt (HTTP '+result.status+'). Bij een verlopen sessie opnieuw via Google aanmelden; bij een verlopen code het commando opnieuw starten.');
status.textContent='Gekoppeld. De terminal haalt de sessie nu op. Je kunt dit venster sluiten.';
idToken='';session='';document.getElementById('google').hidden=true;
}catch(error){status.textContent=error.message;button.disabled=false}};
</script><script src="https://accounts.google.com/gsi/client" async defer onload="googleReady()" onerror="document.getElementById('status').textContent='Google-login kon niet laden. Probeer opnieuw.'"></script></body></html>"""
    }
}
