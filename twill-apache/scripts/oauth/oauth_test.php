<?php

require_once __DIR__ . '/../settings.php';
require_once __DIR__ . '/oauth-http.php';

twillOAuthServe($settings, static function (string $origin): void {
    twillOAuthMethod(['GET']);
    $nonce = twillOAuthRandomId();
    header('Content-Type: text/html; charset=utf-8');
    header("Content-Security-Policy: default-src 'none'; script-src 'nonce-$nonce'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'");
    $mcpUrl = htmlspecialchars($origin . TWILL_OAUTH_MCP_PATH, ENT_QUOTES, 'UTF-8');
    ?>
<!doctype html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>Twill MCP OAuth test</title>
</head>
<body data-mcp-url="<?= $mcpUrl ?>">
    <main>
        <h1>Twill MCP OAuth test</h1>
        <p>Test OAuth discovery, client registration, Twill consent, and access token issuance and revocation.</p>
        <button type="button" id="start" disabled>Start OAuth test</button>
        <p id="status" role="status">Loading the OAuth test client…</p>
        <details id="result" hidden>
            <summary>Show access token</summary>
            <label for="token">Access token</label>
            <textarea id="token" rows="3" cols="48" readonly spellcheck="false" autocomplete="off"></textarea>
        </details>
        <fieldset id="token-actions" hidden disabled>
            <legend>Access token actions</legend>
            <button type="button" id="test-token">Test access token</button>
            <button type="button" id="logout">Log out</button>
        </fieldset>
        <pre id="user-details" hidden></pre>
        <noscript>Enable JavaScript to run the OAuth test.</noscript>
    </main>
    <script type="module" nonce="<?= $nonce ?>">
        const mcp = new URL(document.body.dataset.mcpUrl);
        const redirect = new URL('/scripts/oauth/oauth_test.php', mcp.origin);
        const storageKey = 'twill-mcp-oauth-test';
        const start = document.getElementById('start');
        const status = document.getElementById('status');
        const result = document.getElementById('result');
        const token = document.getElementById('token');
        const tokenActions = document.getElementById('token-actions');
        const testToken = document.getElementById('test-token');
        const logout = document.getElementById('logout');
        const userDetails = document.getElementById('user-details');

        function sameOriginUrl(value) {
            const url = new URL(value);
            if (url.origin !== mcp.origin || url.username || url.password || url.hash) {
                throw new Error('Discovery returned an invalid or cross-origin URL.');
            }
            return url;
        }

        async function requestJson(step, url, options = {}) {
            status.textContent = step + '…';
            const response = await fetch(sameOriginUrl(url), {
                cache: 'no-store', credentials: 'omit', redirect: 'error', ...options,
            });
            const type = response.headers.get('Content-Type') || '';
            if (!type.toLowerCase().startsWith('application/json')) {
                throw new Error(`${step} returned HTTP ${response.status}; expected JSON.`);
            }
            const payload = await response.json();
            if (!response.ok) {
                throw new Error(`${step} failed (HTTP ${response.status}): ${payload.error_description || payload.error || 'Unknown error'}`);
            }
            return payload;
        }

        async function runTokenAction(path) {
            start.disabled = true;
            tokenActions.disabled = true;
            userDetails.hidden = true;
            userDetails.textContent = '';
            status.textContent = `Calling GET ${path}…`;
            try {
                const response = await fetch(new URL(path, mcp.origin), {
                    method: 'GET', cache: 'no-store', credentials: 'omit', redirect: 'error',
                    headers: { Authorization: `Bearer ${token.value}` },
                    signal: AbortSignal.timeout(15000),
                });
                if (response.headers.get('X-Twill-Served-From') === 'cache') {
                    throw new Error('The backend is unreachable. Try again to get a fresh response.');
                }
                const summary = `GET ${path} returned HTTP ${response.status}.`;
                status.textContent = summary;
                if (path === '/api/user' && response.ok) {
                    userDetails.textContent = JSON.stringify(await response.json(), null, 2);
                    userDetails.hidden = false;
                } else if (path === '/api/user' && response.status === 401) {
                    status.textContent = `${summary} The access token was rejected.`;
                } else if (path === '/api/logout' && response.ok) {
                    logout.disabled = true;
                    status.textContent = `${summary} Test the same access token again to confirm revocation.`;
                }
            } catch (error) {
                status.textContent = `GET ${path} failed: ${error.message}`;
            } finally {
                tokenActions.disabled = false;
                start.disabled = false;
            }
        }

        function base64url(bytes) {
            return btoa(String.fromCharCode(...bytes)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
        }

        async function authorize() {
            start.disabled = true;
            result.hidden = true;
            result.open = false;
            token.value = '';
            tokenActions.hidden = true;
            tokenActions.disabled = true;
            userDetails.hidden = true;
            userDetails.textContent = '';
            sessionStorage.removeItem(storageKey);
            status.textContent = 'Discovering OAuth from the MCP endpoint…';
            const response = await fetch(mcp, { cache: 'no-store', credentials: 'omit', redirect: 'error' });
            const challenge = response.headers.get('WWW-Authenticate') || '';
            const resourceMetadata = challenge.match(/\bresource_metadata="([^"]+)"/i);
            if (response.status !== 401 || !resourceMetadata) {
                throw new Error('The MCP endpoint did not return an HTTP 401 OAuth discovery challenge.');
            }

            const resource = await requestJson('Loading protected resource metadata', resourceMetadata[1]);
            if (resource.resource !== mcp.href || !resource.authorization_servers?.includes(mcp.origin)) {
                throw new Error('Protected resource metadata does not identify this MCP endpoint and authorization server.');
            }
            const endpoints = await requestJson('Loading authorization server metadata', `${mcp.origin}/.well-known/oauth-authorization-server`);
            if (endpoints.issuer !== mcp.origin || !endpoints.code_challenge_methods_supported?.includes('S256')) {
                throw new Error('Authorization server metadata does not advertise the expected issuer and PKCE S256.');
            }
            const authorization = sameOriginUrl(endpoints.authorization_endpoint);
            const tokenEndpoint = sameOriginUrl(endpoints.token_endpoint);
            const client = await requestJson('Registering the test client', endpoints.registration_endpoint, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    client_name: 'Twill MCP OAuth test',
                    redirect_uris: [redirect.href],
                    token_endpoint_auth_method: 'none',
                    grant_types: ['authorization_code'],
                    response_types: ['code'],
                }),
            });
            if (typeof client.client_id !== 'string' || !client.client_id) {
                throw new Error('Client registration did not return a client ID.');
            }

            const verifier = base64url(crypto.getRandomValues(new Uint8Array(32)));
            const state = base64url(crypto.getRandomValues(new Uint8Array(32)));
            const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(verifier));
            sessionStorage.setItem(storageKey, JSON.stringify({ state, verifier, clientId: client.client_id, tokenEndpoint: tokenEndpoint.href }));
            authorization.search = new URLSearchParams({
                client_id: client.client_id, redirect_uri: redirect.href, response_type: 'code',
                code_challenge_method: 'S256', code_challenge: base64url(new Uint8Array(digest)),
                resource: mcp.href, state,
            }).toString();
            status.textContent = 'Opening Twill consent…';
            window.location.assign(authorization);
        }

        async function complete(query) {
            window.history.replaceState(null, '', redirect.pathname);
            const pending = sessionStorage.getItem(storageKey);
            sessionStorage.removeItem(storageKey);
            const request = pending ? JSON.parse(pending) : null;
            if (!request?.state || query.getAll('state').length !== 1 || query.get('state') !== request.state) {
                throw new Error('OAuth state did not match. Start the test again in this tab.');
            }
            if (query.has('error')) {
                throw new Error(`Authorization ended with ${query.get('error')}.`);
            }
            if (query.getAll('code').length !== 1 || !query.get('code')) {
                throw new Error('Twill did not return an authorization code.');
            }

            const issued = await requestJson('Exchanging the authorization code', request.tokenEndpoint, {
                method: 'POST',
                body: new URLSearchParams({
                    grant_type: 'authorization_code', client_id: request.clientId, code: query.get('code'),
                    redirect_uri: redirect.href, code_verifier: request.verifier, resource: mcp.href,
                }),
            });
            if (!issued.access_token || typeof issued.access_token !== 'string' || issued.token_type?.toLowerCase() !== 'bearer') {
                throw new Error('The token endpoint did not return a bearer access token.');
            }
            token.value = issued.access_token;
            result.hidden = false;
            tokenActions.hidden = false;
            tokenActions.disabled = false;
            logout.disabled = false;
            status.textContent = `Access token issued. Lifetime: ${issued.expires_in} seconds.`;
        }

        function showError(error) {
            status.textContent = error.message;
            start.disabled = false;
        }

        if (window.location.origin !== mcp.origin || !crypto.subtle) {
            status.textContent = `Open this page at ${redirect.href} to start the OAuth test.`;
        } else {
            start.addEventListener('click', () => authorize().catch(showError));
            testToken.addEventListener('click', () => runTokenAction('/api/user'));
            logout.addEventListener('click', () => runTokenAction('/api/logout'));
            const query = new URLSearchParams(window.location.search);
            if (query.has('code') || query.has('error') || query.has('state')) {
                complete(query).catch(showError).finally(() => { start.disabled = false; });
            } else {
                status.textContent = 'Ready to start. You will return here after the Twill consent step.';
                start.disabled = false;
            }
        }
    </script>
</body>
</html>
    <?php
});
