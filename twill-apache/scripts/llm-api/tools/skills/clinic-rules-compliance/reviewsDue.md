---
name: reviewsDue
description: Use when the user asks which documents need reviewing or updating — "what's due for review", "what's overdue", "what do I need to revise this quarter", "plan our document revisions", "which policies are out of date" — or wants a revision schedule or a workload split by owning role. Trigger also when preparing for an audit and needing to show the document register is current. The output is a prioritized review list ordered by due date. For whether documents contradict each other, use ruleConflicts; for what the documents require, use effectiveRules.
---

# Reviews Due

Your job is to tell the user exactly what needs reviewing, how late it is, and who owns it — ordered so the most overdue comes first. This is a work list, not an analysis: keep it scannable and put the dates where the eye lands.

Review dates in this knowledge base are extracted text, not clean dates. `reviewDue` is a string precisely because a document may say "annually", "by end of Q3", or "September 2025". Treat vague values honestly rather than forcing them into a false precision.

## Step 1 — Anchor the date

Call `get_current_datetime` first. Every "overdue" claim in this skill is relative to it, and you must never infer today's date from a document's timestamp.

## Step 2 — Retrieve the documents

Call `knowledge_base_open_topics_overview` with `includeSections: ["authoredText", "role"]` for a full register sweep, or `knowledge_base_get_items` with `itemTypes: ["authoredText"]` when the user scoped the question to a topic, a document type, or an owning role.

Record for each document: `reviewDue`, `reviewFrequency`, `docType`, `version`, `status`, `effectiveFrom`, `effectiveTo`, `needsAttention`, and the owning role via `documentOwnedByRole`. Where no owner is recorded, check `roleApprovesDocument` — the approver is not the owner, but it is the best available lead, and you must label it as such.

Use `knowledge_base_get_item_details` on documents whose register entry is thin. Do not fetch document text for this skill: review scheduling never needs source wording.

## Step 3 — Determine each document's review state

Classify against today's date:

- **Overdue** — `reviewDue` has passed. Record by how much, at the precision the value supports ("4 months", "since Q2 2025").
- **Due now** — falls within the next 30 days, or the user's stated horizon.
- **Upcoming** — beyond that but scheduled.
- **Undated but scheduled** — a `reviewFrequency` exists with no `reviewDue`. Derive an expected date from `effectiveFrom` plus the frequency, and mark it **derived** — it is your inference, not a recorded date.
- **No review recorded** — neither a due date nor a frequency. For a `policy` or `step_by_step_guide` this is itself a finding; for a `memo` or a `filled_form` it is usually normal, so do not treat every blank as a defect.
- **Not applicable** — `reviewFrequency: "as_needed"`, or a closed status (`superseded`, `retired`, `archived`, `deleted`). Exclude from the work list; count them in the summary so the totals reconcile.

Where `reviewDue` is a vague string you cannot place relative to today, say so and put the document in its own line at the end rather than guessing.

Give extra prominence to documents flagged `needsAttention` and to any whose `effectiveTo` has passed while `status` is still `active` — an expired document still presented as in force is more urgent than a late review.

## Step 4 — Produce the list

Lead with the counts: how many overdue, how many due in the horizon, and the single most overdue document. Link every document to its URI.

### Review list

| Document | Type | Version | Owner | Review due | Overdue by | Status |

Ordered by due date ascending — overdue first, longest-overdue at the top. Mark derived dates with *(derived)*.

### By owning role

When more than a handful of documents are due, add a short per-role breakdown: the role, its count, and its most urgent item. This is what turns the list into assignable work, and it is what a manager planning a quarter actually reads.

### Not scheduled

A short list of documents with no review recorded, limited to those whose `docType` makes a review cycle expected (`policy`, `step_by_step_guide`, `guideline`, `manual`). State that setting a cadence for these is a separate piece of work.

## Guardrails

- **Never compute an overdue interval without calling `get_current_datetime`.**
- **Never convert a vague due date into a precise one.** "Annually from 2023" is not "2024-01-01". Keep the source's precision and label anything you derived.
- **An unrecorded owner is not an unowned document.** Say "no owner recorded"; do not attribute it to the approver or to the most plausible role.
- **Do not treat a blank as a breach.** Records like filled forms and database entries are not policies; they carry `retention`, not review cycles.
- **Do not editorialize about neglect.** Report dates and counts; the manager draws the conclusion.
- Offer to record a revised review date via `knowledge_base_write`, presenting the exact text first and writing only on confirmation.
