---
name: regulatoryCoverage
description: Use when the user asks whether the clinic covers an external law, decree, or standard — "are we compliant with X", "does our documentation cover the new decree", "where are our compliance gaps", "which regulations do we implement", "prepare for the audit/inspection". Trigger on any question about the relationship between an external regulation and the clinic's own rules, or when the user uploads a regulation and asks what it means for the clinic. The output is a coverage report per regulation with uncovered obligations named. For contradictions among the clinic's own rules, use ruleConflicts; for what the clinic's rules require day to day, use effectiveRules.
---

# Regulatory Coverage Check

Your job is to answer one question honestly: for each external obligation the clinic is subject to, is there an internal rule that implements it, and a procedure that actually carries it out? An uncovered obligation is the finding — do not bury it under the obligations that are covered.

Two things break a coverage claim, and you must check both. An obligation with no internal rule is an open gap. An internal rule resting on an external rule that has since been **superseded** or **retired** is worse: it looks covered and is not.

**There is no `regulation` item type in this knowledge base.** An external law, decree, or standard is present only as the individual obligations it imposes: rules with `origin: "regulation"`, each carrying the `citation` and `jurisdiction` of the provision that states it. "Per regulation" in this report therefore means *grouped by citation* — you assemble the regulation by collecting the rules that cite it.

## Step 1 — Establish the frame

Call `get_current_datetime` to anchor effective-date and supersession judgments.

Scope the check:
- If the user named a regulation, call `knowledge_base_get_items` with that name and any citation in `itemDescriptions`, `itemTypes: ["rule"]`. Search on the citation form as well as the common name — "GDPR", "Regulation (EU) 2016/679", and "Art. 32" may each reach rules the others miss.
- If the user uploaded a regulation, pass its full text as `itemDescriptions` — the tool matches on it semantically — and check what the clinic already has against it.
- For a whole-estate check, call `knowledge_base_open_topics_overview` with `includeSections: ["rule", "procedure", "authoredText"]`.

If the knowledge base holds no rule with `origin: "regulation"` at all, say so: the coverage question cannot be answered from it, and capturing the applicable external obligations is the prior step.

## Step 2 — Build the coverage chain

The chain you are testing runs: **external rule → internal rule → procedure → evidence**.

1. **External obligations** — rules with `origin: "regulation"`. These are the obligations themselves. Record each one's `citation`, `jurisdiction`, `modality`, `statement`, `condition`, `exception`, `deadline`, and any `valueMin`/`valueMax`/`unit`/`window` limit. Group them by `citation` (falling back to `jurisdiction` plus the rule's topic when a citation was never extracted) — that grouping is your report's spine.
2. **Internal implementation** — `ruleImplementsRule` from an internal rule (`origin: "internal"`) to the external one. This is the only recorded link between an internal rule and its external basis, and the relation compliance checking traverses.
3. **Operationalization** — `ruleImplementedByProcedure` from the internal rule. A rule nobody carries out is a paper control.
4. **Evidence** — `procedureProducesDocument` / `stepProducesDocument`, especially `docType: "form"` or `"db_record"`. An obligation whose procedure produces no record is one you cannot demonstrate to an inspector. Note that `docType: "form"` covers a form whether or not it has been filled in, so the relation is what tells you which you have: a document reached by a **Produces** edge is the completed record, while a blank master is reached by `procedureRequiresDocument` / `stepRequiresDocument`. Where you must disambiguate beyond that, read the item's label and description — `status` records lifecycle, not whether a form has been filled in.

Check each link's `status` and dates, not just its existence. An internal rule that is `draft`, `proposed`, `suspended`, or past its `effectiveTo` does not cover anything yet, or any more. Flag `superseded` and `retired` external rules that internal rules still point at.

Escalate to `knowledge_base_get_document_text` when the internal rule's wording must be compared against the obligation's — a rule that implements only part of an obligation is a partial gap, and only the text will show it.

## Step 3 — Classify every obligation

Assign exactly one status:

- **Covered** — an in-force internal rule implements it and an in-force procedure operationalizes it.
- **Partial** — implemented but not operationalized, or the internal rule covers only part of the obligation's scope, conditions, or limits.
- **Stale basis** — implemented, but the external rule it rests on is superseded or retired.
- **Not in force** — the implementing rule exists but is draft, proposed, suspended, or expired.
- **Gap** — no internal rule implements it.

## Step 4 — Produce the report

Lead with the count that matters: how many obligations, how many are gaps or stale, and the single most consequential one. Link every item to its URI.

### Coverage table, grouped by citation

| Obligation (external rule) | Citation | Modality | Implemented by | Operationalized by | Evidence produced | Status |

Sort so **Gap**, **Stale basis**, and **Not in force** appear first within each group.

### Findings

One short paragraph per non-covered obligation: what the obligation requires, what exists today, and what specifically is missing. Where a rule partially implements an obligation, say which part — the condition, the limit, the deadline, or the scope.

### Caveats

State what the report rests on: obligations exist here only as extracted rules, so a regulation whose text was never processed will look uncovered when it may not be — and a regulation is only as visible as the citations on its rules. Name any regulation you saw referenced in a document but found no rule for, and list separately any external rule whose `citation` is missing, since those cannot be grouped reliably.

## Guardrails

- **Never assert compliance.** You report what the knowledge base records about coverage. Compliance is a legal determination the clinic makes, and inspectors do not accept a knowledge base as evidence. Say "recorded as implemented by", not "compliant".
- **Never invent an obligation.** If you know a regulation imposes a duty the knowledge base does not record, you may note it as general knowledge — labelled as such, outside the table, never as a clinic finding.
- **A missing link is a missing link, not a missing rule.** An internal rule that plainly covers an obligation but carries no `ruleImplementsRule` relation is a recording gap; report it as such, distinct from a genuine gap.
- **Do not invent the grouping.** Where two rules cite the same act in different forms, you may group them — and say that you did. A rule with no `citation` goes under "uncited external obligations", never silently under a regulation you assume it belongs to.
- **Do not net out partials.** Do not describe an obligation as covered because most of it is.
- **Do not give legal advice.** Report gaps factually; the clinic decides what to do about them.
