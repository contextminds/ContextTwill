# Phase 1: questions, preparation and checks

Create `~/twill-install/` (mode 700) on the computer you run on, and copy [answers.md](../templates/answers.md) into it. Look things up instead of asking where you can: the system you're on, the user's public address (`curl -s https://checkip.amazonaws.com`, on their computer, not on the server), and which apps are installed.

## The questions

Send them as one message, adapted to what you already know. Leave out nothing: a question kept for later will stop the installation halfway. **Write every answer to `answers.md` as soon as it arrives,** before you check anything, and the suggestion where the user accepted it. They may close this session while they create a key.

> I'll ask everything now, then install Twill on my own. Reply "defaults" to accept a suggestion.
>
> 1. **Where should Twill run?** On this computer (simplest, only you can use it), or on a server (reachable from anywhere you allow, and needed for ChatGPT and for claude.ai)? So far, these instructions have been tried for real only on an Ubuntu server, so on this computer a step may need fixing along the way. *Suggestion: this computer.*
>    For a server I need: how to log in over SSH (like `root@203.0.113.5`), its DNS name (like `twill.example.com`), and where on this computer the HTTPS certificate and its private key are.
> 2. **Who will use it?** For a server: the internet addresses of everyone who should get in. Yours is `<address>`. Does your hosting provider have a firewall, often called "security group"? If you don't know, I'll protect Twill on the server itself. *Suggestion: only you, protected on the server.*
> 3. **Which AI apps should be connected?** Codex, Claude Code, Claude (desktop or web), ChatGPT. *Suggestion: `<the app you run in>`.* ChatGPT needs a server and a Business, Enterprise or Edu plan. Which plan do you have?
> 4. **How should Twill reach an AI model?** Twill needs one, and its use costs money. I suggest installing LiteLLM next to Twill, with a key from OpenAI and a limit of $20 a month. Don't send me the key here: I'll prepare a file for it. A ChatGPT or Claude subscription doesn't include this; it needs an API account with credits. You can also use Anthropic or Google, a LiteLLM gateway you already have, or AWS Bedrock.
> 5. **May I do the following without asking again?** Install software with administrator rights, run two small paid tests (a few cents), add the Twill skill to Codex and Claude Code, and change Claude Desktop's configuration. *Suggestion: yes.*

How to handle the answers:

- **"defaults":** use all suggestions, including the permissions in question 5.
- **Some answers missing:** use the suggestions for those. Ask again only for what has none (for a server, the SSH login, the DNS name and the certificate files) and for the permissions in question 5. Silence isn't a yes to those.
- **ChatGPT on their own computer:** say that ChatGPT can't reach it, and let them choose a server or another app.
- **ChatGPT Plus, Pro or Free:** say now that custom connectors and skill uploads need a Business, Enterprise or Edu plan. Offer another app.
- **Claude on their own computer:** Claude Desktop works through a small bridge. claude.ai and the phone app don't.
- **No certificate yet:** continue without it, and say what that means: Twill runs, but only the server itself can reach it, and no AI app can connect until the certificate is there. HTTPS stays an open step.
- **Other people on a server:** each of them can look up their address at <https://checkip.amazonaws.com>.
- **LLM choices:** the models, prices and which providers are tested are in [twill-connect-llm](../../twill-connect-llm/SKILL.md#choose-the-connection).

## The preparation list

After the first checks, send one list with only the points that apply:

1. **The LLM key.** Open the `llm-credentials.env` you prepared for them (`open -t` on macOS, `xdg-open` on Linux, `notepad.exe` from WSL), and give its path too, where to create the key, and to add credits.
2. **The firewall,** if the provider has one: allow TCP 80 and 443 from the list below and nothing else. Keep port 22 as it is.
3. **Docker Desktop, Colima or OrbStack** on macOS and Windows: installed, running, with at least 8 GB of memory.
4. **Commands that need their password.** If `sudo -n true` fails on the target, give them one block to paste into a terminal there. It contains everything in [platforms.md](platforms.md) for their system that uses `sudo`, including the `docker` group, and the address filter if it's needed (copy `twill-firewall.service` to the server's `/tmp` first). Nothing later needs `sudo`. Never ask for the password itself. Afterwards, check the results instead of `sudo`: `docker run --rm hello-world`, `sysctl -n vm.max_map_count`, `systemctl is-active twill-firewall`.
5. **Approval for your commands.** If your own app asks before running commands, name the kinds you'll need (`docker`, `git`, `ssh`, `scp`, `curl`), so they can allow them for this session. Otherwise you'll wait for a click while they're away.
6. **Anything the checks found,** with the fix.

Ask them to reply "done". Then check again.

## Checks

All of these only read. Run those that apply.

**Target**

