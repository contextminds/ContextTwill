---
name: findingsOverview
description: Use when the user asks what compliance problems or findings are open, what needs attention across the school, how the remedies are going, or wants an overview of findings before a management meeting, a school board meeting or an inspection — "what findings are open", "what is still unresolved from the inspection", "which gaps in the documentation are we fixing". The output groups open findings by type and severity with the state of their remedies. For a single finding, use findingNextSteps; to look for new gaps in the documentation, use regulatoryCompliance.
---

# Findings overview

Your job is to show where the school stands on the deviations it knows about: which findings are open, how serious they are, and whether anyone is fixing them on time. A high-severity finding with no remedy, or one past its deadline, is the headline — do not let it drown in a long list.

## Step 1 — Collect the findings

Call `get_current_datetime` to judge deadlines and how long findings have been open.

Call `knowledge_base_open_topics_overview` with `includeSections: ["finding", "action"]`. If `truncated` is true, call it again with `includeSections: ["finding"]` alone, and tell the user how many findings you did not see.

If the user narrowed the scope (findings of the last inspection, findings about the school rules, findings about absences), call `knowledge_base_get_items` with that scope in `itemDescriptions` and `itemTypes: ["finding"]` instead, and include resolved and accepted ones only if asked.

## Step 2 — Complete each finding

Call `knowledge_base_get_item_details` with all finding URIs in one batch. `related` groups each finding's neighbours by item type without naming the relation. For each finding, record:
- `findingType`, `findingSource`, `severity`, `status`, `itemDate` (when found), `dueDate` (remedy deadline), `needsAttention`;
- what it concerns: its `regulatoryRequirement`, `internalRule`, `case` or `person` neighbours, and the affected document named in its summary or `sources`;
- its `complianceCheck` neighbour, if any;
- its `action` neighbours — the remedy actions (usually `actionType` remedy): call item details on them for `status`, `dueDate`, `doneOn` and who is assigned.

Classify the remedy state of each finding:
- **No remedy** — no action remedies it.
- **On track** — a remedy action is planned or active and within its due date.
- **Overdue** — the finding's due date or its remedy action's due date has passed without completion.
- **Remedied, not verified** — the remedy action is completed but the finding is still open; check whether a compliance check was run again or a new document version exists, and say so.
- **Waiting** — the finding or its remedy waits for someone outside the school.

## Step 3 — Produce the overview

1. **Headline** — how many open findings, how many high or critical, how many with no remedy or overdue, and the single most pressing one. Link every item.
2. **Needs attention** — a table of findings that are high or critical, overdue, or without a remedy: finding, type, severity, concerns, found by, open since, remedy state, responsible.
3. **All open findings by type** — grouped by `findingType` (missing, incomplete, outdated, incorrect, conflicting, data deviation, missed action, other), within each group sorted by severity.
4. **Recently closed** — findings resolved or accepted since the last meeting or in the last month (search with `knowledge_base_get_items`, `itemTypes: ["finding"]`, and check `status` and `latestChange`), with the reason recorded for accepted ones.
5. **Patterns** — only if visible in the data: several findings about the same document, rule or situation, or a compliance check that keeps finding the same deviation.

Offer, as the next step, to propose a remedy for a specific finding (the findingNextSteps skill) or to prepare the overview as an agenda item for a meeting.

## Guardrails

- **Report what is recorded.** A deviation nobody has recorded as a finding is not in this overview; do not add your own findings here. If you notice an obvious unrecorded gap, mention it separately as a suggestion.
- **Do not net findings out.** A remedy action marked completed does not resolve the finding; only the finding's own status does.
- **Personal data.** For findings about students' records, name the student only when the user needs it; a count per class is often enough for an overview.
