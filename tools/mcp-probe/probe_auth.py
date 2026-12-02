"""OAuth 2.1 smoke-test provider. Synthetic consent only; NOT a production identity provider."""
import hashlib
import secrets
import time
from urllib.parse import urlsplit

from mcp.server.auth.provider import (
    AccessToken, AuthorizationCode, AuthorizationParams, AuthorizeError,
    OAuthAuthorizationServerProvider, RefreshToken, RegistrationError, TokenError,
    construct_redirect_uri,
)
from mcp.shared.auth import OAuthClientInformationFull, OAuthToken

SCOPE = "probe:read"


class ProbeOAuth(OAuthAuthorizationServerProvider[AuthorizationCode, RefreshToken, AccessToken]):
    def __init__(self, base_url):
        self.base_url = base_url.rstrip("/")
        self.resource = self.base_url + "/mcp"
        self.clients = {}
        self.pending = {}
        self.codes = {}
        self.access = {}
        self.refresh = {}
        self.families = {}

    @staticmethod
    def key(token):
        return hashlib.sha256(token.encode()).hexdigest()

    def cleanup(self):
        now = time.time()
        self.pending = {k: v for k, v in self.pending.items() if v["expires"] > now}
        self.codes = {k: v for k, v in self.codes.items() if v.expires_at > now}
        self.access = {k: v for k, v in self.access.items() if v.expires_at > now}
        self.refresh = {k: v for k, v in self.refresh.items() if v.expires_at > now}
        self.families = {k: v for k, v in self.families.items() if k in self.access or k in self.refresh}

    async def get_client(self, client_id):
        return self.clients.get(client_id)

    async def register_client(self, client_info):
        if len(self.clients) >= 100:
            raise RegistrationError("invalid_client_metadata", "Test registration capacity reached")
        for uri in client_info.redirect_uris or []:
            parsed = urlsplit(str(uri))
            if (parsed.scheme != "https" or parsed.hostname not in {"chatgpt.com", "chat.openai.com"}
                    or parsed.port not in (None, 443) or parsed.username or parsed.fragment):
                raise RegistrationError("invalid_redirect_uri", "This probe accepts only ChatGPT HTTPS callbacks")
        if not client_info.redirect_uris:
            raise RegistrationError("invalid_redirect_uri", "A callback is required")
        self.clients[client_info.client_id] = client_info

    async def authorize(self, client, params: AuthorizationParams):
        self.cleanup()
        if params.resource not in (None, self.resource):
            raise AuthorizeError("invalid_target", "Wrong MCP resource")
        scopes = params.scopes or [SCOPE]
        if set(scopes) != {SCOPE}:
            raise AuthorizeError("invalid_scope", "Only the synthetic probe is available")
        if len(self.pending) >= 100:
            raise AuthorizeError("temporarily_unavailable", "Too many pending test grants")
        request_id = secrets.token_urlsafe(32)
        self.pending[request_id] = {"client_id": client.client_id, "params": params,
                                    "expires": time.time() + 300, "csrf": secrets.token_urlsafe(32)}
        return self.base_url + "/consent?request=" + request_id

    def finish(self, request_id, csrf, decision):
        self.cleanup()
        pending = self.pending.get(request_id)
        if not pending or not secrets.compare_digest(pending["csrf"], csrf):
            raise AuthorizeError("access_denied", "Test request expired or invalid")
        del self.pending[request_id]
        params = pending["params"]
        if decision != "allow":
            return construct_redirect_uri(str(params.redirect_uri), error="access_denied", state=params.state)
        code = secrets.token_urlsafe(32)
        self.codes[self.key(code)] = AuthorizationCode(
            code=code, scopes=[SCOPE], expires_at=time.time() + 120,
            client_id=pending["client_id"], code_challenge=params.code_challenge,
            redirect_uri=params.redirect_uri,
            redirect_uri_provided_explicitly=params.redirect_uri_provided_explicitly,
            resource=self.resource, subject="synthetic-probe-user",
        )
        return construct_redirect_uri(str(params.redirect_uri), code=code, state=params.state)

    async def load_authorization_code(self, client, authorization_code):
        self.cleanup()
        code = self.codes.get(self.key(authorization_code))
        return code if code and code.client_id == client.client_id else None

    def issue(self, client_id, scopes, family=None):
        self.cleanup()
        if len(self.access) + len(self.refresh) >= 1000:
            raise TokenError("invalid_grant", "Test token capacity reached")
        family = family or secrets.token_hex(16)
        access, refresh = secrets.token_urlsafe(32), secrets.token_urlsafe(32)
        self.access[self.key(access)] = AccessToken(token=access, client_id=client_id, scopes=scopes,
            expires_at=int(time.time()) + 900, resource=self.resource, subject="synthetic-probe-user")
        self.refresh[self.key(refresh)] = RefreshToken(token=refresh, client_id=client_id, scopes=scopes,
            expires_at=int(time.time()) + 3600, resource=self.resource, subject="synthetic-probe-user")
        self.families[self.key(access)] = self.families[self.key(refresh)] = family
        return OAuthToken(access_token=access, token_type="Bearer", expires_in=900,
                          refresh_token=refresh, scope=" ".join(scopes))

    async def exchange_authorization_code(self, client, authorization_code):
        code = self.codes.get(self.key(authorization_code.code))
        if not code or code.client_id != client.client_id or code.expires_at <= time.time():
            raise TokenError("invalid_grant", "Authorization code expired or already used")
        del self.codes[self.key(code.code)]
        return self.issue(client.client_id, code.scopes)

    async def load_refresh_token(self, client, refresh_token):
        self.cleanup()
        token = self.refresh.get(self.key(refresh_token))
        return token if token and token.client_id == client.client_id else None

    async def exchange_refresh_token(self, client, refresh_token, scopes):
        stored = self.refresh.get(self.key(refresh_token.token))
        if not stored or stored.client_id != client.client_id or stored.expires_at <= time.time():
            raise TokenError("invalid_grant", "Refresh token expired or already used")
        if not scopes or not set(scopes).issubset(stored.scopes):
            raise TokenError("invalid_scope", "Scope expansion is forbidden")
        family = self.families.get(self.key(stored.token))
        await self.revoke_token(stored)
        return self.issue(client.client_id, scopes, family)

    async def load_access_token(self, token):
        self.cleanup()
        return self.access.get(self.key(token))

    async def revoke_token(self, token):
        family = self.families.get(self.key(token.token))
        if family:
            for key, value in list(self.families.items()):
                if value == family:
                    self.access.pop(key, None)
                    self.refresh.pop(key, None)
                    self.families.pop(key, None)