- Login: `ssh -o BatchMode=yes <ssh> true`. If it says `Host key verification failed`, the user connects once by hand (`ssh <ssh>`) and confirms the server's fingerprint. If it says `Permission denied`, they set up a key, which asks for the server's password one last time: `ssh-keygen -t ed25519` if they have none, then `ssh-copy-id <ssh>`. Administrator rights: `sudo -n true`, not needed as root.
- System: `uname -sm` and `/etc/os-release`. At least 8 GB of memory (`free -g`, where 7 is fine because it rounds down; on macOS and Windows `docker info --format '{{.MemTotal}}'`) and 30 GB of free disk.
- Docker, if installed: `docker version`, `docker compose version`, `docker buildx version`.
- An earlier installation: a `ContextTwill` folder, or `docker ps -a --filter name=twill`. If there is one, ask in the preparation list whether to update it (suggested, it keeps their data) or replace it with an empty one. This one needs a clear answer, not "defaults". Replacing means stopping it and moving its folder aside, never deleting it.
- Free ports: 80 (or `http_port`), on a server also 443, and 4000 unless they use their own LiteLLM. Run this on the target for each: `curl -s -o /dev/null -m 3 http://127.0.0.1:80/; echo $?`. `7` means free, anything else means taken.
  - **80 is taken on their own computer:** suggest 8080, check that it's free, and write `http_port: 8080` and `origin: http://localhost:8080`.
  - **80 or 443 is taken on a server:** find out by what (`sudo ss -ltnp`) and ask. Twill needs both, so that program has to move, or Twill needs another server. Don't stop it yourself.
  - **4000 is taken:** use another port for LiteLLM's admin page. Change only the first number in `127.0.0.1:4000:4000` in `compose.override.yaml`, and use that port for every `127.0.0.1:4000` in the LLM skill.

**DNS and certificate,** for a server

- `dig +short <hostname>` gives the server's public address. A name with an IPv6 address (`dig +short AAAA`) is a problem: Twill is published on IPv4 only, so that entry has to go.
- The certificate covers the name: `openssl x509 -in <certificate> -noout -text | grep -A1 'Subject Alternative Name'` lists `<hostname>` or a wildcard for its domain (`*.example.com` covers `twill.example.com`, but not `a.twill.example.com`).
- It's valid for at least another week: `openssl x509 -in <certificate> -noout -checkend 604800`. Note the end date for the summary.
- It's the full chain: `grep -c 'BEGIN CERTIFICATE' <certificate>` is 2 or more. If it's 1, ask for the "full chain" file from whoever issued it. If they have the "intermediate" file separately, put both into a new file, theirs first.
- The key has no passphrase: `openssl pkey -in <key> -passin pass: -noout`. If this fails, the user runs `(umask 077; openssl pkey -in <key> -out <key>.nopass)`, types the passphrase into the terminal, and you use the new file. Delete it from their computer once it's on the server, and say so.
- They belong together, and any file the user replaces goes through all these checks again: `openssl x509 -in <certificate> -noout -pubkey` and `openssl pkey -in <key> -pubout` print the same.

**Reachability,** for a server with a provider firewall, from the user's computer

- `curl -s -o /dev/null -m 5 http://<hostname>:443/; echo $?`, and the same for 80. `7` (refused) is right at this point: the firewall lets you through and nothing is listening yet. `28` (timeout) means a firewall still blocks it: the provider's, or one on the server itself such as `ufw`, which then doesn't matter for Twill. Check `sudo ufw status` before you send the user back to their provider.

**LLM key**

- As in [providers.md](../../twill-connect-llm/references/providers.md#check-the-key), including the tiny paid request. If the account has no credits, this is the moment to say so. Write the two models to `llm_basic_model` and `llm_pro_model`.

## Who may reach a server

Twill must not be open to the whole internet ([SECURITY.md](../../../../SECURITY.md#running-contexttwill-safely)). The list is:

- the user's address and those of the others they named;
- for Claude (desktop or web): `160.79.104.0/21` and `153.61.208.0/20` ([Anthropic's list](https://platform.claude.com/docs/en/api/ip-addresses));
- for ChatGPT: every `ipv4Prefix` in <https://openai.com/chatgpt-connectors.json>. It changes, so it needs refreshing.

**Build the whole list now,** from the apps in `apps`, and write it to `allow_ips`. The app addresses are easy to forget, and then Claude or ChatGPT can't connect at the very end. Write `provider` or `server` to `firewall`. If there is no provider firewall, you set up the same filter on the server itself in phase 2, and the user has nothing to do. If they want Twill open to everyone, explain SECURITY.md's warning and leave that decision and change to them.

Home internet addresses change. Tell them in the closing summary how to update the list.
