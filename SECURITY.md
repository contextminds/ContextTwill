# Security policy

ContextTwill stores organizations' documents and the credentials for the services it uses, so we take security reports seriously. Thank you for helping keep its users safe.

## Reporting a vulnerability

**Do not report security vulnerabilities in public issues, discussions or pull requests.**

Report them privately through GitHub: open the repository's **Security** tab and choose **Report a vulnerability**, or go directly to [the reporting form](https://github.com/contextminds/ContextTwill/security/advisories/new).

Please include:

- the affected service (for example `twill-api` or `twill-apache`) and the commit or version
- a description of the vulnerability and its impact
- steps to reproduce, or a proof of concept
- a suggested fix, if you have one

Do not include real credentials or other people's data in the report.

## What to expect

ContextTwill is maintained by a small team, and we handle reports on a best-effort basis:

- We aim to acknowledge your report within 5 business days.
- We will confirm whether we can reproduce the issue and keep you updated while we work on a fix.
- We will agree with you on when to publish details, normally after a fix is available.
- We will credit you in the published advisory, unless you prefer to stay anonymous.

We do not offer a bug bounty.

## Supported versions

Security fixes are made only on the latest commit of the `main` branch and in the latest release. Please check that the problem still exists there before reporting it.

## Scope

In scope: the code and configuration in this repository, including the services, Dockerfiles and `compose.yaml`.

Out of scope:

- vulnerabilities in third-party dependencies or base images that ContextTwill's own code does not make exploitable (please report those upstream)
- attacks that require existing control of the host, the Docker daemon or `local.env`
- problems caused by an operator weakening the default configuration
- denial of service by sending large volumes of traffic
- open account creation in the default configuration, the lack of LLM usage limits, unverified email addresses while email is disabled, and the `delete-test-user` endpoint, which are known limitations described below

## Running ContextTwill safely

**ContextTwill is currently meant to run only on trusted networks.** Run it behind a VPN or allow access only from selected IP addresses. Do not expose it to the public internet.

The reason is that, by default, anyone who can reach ContextTwill can create an account. Every account can use the LLM features, such as document ingestion and the assistant, without any usage limit. These calls use the AWS Bedrock or LiteLLM credentials in `local.env`, so they are billed to you. Turn on sign-up protection so that creating an account requires a master key or an invitation, as described in the [README](README.md#close-sign-up-after-creating-accounts-recommended). This reduces the risk, but it does not make ContextTwill safe to expose to the public internet.

Also:

- While email is disabled, ContextTwill cannot check who owns an email address. A workspace owner or admin who invites an address gets the link that sets its first password. Share invitation links privately, and enable email if you need addresses to be verified.
- `twill-apache` listens only on `127.0.0.1` by default. To make it reachable on your VPN or from allowed addresses, put a reverse proxy with TLS in front of it.
- Set up an [AWS Budgets](https://docs.aws.amazon.com/cost-management/latest/userguide/budgets-managing-costs.html) alert for the AWS account that pays for Bedrock, or a budget on your LiteLLM key, so unexpected usage gets noticed.
- `twill-api` has access to the Docker socket so it can start conversion containers, which gives it effective control of the host. Run ContextTwill on a dedicated host or VM.
- Keep `local.env` readable only by its owner (`chmod 600 local.env`), and give AWS credentials only the permissions the README lists.
- The backend has a legacy endpoint, `DELETE /api/delete-test-user`, that needs no login. It is protected only by a password hardcoded in `twill-api/api/src/main/scala/org/rknown/backend/api/service/SecretService.scala`, which is public in this repository. It can delete only the account registered as `test@contextminds.com`, if one exists. We recommend removing the route or changing its password before you build, as described in the [README](README.md#remove-the-test-user-endpoint-recommended).
