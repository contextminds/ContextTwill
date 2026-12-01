---
name: situationsPlaybook
description: Use when the user asks what to do when a situation arises — "what if a patient complains", "a certificate is expiring", "we had a spill, what now", "do we have a procedure for X" — or wants a playbook covering the situations the knowledge base recognizes, including for onboarding staff. The output is an actionable playbook per circumstance. For what rules apply generally rather than in a situation, use effectiveRules; for one role's duties across all situations, use roleDuties.
---

# Situations Playbook

Turn the knowledge base into something a staff member can act on the moment a situation arises. Staff read this under pressure — lead with the action, keep the reasoning short.

**Most failures here are search failures, not writing failures.** Staff describe situations in their own words; the knowledge base records them in policy language. Steps 1 and 2 close that gap.

## Step 1 — Search wide, not literally

Never send the user's phrasing alone to `knowledge_base_get_items`. Write `itemDescriptions` as a short paragraph containing all four of:

1. **The user's own words**, verbatim.
2. **Synonyms and register shifts** — the formal or clinical term for a colloquial one, and vice versa.
3. **The broader category** the situation sits under.
4. **Adjacent readings** — other situations the user might actually have in mind.

Set `itemTypes: ["circumstance"]`.

> **User:** *"what do I do if someone kicks off in reception"*
>
> `itemDescriptions`: "Patient becomes aggressive or violent in the waiting room. Aggressive or abusive patient, threatening behaviour, verbal abuse of staff, disruptive visitor. Broader: incident involving a patient, security incident, staff safety. Possibly instead: patient in acute distress or a medical emergency in the waiting area; a safeguarding concern."

Slot 4 is what rescues a mis-worded question: it is the only slot that can reach a situation the user did not describe.

## Step 2 — When several concepts match, ask

Read what came back, then take exactly one branch:

- **One clear match** — answer it. Do not ask.
- **One clear match plus near-misses** — answer the match, then one line: *"If you meant <other> instead, that's a separate procedure — say the word."*
- **Several plausible, none decisive** — do not guess and do not merge them. Give each candidate a line saying what it covers and how it differs, then call `ask_user` with one option per candidate. Leave `allowFreeText` on so the user can rephrase instead of picking.
- **No match** — say so and offer the nearest recorded circumstances from `knowledge_base_open_topics_overview` (rung 2). Never invent a circumstance.

## Step 3 — Escalation ladder

Climb only when the rung below is insufficient.

| # | Tool | When |
|---|------|------|
| 1 | `knowledge_base_get_items` | Step 1's expanded search. The default entry point. |
| 1b | `knowledge_base_get_items` again, no `itemTypes` | Rung 1 came back empty. The situation may be recorded only as a procedure or rule, with no circumstance attached. Try this before rung 2. |
| 2 | `knowledge_base_open_topics_overview` | Rung 1b is still thin, or the user wants the whole playbook. `includeSections: ["circumstance", "procedure", "rule", "role"]` |
| 3 | `knowledge_base_get_item_details` | The closest matches. Follow their related items: procedures first, then rules no procedure already covers. |
| 4 | `knowledge_base_get_document_text` | A step's or rule's exact wording matters and the item record is not specific enough to act on. |

## Step 4 — Produce the playbook

Lead with a one-paragraph direct answer: for a single situation, what to do first and who to tell.

Then, per circumstance:

### <Circumstance name>
- **When this applies** — the recognizable trigger, plus the broader circumstance it sits under
- **Do this** — the procedure's steps in order, each an imperative line: *step — role — deadline — condition*
- **Rules that bind the response** — one line each: modality + requirement + condition/exception + any limit
- **Who to involve** — roles, and what each is there for
- **Documents to use** — what to consult, and what the response must produce (filled forms, register entries)
- **If it escalates** — the procedure or role that takes over
- **Gaps** — anything missing, stated plainly

For a multi-circumstance playbook, open with a coverage table:

| Circumstance | Procedures | Rules | Roles | Documents | Gap |

Close with the circumstances that have **no linked procedure and no linked rule**, and those covered by rules but with no procedure operationalizing them. Frame them as things to write, not failures. Offer to capture a missing procedure via `knowledge_base_write`.

## Guardrails

- **Never invent a step, deadline, or role.** If the procedure does not say who performs a step, write "performer not recorded" — do not assign it to the obvious-looking role.
- **Flag suspended and superseded guidance loudly.** Following a suspended procedure is worse than having none.
- **Do not soften a `must_not`.** Prohibitions keep their force in your wording.
- **Distinguish record from inference.** Mark any conclusion the sources do not state with "observation:".
- **Clinical judgment is not yours.** Report what the documented procedure says; do not advise on patient care beyond it.
