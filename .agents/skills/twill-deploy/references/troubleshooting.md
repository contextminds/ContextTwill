# When something fails

Look at the service that failed first: `docker compose --env-file local.env ps -a`, then `docker compose --env-file local.env logs --tail 100 <service>`. Don't paste logs into the chat without checking them for keys.

| What you see | Cause | Fix |
| --- | --- | --- |
| `dependency failed to start: container …-twill-opensearch-1 is unhealthy`, and `AccessDeniedException` in its log | On Linux, OpenSearch can't write its folder | `docker run --rm -v "$PWD/data/opensearch:/d" alpine chown -R 1000:1000 /d`, then `up -d` again |
| OpenSearch log: `max virtual memory areas vm.max_map_count [65530] is too low` | The kernel setting is missing | "The kernel setting" in [platforms.md](platforms.md) |
| `compose build requires buildx 0.17.0 or later` | Old buildx | [platforms.md](platforms.md) |
| `'compose' is not a docker command` | Compose isn't installed | [platforms.md](platforms.md) |
| `permission denied` on `/var/run/docker.sock` | The user isn't in the `docker` group yet, or it's an old login | "Using Docker without `sudo`" in [platforms.md](platforms.md) |
| `twill-api` restarts; log: `protected-operations.master-key must be nonblank` | `TWILL_PROTECTED_OPERATIONS_MASTER_KEY` is empty | Generate one with `openssl rand -hex 32` and start again |
| `password authentication failed for user "cm"` | `local.env` has another database password than the one `data/postgresql` was created with | Put the old password back. If it's lost: `docker compose --env-file local.env exec twill-postgresql psql -U cm -d cm`, then `\password cm` with the value from `local.env` |
| LiteLLM can't log in to `litellm-db` | The same, for `data/litellm/litellm-db.env` | Put the old values back |
| `bind source path does not exist: …/data/apache/tls.conf` | HTTPS files are missing | [https.md](https.md) |
| `port is already allocated` or `address already in use` | Another program uses the port | `ss -ltnp` shows which. Don't stop it. On the user's own computer, use another port. On a server, ask |
| An AI app is sent to `https://<hostname>:80` when signing in | `MCP_OAUTH_PUBLIC_ORIGIN` is missing | [https.md](https.md), step 3 |
| Only some people can't open the page | Their address isn't on the list, or it changed | "Later" in [https.md](https.md) |
| `LiteLLM Responses request failed (HTTP 422)` | The monthly limit is reached (`budget_exceeded`) | Raise it, or wait for the first of the month: [twill-connect-llm](../../twill-connect-llm/SKILL.md#change-something-later) |
| `… (HTTP 429)` | The provider's account has no credits, or too many requests | Add credits at the provider |
| `… (HTTP 401)` | Twill's key or the provider's key is wrong | The table under "Quick check" in [twill-connect-llm](../../twill-connect-llm/SKILL.md#quick-check) |
| Searching and saving fail after the disk was nearly full; `read-only-allow-delete` in OpenSearch's log | OpenSearch protects itself above 95% disk use | Free some space. It unlocks by itself below that |
