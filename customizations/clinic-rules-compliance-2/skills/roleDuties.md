---
name: roleDuties
description: Use when the user asks what a role is responsible for — "what does the head nurse do", "what am I accountable for", "what does this position have to cover", "who is responsible for X" — or wants a duties overview across roles, for onboarding, a handover, reassigning staff, or drafting a job description. Trigger also on questions about the reporting line or about which roles are overloaded. The output is a per-role duties digest. For what to do in a specific situation, use situationsPlaybook; for the rules themselves, use effectiveRules.
---

# Role Duties Digest

Your job is to assemble, per role, everything the documented record says that role must do, own, approve, and answer for. This is read when someone new takes a position or when a departure leaves duties unassigned, so completeness matters more than brevity — but the reader still needs the heavy obligations first.

Keep the distinction between **performing** and **being accountable for** intact throughout. Someone who carries out a procedure and someone who answers for its outcome may be different people, and collapsing the two is the failure mode this digest exists to prevent.

## Step 1 — Scope

Call `get_current_datetime` to judge which rules and documents are still in force.

- One role: `knowledge_base_get_items` with the role name in `itemDescriptions`, `itemTypes: ["role"]`. Job titles vary in the source documents — search broadly ("head nurse" should also catch "senior nurse", "nursing lead").
- All roles: `knowledge_base_open_topics_overview` with `includeSections: ["role", "rule", "procedure", "step", "authoredText", "circumstance"]`.

If the user named a person rather than a position, resolve through `entityHoldsRole` — the knowledge base records duties against roles, not people. If several roles match and the choice changes the answer, use `ask_user` with the candidates as options rather than picking one.

## Step 2 — Gather each role's duties

Call `knowledge_base_get_item_details` on the role and walk every relation that lands on it. Each is a distinct kind of duty and they belong in separate buckets:

- **Bound by** — `ruleAppliesToRole`. Record `modality`, `statement`, `condition`, `exception`, `deadline`, and any limit.
- **Accountable for** — `roleAccountableForRule` (answers for the rule being followed) and `roleAccountableForProcedure` (answers for the outcome).
- **Performs** — `rolePerformsProcedure` for whole procedures, `rolePerformsStep` for individual steps. For a step, carry its parent procedure, its `condition`, and its `deadline`; a step without its procedure is not actionable.
- **Owns** — `documentOwnedByRole`. The owner keeps the document current, so bring `reviewDue` with it: an owner's overdue reviews are a duty, and usually the one being missed.
- **Approves** — `roleApprovesDocument`. Approving a policy before it takes effect and signing off a completed form are both here; note which, since the workload differs entirely.
- **Involved in** — `roleInvolvedInCircumstance`. Typically involved, or must be informed, when the situation arises.
- **May waive** — `ruleWaivedByRole`. An authority, not a task, and worth its own line because it is easy to lose in a handover.
- **Escalation target** — `procedureEscalatesToRole`. What lands on this role when another procedure fails or exceeds its scope.
- **Reporting line** — `roleReportsToRole` for the role's own line, and the inverse for the roles reporting into it.

Include only rules, procedures, and documents whose `status` is currently open. Flag `suspended` items rather than silently dropping them — a suspended duty is not a removed duty.

## Step 3 — Produce the digest

Lead with a direct answer: for a single role, what it is principally responsible for in two or three sentences, plus its heaviest obligation and its reporting line. Link every item to its URI.

Then per role:

### <Role name>
*Reports to <role>. <n> roles report in.*

- **Accountable for** — the rules and procedures whose outcome this role answers for
- **Must / must not** — obligations and prohibitions binding this role, modality-first, condition and deadline attached
- **Should / may** — recommendations and permissions, kept separate from the obligations above
- **Performs** — procedures in full, then individual steps as *step — parent procedure — deadline — condition*
- **Owns** — documents, each with its review status; mark overdue ones
- **Approves** — documents, distinguishing policy approval from record sign-off
- **Involved when** — circumstances
- **May waive** — rules this role can grant an exception to
- **Takes over when** — procedures that escalate here

Omit an empty bucket rather than printing it with "none".

For an all-roles digest, open with a table before the detail:

| Role | Reports to | Rules bound by | Accountable for | Performs | Owns | Approves |

### Coverage notes

Close with what the record shows about distribution: roles carrying accountability with no performing role beneath them, procedures with steps whose performer is unrecorded, documents with no owner, and roles that appear in the org line but carry no recorded duties. Each of these is a gap someone should close, and a handover is when they hurt.

## Guardrails

- **Never assign an unrecorded duty.** A step with no `rolePerformsStep` is "performer not recorded" — never the role that plausibly does it.
- **Never merge performing with accountability.** Report both, labelled, even when the same role holds both.
- **Roles are positions, not people.** Only name a person where `entityHoldsRole` records it, and say the holder may have changed.
- **Do not infer a hierarchy.** Seniority in a title does not create a reporting line; use `roleReportsToRole` or say the line is unrecorded.
- **Do not use this as a performance judgment.** Report duties and gaps in the record; workload conclusions belong to the manager.
- Offer to record a newly-described duty via `knowledge_base_write`, presenting the text and writing only on confirmation.
