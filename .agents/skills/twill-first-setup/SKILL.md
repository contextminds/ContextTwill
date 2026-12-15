---
name: twill-first-setup
description: Use right after ContextTwill (Twill) is installed, to create the first account and workspace, to find the master key for signing up, to get a workspace's ID, or to invite other people to a Twill installation.
---

# First account and workspace

The user does this part in their browser. Take `origin`, `target`, `ssh`, `checkout_dir` and `apps` from `~/twill-install/answers.md`. If there is no such file, ask for the address Twill runs at.

## 1. Make the master key available

Creating an account needs the master key that was generated during the installation. Never show it in the chat.

- **Server:** copy it to a private file on the user's computer:

  ```bash
  umask 077
  ssh <ssh> "sed -n 's/^TWILL_PROTECTED_OPERATIONS_MASTER_KEY=//p' <checkout_dir>/local.env" > ~/twill-install/master-key.txt
  ```

- **Own computer:** the same `sed` command without `ssh`.

Open the file for them if you can (`open -t` on macOS, `xdg-open` on Linux), or tell them its path.

## 2. One message with everything to do

Send this as one message, with the real addresses filled in:

> Twill is running. Four steps in your browser, about three minutes:
>
> 1. **Save the master key.** It's in `~/twill-install/master-key.txt`. Put it in your password manager. Anyone who has it can create an account in your Twill.
> 2. **Sign up** at `<origin>/register` with your email address, a password and the master key. Twill sends no email, so the account works right away.
> 3. **Create a workspace** and choose the **Personal** template. A workspace holds one separate body of knowledge.
> 4. **Copy the address** of the open workspace from your browser and paste it here. Tell me too that you've saved the master key, so I can delete the file, and which template you chose if it wasn't Personal.

Other templates work with AI apps too. Only the Personal one comes with an assistant skill written for it.

If the user runs Twill on a server without HTTPS yet, they first open a tunnel and use `http://localhost:8080` as the address: `ssh -L 8080:127.0.0.1:80 <ssh>`. Signing up works this way. Connecting apps has to wait for HTTPS ("Adding HTTPS" in [https.md](../twill-deploy/references/https.md)).

## 3. Take the workspace ID

In `https://twill.example.com/w/a1B2c3/projects`, the ID is `a1B2c3`: the part after `/w/`. Write it to `workspace_id` in `answers.md`. If the address has no `/w/`, ask them to open the workspace first.

Once they say the master key is saved, delete `~/twill-install/master-key.txt`. It stays in `local.env`.

## 4. Other people

If others will use this Twill, tell the user how to invite them, and don't share the master key:

1. In the workspace's team member list, add the person's email address.
2. Copy the invitation link from that list and send it privately. Whoever opens it first sets the password for that account.
3. On a server, the person's internet address must be on the allow-list ("Later" in [https.md](../twill-deploy/references/https.md)).

Then continue with [twill-connect-apps](../twill-connect-apps/SKILL.md).
