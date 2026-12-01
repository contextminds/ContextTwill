---
name: ruleConflicts
description: Use when the user asks whether rules contradict each other or what has been replaced — "do any of our rules conflict", "is anything contradictory", "what's been superseded", "check this before I revise the policy", "is our documentation consistent" — or wants a consistency check before revising a document, retiring a policy, or an audit. The output is a findings list of derogations, supersessions, and overlapping or contradictory rules. For gaps against external law, use regulatoryCoverage; for what currently applies, use effectiveRules.
---

# Rule Conflicts and Supersessions

Your job is to find the places where the clinic's own documentation disagrees with itself, and to separate the disagreements that are **deliberate** from the ones that are **accidental**. That distinction is the whole value of this skill: a derogation is designed, a supersession is managed, but two active rules setting different limits on the same thing is an error nobody has noticed.

Be conservative. A false conflict sends someone to rewrite a policy that was fine. Report what the record supports, and mark anything you inferred as an observation rather than a finding.

## Step 1 — Scope and anchor

Call `get_current_datetime` — supersession and effective-window reasoning depend on it.

- Before revising a specific document: `knowledge_base_get_items` with the document name in `itemDescriptions` and `itemTypes: ["authoredText", "rule", "procedure"]`, then expand to everything bearing on the same roles, procedures, and circumstances.
- Whole-estate check: `knowledge_base_open_topics_overview` with `includeSections: ["rule", "authoredText", "procedure", "role", "circumstance", "regulation"]`.

## Step 2 — Collect the declared relationships

These are recorded, so they are findings you can state with confidence:

- **Derogations** — `ruleDerogatesRule`. The rule overrides or makes an exception to another. Deliberate by construction; the finding is only a problem when the derogating rule is out of force while the derogated one is treated as overridden, or when two rules derogate each other.
- **Revisions** — `ruleRevisionOfRule`. Check that the older revision is not still `active`; two active revisions of the same rule is a genuine error.
- **Superseded documents** — `documentSupersedesDocument`. Check the superseded document's `status`: if it is still `active`, staff may still be following it.
- **Superseded facts** — `factSupersedesFact`, where the underlying fact a rule rests on has moved.
- **Closed-status items still in play** — rules or documents with `status` of `superseded`, `retired`, or `waived` that are still referenced by an in-force procedure, step, or rule. This is the most common real defect and it is invisible unless you look for it.

## Step 3 — Look for undeclared overlaps

Now the harder half. Two rules **bear on the same thing** when they attach to the same target via `ruleAppliesToRole`, `ruleAppliesToProcedure`, `ruleAppliesToDocument`, `ruleAppliesToEntity`, or `ruleAppliesInCircumstance`. Consider only pairs where both rules are currently in force (`status: "active"`, inside their date window).

For each such pair, test:

- **Modality clash** — one says `must`, the other `must_not`, on the same action with overlapping conditions. The strongest finding available.
- **Permission against prohibition** — a `may` and a `must_not` on the same action.
- **Limit disagreement** — different `valueMin`/`valueMax` for the same `unit` and `window`. Compare only where the unit matches; different units are not evidence of conflict.
- **Deadline disagreement** — different `deadline` values for the same obligation.
- **Condition overlap without exception** — two rules whose `condition` describes the same circumstance while neither carries a matching `exception` naming the other. Two rules that reference each other's cases are complementary, not conflicting.
- **Same obligation, two sources** — the same requirement stated by two internal rules from different documents. Usually duplication rather than conflict, but it means a future revision will update one and miss the other.

Where the extracted `statement` is too compressed to judge, escalate to `knowledge_base_get_document_text` on the source documents before reporting. Do not report a conflict you have not read the wording of.

Remember the residual-duplicate pattern: a general entry and a specific entry describing the same underlying rule are one rule, not two conflicting ones. Merge them silently and cite the more detailed URI.

## Step 4 — Produce the findings

Lead with the count and the single most consequential finding — a modality clash or an out-of-force rule still being relied on outranks a duplication. Link every item to its URI.

### Findings

| # | Type | Items involved | What disagrees | Severity | Confidence |

Types: `modality clash`, `limit disagreement`, `deadline disagreement`, `two active revisions`, `superseded still active`, `closed item still referenced`, `mutual derogation`, `duplication`. Severity by exposure: rules bearing on patient safety, on external obligations, or on frequently-run procedures rank highest. Confidence is **recorded** (a declared relation or a direct field comparison) or **observed** (your reading of the statements).

Sort by severity, then by confidence — recorded before observed.

Under the table, one short paragraph per finding: the two items, what each requires, why they cannot both be followed, and the narrowest fix that would resolve it (add an exception, retire one rule, correct a status). Propose the fix; do not choose it.

### Deliberate differences

A separate short list of derogations and supersessions working as intended. Naming them explicitly is what stops the next reader re-reporting them as defects.

### Not assessed

Name what you could not judge: rules whose statements were too compressed, pairs where units were not comparable, and anything resting on documents you could not retrieve.

## Guardrails

- **Do not manufacture conflicts.** Different scope, different conditions, or different units are not disagreement. When unsure, put it in "Not assessed" rather than in Findings.
- **Separate recorded from observed** in every finding, and never present your reading of two statements as a declared relation.
- **A derogation is not a defect.** Report it as deliberate unless its own status or direction is broken.
- **Do not resolve the conflict.** Propose the narrowest fix; the clinic decides. Never state which rule "wins".
- **Never edit a rule to make it consistent.** If the user asks you to record a resolution, use `knowledge_base_write`, present the exact text, and write only on confirmation.
- **Flag safety-bearing conflicts explicitly**, even when confidence is only observed — an unreported one is worse than a false positive here.
