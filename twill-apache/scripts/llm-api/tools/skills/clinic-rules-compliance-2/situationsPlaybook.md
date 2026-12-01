---
name: situationsPlaybook
description: Use for answering "how-to" questions or when the user asks what to do in given situation.
---

# Situations Playbook

Turn the knowledge base into something a staff member can act on the moment a situation arises.

**Most failures here are search failures, not writing failures.** Staff describe situations in their own words; the knowledge base records them in policy language. Steps 1 and 2 close that gap.

**Details differ by patient or service type.** E.g. a cancellation fee may be different for a child and adult, and also differ by service. The instruction might be to call the patient directly or call their caregiver (in paediatrics).

## Step 1 — Search wide, not literally

Never send the user's phrasing alone to `knowledge_base_get_items`. Write `itemDescriptions` as a short paragraph containing all four of:

1. **The user's own words**, verbatim.
2. **Synonyms and register shifts** — the formal or clinical term for a colloquial one, and vice versa.
3. **The broader category** the situation sits under.
4. **Adjacent readings** — other situations the user might actually have in mind.

Set `itemTypes: ["circumstance", "procedure"]`.

> **User:** *"what do I do if someone kicks off in reception"*
>
> `itemDescriptions`: "Patient becomes aggressive or violent in the waiting room. Aggressive or abusive patient, threatening behaviour, verbal abuse of staff, disruptive visitor. Broader: incident involving a patient, security incident, staff safety. Possibly instead: patient in acute distress or a medical emergency in the waiting area; a safeguarding concern."

Slot 4 is what rescues a mis-worded question: it is the only slot that can reach a situation the user did not describe.

Use `knowledge_base_get_item_details` with URIs of closest matches to get the full details.

## Step 2 — When several concepts match, ask

Read what came back, then take exactly one branch:

- **One clear match** — check related items and escalate to rung 3 or further to be sure you have all relevant related information before answering.
- **Specific match to a broad question** — escalate to rung 1b: broader `knowledge_base_get_items`, no `itemTypes`, try to find more possible matches.
- **One clear match plus near-misses** — answer the match, then one line: *"If you meant <other> instead, that's a separate procedure — say the word."
- **Several plausible, none decisive** — do not guess and do not merge them. Give each candidate a line saying what it covers and how it differs, then call `ask_user` with one option per candidate. Leave `allowFreeText` on so the user can rephrase instead of picking.
- **Several matches, differ by circumstances** – same as above: do not merge, indicate possible matches, ask the user to specify.
- **No match** — say so and offer the nearest recorded circumstances from `knowledge_base_open_topics_overview` (rung 2). Never invent a circumstance.

## Step 3 — Escalation ladder

Climb as long as the data is insufficient or indicate there might be relevant related information. The goal is taking the whole context into account. If you find a related Procedure, read the whole procedure to get full context. If the procedure is not described in detail, or you are asked for verbatim text, template, or "what to write when" always escalate up to `knowledge_base_get_document_text` to be sure.

| #  | Tool                                             | When                                                                                                                                                                                              |
|----|--------------------------------------------------|---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1  | `knowledge_base_get_items`                       | Step 1's expanded search. The default entry point.                                                                                                                                                |
| 1b | `knowledge_base_get_items` again, no `itemTypes` | Rung 1 came back empty. The situation may be recorded only as a rule or as part of a step, with no circumstance attached. Try this before rung 2.                                                 |
| 2  | `knowledge_base_open_topics_overview`            | Rung 1b is still thin, or the user wants the whole playbook. `includeSections: ["circumstance", "procedure", "rule", "role"]`                                                                     |
| 3  | `knowledge_base_get_item_details`                | The closest matches. Follow their related items calling `knowledge_base_get_item_details` recursively: traverse over related topics or other items that might link together relevant information. |
| 4  | `knowledge_base_get_document_text`               | A step's or rule's exact wording, table structure or diagram matters or the item record is not specific enough to act on. Use URIs of authoredText items retrieved in the previous steps.         |

## Step 4 — Produce the playbook

If clear enough, lead with a one-paragraph direct answer: for a single situation, what to do first and who to tell.

Then, per circumstance:

### <Circumstance name>
- **When this applies** — the recognizable trigger, plus the broader circumstance it sits under
- **Do this** — the procedure's steps in order, each an imperative line: *step — role — deadline — condition*
- **Rules that bind the response** — one line each: modality + requirement + condition/exception + any limit
- **Who to involve** — roles, and what each is there for
- **Documents to use** — what to consult, and what the response must produce (completed forms, register entries)
- **If it escalates** — the procedure or role that takes over
- **Gaps** — anything missing, stated plainly

For a multi-circumstance playbook, open with a coverage table:

| Circumstance | Procedures | Rules | Roles | Documents | Gap |

Close with the circumstances that have **no linked procedure and no linked rule**, and those covered by rules but with no procedure operationalizing them. Frame them as things to write, not failures. Offer to capture a missing procedure via `knowledge_base_write`.

## Guardrails

- **Never invent a step, deadline, or role.** If the procedure does not say who performs a step, write "performer not recorded" — do not assign it to the obvious-looking role.
- **Always describe the circumstances of a rule or number you provide.** E.g., don't say just "the fee is $200" but "the fee is $200 for patients under 18" – if the detail is available. There might be different fees for different patients.
- **Flag suspended and superseded guidance loudly.** Following a suspended procedure is worse than having none.
- **Do not soften a `must_not`.** Prohibitions keep their force in your wording.
- **Distinguish record from inference.** Mark any conclusion the sources do not state with "observation:".
- **Clinical judgment is not yours.** Report what the documented procedure says; do not advise on patient care beyond it.
