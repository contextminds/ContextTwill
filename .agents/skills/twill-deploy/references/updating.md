# Update an existing Twill

Run everything in Twill's folder on the target. Write each finished step to `answers.md`, as during an installation. If there is no `answers.md`, create it from the [template](../templates/answers.md) and fill in what you can find out yourself.

1. **Back up first,** as the README's [Backups](../../../../README.md#backups) section describes. Don't continue without one unless the user says so.

2. **Get the new code.** The removed test endpoint is a local change, so put it back first:

   ```bash
   git apply -R .agents/skills/twill-deploy/templates/remove-delete-test-user.patch
   git status --short
   ```

   If an older installation doesn't have this patch file, use `git checkout -- twill-api/api/src/main/scala/org/rknown/backend/api/service/SecretService.scala` instead. `git status` must now list nothing. If it lists other files, someone changed Twill here: show the user the list and ask before going on.

   ```bash
   git pull --ff-only
   ```

3. **Check sign-up protection.** Installations from before December 2026 don't have it, and stay open until it's added:

   ```bash
   grep -q '^TWILL_PROTECTED_OPERATIONS_SIGN_UP=true' local.env ||
     { printf '%s\n' '' 'TWILL_PROTECTED_OPERATIONS_SIGN_UP=true' "TWILL_PROTECTED_OPERATIONS_MASTER_KEY=$(openssl rand -hex 32)" >> local.env; echo "added: sign-up was open"; }
   ```

   If it prints `added: sign-up was open`, tell the user that until now anyone who could reach Twill could create an account. List the accounts and ask whether they know all of them:

   ```bash
   docker compose --env-file local.env exec -T twill-postgresql psql -U cm -d cm -c 'select email from core."user"' < /dev/null
   ```

   After the update, give them the new master key as in [twill-first-setup](../../twill-first-setup/SKILL.md), step 1.

4. **Take over the new LiteLLM version,** if LiteLLM runs next to Twill. The update may name a newer one, with security fixes:

   ```bash
   new=$(grep -o 'ghcr.io/berriai/litellm:[^ "]*' .agents/skills/twill-connect-llm/templates/override.litellm.yaml)
   sed -i.bak "s|ghcr.io/berriai/litellm:[^ \"]*|$new|" compose.override.yaml && rm compose.override.yaml.bak
   grep -c "$new" compose.override.yaml
   ```

   It must print `1`. If it prints `0`, the image line looks different: replace it by hand. If the old one was `latest`, `main-latest`, `main-stable` or version 1.107.0, it may have been the version that stole API keys in October 2026 ([LiteLLM's report](https://docs.litellm.ai/blog/security-incident-oct-21-2026)). Tell the user, and have them replace the provider key as described in [twill-connect-llm](../../twill-connect-llm/SKILL.md#change-something-later).

   Then compare the rest of `compose.override.yaml` with the two templates, [override.server.yaml](../templates/override.server.yaml) and [override.litellm.yaml](../../twill-connect-llm/templates/override.litellm.yaml), and take over what changed.

5. **On a server,** generate `data/apache/tls.conf` again, as in [https.md](https.md), step 2.

6. Continue in [twill-deploy](../SKILL.md) with step 4 (remove the test endpoint and build), step 7 (start) and step 8 (check). Never generate a new `local.env`.
