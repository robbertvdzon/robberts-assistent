import base64
import hashlib
import re
import unittest
from urllib.parse import parse_qs, urlsplit

from mcp.server.transport_security import TransportSecuritySettings
from starlette.testclient import TestClient

from oauth_server import make_server


class OAuthProbeTest(unittest.TestCase):
    base = "https://probe.example.test"
    redirect = "https://chatgpt.com/aip/probe-test/oauth/callback"
    verifier = "v" * 64

    def setUp(self):
        self.server, self.provider = make_server(self.base)
        app = self.server.streamable_http_app(stateless_http=True, json_response=True,
            transport_security=TransportSecuritySettings(allowed_hosts=["probe.example.test"], allowed_origins=[self.base]))
        self.client = TestClient(app, base_url=self.base)
        self.client.__enter__()

    def tearDown(self):
        self.client.__exit__(None, None, None)

    def register(self, method="none", redirect=None):
        r = self.client.post("/register", json={"client_name": "OAuth testclient",
            "redirect_uris": [redirect or self.redirect], "token_endpoint_auth_method": method,
            "grant_types": ["authorization_code", "refresh_token"], "response_types": ["code"], "scope": "probe:read"})
        self.assertEqual(201, r.status_code, r.text)
        return r.json()

    def authorize(self, client, **extra):
        challenge = base64.urlsafe_b64encode(hashlib.sha256(self.verifier.encode()).digest()).decode().rstrip("=")
        query = {"client_id": client["client_id"], "response_type": "code", "redirect_uri": self.redirect,
            "scope": "probe:read", "state": "test-state", "code_challenge": challenge,
            "code_challenge_method": "S256", "resource": self.base + "/mcp"}
        query.update(extra)
        return self.client.get("/authorize", params=query, follow_redirects=False)

    def code(self, client):
        authorize = self.authorize(client)
        self.assertIn(authorize.status_code, (302, 303), authorize.text)
        consent = self.client.get(authorize.headers["location"])
        self.assertEqual(200, consent.status_code)
        self.assertEqual("strict-origin-when-cross-origin", consent.headers["Referrer-Policy"])
        self.assertIn("form-action 'self' https://chatgpt.com https://chat.openai.com;", consent.headers["Content-Security-Policy"])
        hidden = dict(re.findall(r'name="(request|csrf)" value="([^"]+)"', consent.text))
        result = self.client.post("/consent", data=hidden | {"decision": "allow"},
            headers={"Origin": self.base}, follow_redirects=False)
        self.assertEqual(303, result.status_code, result.text)
        params = parse_qs(urlsplit(result.headers["location"]).query)
        self.assertEqual(["test-state"], params["state"])
        return params["code"][0]

    def token(self, client, code=None, **extra):
        data = {"client_id": client["client_id"], "grant_type": "authorization_code",
            "code": code or self.code(client), "redirect_uri": self.redirect, "code_verifier": self.verifier}
        if client.get("client_secret"):
            data["client_secret"] = client["client_secret"]
        data.update(extra)
        return self.client.post("/token", data=data)

    def mcp(self, token=None):
        headers = {"Accept": "application/json, text/event-stream", "MCP-Protocol-Version": "2025-06-18"}
        if token:
            headers["Authorization"] = "Bearer " + token
        return self.client.post("/mcp", headers=headers, json={"jsonrpc": "2.0", "id": 1, "method": "tools/list"})

    def test_metadata_and_anonymous_access_denied(self):
        resource = self.client.get("/.well-known/oauth-protected-resource/mcp")
        self.assertEqual(self.base + "/mcp", resource.json()["resource"])
        authorization = self.client.get("/.well-known/oauth-authorization-server")
        self.assertIn("S256", authorization.json()["code_challenge_methods_supported"])
        self.assertEqual(401, self.mcp().status_code)
        self.assertEqual(401, self.mcp("unknown-token").status_code)

    def test_full_pkce_flow_and_code_is_single_use(self):
        client = self.register()
        code = self.code(client)
        response = self.token(client, code)
        self.assertEqual(200, response.status_code, response.text)
        self.assertEqual("probe:read", response.json()["scope"])
        self.assertEqual(200, self.mcp(response.json()["access_token"]).status_code)
        self.assertEqual(400, self.token(client, code).status_code)

    def test_wrong_pkce_verifier_does_not_issue_token(self):
        client = self.register()
        response = self.token(client, self.code(client), code_verifier="wrong" * 16)
        self.assertEqual(400, response.status_code)
        self.assertEqual("invalid_grant", response.json()["error"])
        self.assertEqual({}, self.provider.access)

    def test_other_client_cannot_redeem_code(self):
        client, other = self.register(), self.register()
        response = self.token(other, self.code(client))
        self.assertEqual(400, response.status_code)
        self.assertEqual({}, self.provider.access)

    def test_scope_and_audience_expansion_rejected(self):
        client = self.register()
        response = self.authorize(client, resource="https://other.example/mcp")
        self.assertIn("invalid_target", response.text + response.headers.get("location", ""))
        response = self.authorize(client, scope="bank:read")
        self.assertIn("invalid_scope", response.text + response.headers.get("location", ""))
        self.assertEqual({}, self.provider.access)

    def test_untrusted_callback_rejected(self):
        response = self.client.post("/register", json={"redirect_uris": ["https://evil.example/callback"], "token_endpoint_auth_method": "none"})
        self.assertEqual(400, response.status_code)

    def test_consent_requires_matching_cookie_and_csrf(self):
        client = self.register()
        response = self.authorize(client)
        page = self.client.get(response.headers["location"])
        hidden = dict(re.findall(r'name="(request|csrf)" value="([^"]+)"', page.text))
        response = self.client.post("/consent", data=hidden | {"decision": "allow", "csrf": "wrong"}, headers={"Origin": self.base})
        self.assertEqual(403, response.status_code)
        response = self.client.post("/consent", data=hidden | {"decision": "allow"}, headers={"Origin": "https://evil.example"})
        self.assertEqual(403, response.status_code)

    def test_refresh_rotates_and_revocation_invalidates_both_tokens(self):
        client = self.register("client_secret_post")
        issued = self.token(client).json()
        response = self.client.post("/token", data={"client_id": client["client_id"],
            "client_secret": client["client_secret"], "grant_type": "refresh_token", "refresh_token": issued["refresh_token"]})
        self.assertEqual(200, response.status_code, response.text)
        renewed = response.json()
        self.assertNotEqual(issued["refresh_token"], renewed["refresh_token"])
        self.assertEqual(401, self.mcp(issued["access_token"]).status_code)
        self.assertEqual(200, self.mcp(renewed["access_token"]).status_code)
        response = self.client.post("/revoke", data={"client_id": client["client_id"],
            "client_secret": client["client_secret"], "token": renewed["refresh_token"]})
        self.assertEqual(200, response.status_code, response.text)
        self.assertEqual(401, self.mcp(renewed["access_token"]).status_code)

    def test_expired_code_and_access_token_are_rejected(self):
        client = self.register()
        code = self.code(client)
        self.provider.codes[self.provider.key(code)].expires_at = 1
        self.assertEqual(400, self.token(client, code).status_code)
        tokens = self.token(client).json()
        self.provider.access[self.provider.key(tokens["access_token"])].expires_at = 1
        self.assertEqual(401, self.mcp(tokens["access_token"]).status_code)

    def test_confidential_client_secret_is_checked(self):
        client = self.register("client_secret_post")
        code = self.code(client)
        self.assertEqual(401, self.token(client, code, client_secret="incorrect").status_code)
        self.assertEqual(200, self.token(client, code).status_code)


if __name__ == "__main__":
    unittest.main()
