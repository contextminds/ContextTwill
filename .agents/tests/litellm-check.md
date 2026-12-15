# LiteLLM checks

What was checked with the pinned image, and the results. Repeat these when the version in
`override.litellm.yaml` changes.

**Image:** v1.112.2, `sha256:3c608333c550304e7fbfa2bcfc0cb9d6a901bba99d9b797d0ea1e3dcb268ed6f`
**Checked:** 2026-12-15, Docker in a Linux VM with 2 CPUs and 4 GiB of memory

| Check | Result |
| --- | --- |
| Signature, with the identity from [LiteLLM's documentation](https://docs.litellm.ai/docs/proxy/docker_image_security) | Valid (cosign 3.0.2, exact identity `BerriAI/project-releaser/.github/workflows/release.yml@refs/heads/main`) |
| Starts with the read-only, hardened configuration | Healthy in about 20 seconds |
| Key with two models and a monthly budget (`/key/generate`) | Works. The budget starts again on the first of the month |
| Another model with that key | Refused, HTTP 403 |
| Wrong key | Refused, HTTP 401 |
| Raising the limit (`/key/update`) | Works without a restart |
| Memory | 1.2 GiB of the 2 GiB limit, Postgres 67 MiB |
| Provider account without credits | HTTP 429, `credit_balance_exhausted`. OpenAI's model list still works |
| PDF question to `basic` (effort `low`) and `pro` (effort `high`), OpenAI's `gpt-6-luna` and `gpt-6-sol` | Both answer `Alice`, in 1 to 3 seconds |
| Spend recorded | Yes, after up to a minute. It still showed 0 after 12 seconds |
| Budget used up | The next request is refused, HTTP 422, `budget_exceeded` |
| Multi-step tool use, replayed the way Twill does it (`store: false`) | Three turns work with `pro` at `high` and `low` and with `basic` at `low`. Encrypted reasoning comes back without asking for it and is accepted |

To verify the signature:

```bash
cosign verify \
  --certificate-identity https://github.com/BerriAI/project-releaser/.github/workflows/release.yml@refs/heads/main \
  --certificate-oidc-issuer https://token.actions.githubusercontent.com \
  ghcr.io/berriai/litellm@sha256:3c608333c550304e7fbfa2bcfc0cb9d6a901bba99d9b797d0ea1e3dcb268ed6f
```
