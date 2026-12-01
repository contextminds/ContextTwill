---
name: findingNextSteps
description: Use when the user asks how to fix or deal with a specific finding, compliance gap, inspection finding or data deviation — "how do we fix this finding", "what should we change in the school rules", "who should handle the finding from the inspection", "can we leave this as it is", "what to do about the students without a recorded measure". The output explains the deviation and its basis and proposes remedy steps with owners, deadlines and a way to verify them, or what to record to accept the finding. For an overview of all findings, use findingsOverview; for gaps not yet recorded, use regulatoryCompliance.
---

# Next steps for a finding

Your job is to turn one finding into a concrete plan: what exactly deviates and why it matters, what to change, who does it by when, and how the school will know the remedy worked. If the deviation might be justified, show what accepting it would require instead — the school decides, and both paths must be recorded.

## Step 1 — Identify the finding

- If the user named the finding or what it is about, call `knowledge_base_get_items` with the description, the document, rule or case it concerns in `itemDescriptions`, `itemTypes: ["finding"]`.
- If several match, or none was named, call `knowledge_base_open_topics_overview` with `includeSections: ["finding"]` and offer the candidates with `ask_user`, those needing attention first.

Call `get_current_datetime` to judge deadlines.

## Step 2 — Understand the deviation and its basis

Call `knowledge_base_get_item_details` on the finding, then, in one batch, on its neighbours. `related` groups them by item type without naming the relation, so read each one's summary to tell its part:
- the `regulatoryRequirement` neighbour, its regulation and provision: what exactly the law requires;
- the `internalRule` neighbour: what the school's rule says today. Documents are not listed under `related`: find the affected document from the finding's and the rule's `sources`, or with `knowledge_base_get_items` and `itemTypes: ["authoredText"]`. Read it with `knowledge_base_get_document_text` when the remedy means changing its wording;
- the `case` or `person` neighbour: what happened and what was missed;
- the `complianceCheck` neighbour that found it: its `checkMethod`, the data it read and its last result;
- `action` neighbours that remedy it, and their state — never propose what is already under way without saying so.

State the deviation in one or two sentences: requirement versus reality, with links.

## Step 3 — Assess

- **Severity** — confirm or question the recorded `severity`: does it affect a student's rights, safety or results, or break a binding provision (high), endanger health or safety or expose the school to a sanction (critical)?
- **Risk of leaving it** — what can happen if nothing is done: a complaint upheld, an inspection finding, an unlawful decision that can be overturned, harm to a student.
- **Scope** — is it a one-off (one case, one record) or systemic (the rule itself is wrong, the procedure has no step for it, nobody checks it)? A systemic cause needs a systemic remedy in addition to fixing the instance.

## Step 4 — Propose the remedy

Propose ordered steps, each with what to do, the responsible role (and person, if recorded), a due date proposal, and the document or record it produces. Typical remedies by finding type:
- **missing / incomplete** — add the rule or section to the named document (draft the wording, citing the provision), add the procedure step, create the form or record; say who approves the change (e.g. the school board approves the school rules) and when it takes effect.
- **outdated** — update the document or rule to the current version of the regulation; set a new review date.
- **incorrect** — correct the wording; check whether decisions or measures were taken under the incorrect rule and need to be reviewed.
- **conflicting** — decide which rule prevails, amend the other, and inform the staff concerned.
- **data deviation** — correct or complete the records in Bakaláři, take the measure the rule requires if it is still possible, and find why it happened (missing step, unclear responsibility).
- **missed action** — do the action now if still possible; if not, record why, and inform the guardian or authority where the rule requires it.

Then say **how to verify** the remedy: which compliance check to run again and when, which document version to look for, or which record should exist.

If the deviation might be justified (e.g. a deliberate stricter school rule, a one-off exception the head teacher granted), describe the alternative of **accepting** the finding: who decides, and the reason that must be recorded.

## Step 5 — Offer to record

Offer with `ask_user` to record the plan: the remedy steps as actions (who, what, by when) linked to the finding, or the decision to accept it with its reason. Write one decontextualized document with `knowledge_base_write` that names the finding and what it concerns as the knowledge base records them. Present the text and get confirmation before writing.

## Guardrails

- **Base the deviation on recorded facts.** If the finding's basis cannot be found in the knowledge base (the requirement or the record is missing), say so before proposing anything.
- **Drafting is not deciding.** You may draft new wording for a document; adopting it is the head teacher's or the competent body's decision.
- **Do not give legal advice.** Where the remedy depends on interpreting the law, say what the recorded requirement states and recommend checking with the founder's or the school's legal adviser.
- **Personal data.** In remedies concerning students' records, name students only as far as the action needs.
