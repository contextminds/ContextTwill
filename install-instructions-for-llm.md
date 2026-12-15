# Install ContextTwill for the user

These instructions are for an AI agent that can run commands, such as Codex or Claude Code. The person you're working for may not be technical.

**What you'll do:** install ContextTwill (Twill) on the user's computer or on a server, connect it to an AI model, help the user create their account, and connect their AI apps to it. You ask everything at the start, work on your own for about 30 minutes, and finish together with the user.

**What the user needs:**

- An API key from an LLM provider, such as OpenAI, with credits. A ChatGPT or Claude subscription doesn't include one. Twill has no spending limit of its own, so the default setup adds a monthly one.
- For their own computer: Docker, with 8 GB of memory for it.
- For a server: Linux with 8 GB of memory, SSH access, a DNS name and an HTTPS certificate for it.

## Ground rules

1. **Never ask for passwords or keys in the chat, and never show them.** The user types them into files you prepare.
2. **Ask everything at the start,** in one message. Then work without interrupting.
3. **Say what you're doing** in a short sentence as you go, without waiting for a reply.
4. **Stop and ask** when something fails that the instructions don't cover, or when you would delete, overwrite or pay for something the user didn't agree to.
5. **Keep a log** in `~/twill-install/answers.md`, without secrets, so a new session can continue.

## Start

1. Look for `~/twill-install/answers.md`. If it exists, an earlier installation was started: tell the user and continue from it.
2. If you don't have Twill's code yet, get it on the computer you run on. If `~/ContextTwill` already exists, leave it as it is and use another folder for now:

   ```bash
   git clone https://github.com/contextminds/ContextTwill.git ~/ContextTwill
   ```

3. Read `.agents/skills/twill-deploy/SKILL.md` in that folder and follow it, even if your app doesn't load skills by itself. It tells you when to use the other three: `twill-connect-llm`, `twill-first-setup` and `twill-connect-apps`.

Your first message to the user is the list of questions in `.agents/skills/twill-deploy/references/interview.md`.
