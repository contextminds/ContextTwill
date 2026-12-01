"""Bounded HTTP reads; never replay a mutation after a lost response."""

import json
import time
from urllib.parse import quote

import requests


class Api:
    def __init__(self, context, session=None):
        self.context = context
        self.session = session or requests.Session()
        # Credentials and proxies must come only from explicit runtime inputs.
        self.session.trust_env = False

    def call(self, operation, *, actor="owner", path=None, params=None, data=None,
             json_body=None, raw=None, headers=None, files=None, expected=None,
             timeout=60, validate=True, refreshed=False, via_backend=False):
        c = self.context
        c.last_operation = operation
        contract, method, template, definition = c.contracts.operations[operation]
        route = template
        for key, value in (path or {}).items():
            route = route.replace("{" + key + "}", quote(str(value), safe=""))
        if "{" in route:
            raise ValueError("Missing route parameter for " + operation)
        if via_backend and contract != "openapi":
            raise ValueError("Direct backend diagnostics require a backend contract operation")
        base = c.backend if via_backend else c.url + ("/api" if contract == "openapi" else "")
        auth = {}
        if actor and actor in c.users and c.users[actor].get("token"):
            auth["Authorization"] = "Bearer " + c.users[actor]["token"]
        auth.update(headers or {})
        original_data = data
        if data is not None:
            data = [(k, json.dumps(v) if isinstance(v, (dict, list)) else
                     str(v).lower() if isinstance(v, bool) else str(v))
                    for k, values in data.items() for v in (values if isinstance(values, tuple) else (values,))]
        started = time.monotonic()
        try:
            response = self.session.request(method, base + route, params=params,
                data=raw if raw is not None else data, json=json_body, headers=auth,
                files=files, timeout=(10, timeout), allow_redirects=False, stream=True)
            # Limit both elapsed read time and buffered bytes. requests' read timeout
            # alone is an inactivity timeout and cannot bound a slowly dribbled body.
            content = bytearray()
            # These fixtures are deliberately small. Checking after each decoded
            # byte prevents a slowly filled large chunk from hiding the deadline.
            for chunk in response.iter_content(1):
                content.extend(chunk)
                if len(content) > 32 * 1024 * 1024 or time.monotonic() - started > timeout:
                    raise requests.Timeout("Response read budget exceeded")
            response._content = bytes(content)
            response._content_consumed = True
        except requests.RequestException:
            if method not in ("GET", "HEAD", "OPTIONS"):
                c.report.data.setdefault("unconfirmedMutations", []).append(operation)
                if operation in c.background_operations:
                    c.uncertain.add(operation)
            raise RuntimeError(operation + ": HTTP transport/read failure; request was not replayed") from None
        finally:
            if "response" in locals():
                response.close()
        if (response.status_code == 401 and actor in c.users and not refreshed and operation != "login"
                and (expected is None or 401 not in expected)):
            c.login(actor)
            return self.call(operation, actor=actor, path=path, params=params, data=original_data,
                raw=raw, json_body=json_body, headers=headers, files=files,
                expected=expected, timeout=timeout, validate=validate, refreshed=True, via_backend=via_backend)
        expected = expected if expected is not None else range(200, 300)
        if response.status_code not in expected:
            try:
                diagnostic = response.json()
            except ValueError:
                diagnostic = {"message": response.text[:2048]}
            c.report.log("http-error", operation=operation, status=response.status_code, response=diagnostic)
            if method not in ("GET", "HEAD", "OPTIONS") and operation in c.background_operations:
                try:
                    error_code = response.json().get("code")
                except (ValueError, AttributeError):
                    error_code = None
                if response.status_code in (502, 504) or error_code == "Timeout":
                    c.uncertain.add(operation + ": gateway/server timeout after submission")
            raise AssertionError(f"{operation}: HTTP {response.status_code}")
        if 200 <= response.status_code < 300:
            c.observed.add(operation)
            c.report.log("http", operation=operation, status=response.status_code,
                         elapsedSeconds=round(time.monotonic() - started, 3))
            if validate:
                try:
                    c.contracts.validate(operation, response)
                except AssertionError as error:
                    detail = {"operation": operation, "contractMismatch": str(error)}
                    if hasattr(error, "diagnostics"):
                        detail["diagnostics"] = error.diagnostics
                        c.report.log("contract-mismatch", operation=operation, diagnostics=error.diagnostics)
                    c.report.data["differences"].append(detail)
                    raise
        return response

    def secret_delete_user(self, email):
        c = self.context
        if email not in {u["email"] for u in c.users.values()}:
            raise ValueError("Account is outside this run's ledger")
        user = next(u for u in c.users.values() if u["email"] == email)
        if user.get("creation") in ("unconfirmed", "rejected"):
            raise ValueError("Account creation did not establish ownership")
        # Never hand this URL or a requests exception to a logger.
        route = c.backend + "/user/" + quote(c.secret, safe="") + "/" + quote(email, safe="")
        try:
            with self.session.delete(route, timeout=(10, 30), allow_redirects=False, stream=True) as response:
                if response.status_code not in (200, 204, 404):
                    raise RuntimeError("SecretService user deletion failed: HTTP " + str(response.status_code))
                status = response.status_code
        except requests.RequestException:
            raise RuntimeError("SecretService user deletion transport failure") from None
        if user.get("id") or user.get("token"):
            # A wrong secret also produces 404. Probe only this run's known
            # working credentials so a routing error cannot masquerade as cleanup.
            probe = self.call("login", actor=None, data={"email": email, "password": user["password"]},
                              expected=(200, 400, 401, 403, 404), validate=False)
            if probe.status_code == 200:
                try:
                    c.report.redactor.add(probe.json().get("token"))
                except (ValueError, AttributeError):
                    pass
                raise RuntimeError("Run-owned account still authenticates after SecretService cleanup")
        elif status == 404 and user.get("registered"):
            raise RuntimeError("Cannot confirm deletion of a registered account that never completed login")
