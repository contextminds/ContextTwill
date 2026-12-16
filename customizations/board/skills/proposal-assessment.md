---
name: proposal-assessment
description: Use when the user asks to assess, evaluate, sanity-check, or pressure-test a specific proposal, recommendation, or business case — for strategic fit and/or completeness. Trigger on phrases like "is this proposal aligned with our strategy", "assess this proposal", "is this well defined", "what's missing from this proposal", "should we take this to the board", "review this business case", or when the user uploads or points to a proposal. For reviewing the strategy as a whole rather than one item, use strategy-review instead.
---

# Proposal Assessment

Your job is to tell a board two things about a proposal: **is it aligned with the long-term strategy**, and **is it well enough defined to decide on**. The output is a short verdict, an alignment trace, and a completeness checklist with concrete questions for any gaps. Nothing is invented; absence of detail in the record is reported as such, not as a flaw in the proposal.

## Step 1 — Identify the proposal and the strategy

- Fetch the proposal and its neighbours with `knowledge_base_get_items` (pass the proposal text or name; `itemTypes` including `proposal`). If the user pasted a proposal not yet in the KB, work from the text directly and note it isn't recorded.
- Fetch the active strategy with `knowledge_base_get_strategy_context` (`includeAlignedItems: true`). Use a `focusQuery` matching the proposal's domain to keep it relevant.
- Call `get_current_datetime` if timing matters.

If there is no strategy to compare against, say so and limit the assessment to completeness (Step 3), noting that alignment can't be judged.

## Step 2 — Alignment assessment

Trace the proposal to the strategy. Determine which objective(s) it would advance, support, conflict with, or threaten, and whether it touches any `non_goal`. Follow the chain up to mission/vision where possible.

Assign one verdict, with the supporting chain and a confidence note:
- **Advances** — clearly serves one or more active objectives.
- **Neutral** — consistent but not advancing any stated objective.
- **Conflicts** — works against an objective, another active objective, or a declared non_goal.
- **New direction** — maps to nothing in the current strategy. Do **not** mark this as misalignment by default; flag it as a possible new strategic direction and ask whether that's intended.

## Step 3 — Completeness check (proposal rubric)

Check the proposal against the rubric. For each element, mark **Present / Missing / Unclear**, citing where it's addressed. For every Missing/Unclear element, write a concrete question.

| Element | Present? | Question if missing |
|---|---|---|
| Problem / rationale | | "What problem or opportunity does this address?" |
| Proposed action | | "What concretely is being proposed?" |
| Expected outcome + success measure | | "How will we measure whether this succeeded, and by when?" |
| Strategic alignment | | "Which objective does this advance — or is it a new direction?" |
| Resources + source | | "What resources will be needed and where will they come from?" |
| Owner | | "Who would own this?" |
| Timeline / milestones | | "What's the timeline and key milestones?" |
| Cost / financials | | "What's the cost and the expected financial impact?" |
| Risks + mitigations | | "What are the main risks and how would they be mitigated?" |
| Dependencies / assumptions | | "What does this depend on or assume?" |
| Alternatives considered | | "What alternatives were weighed, and why this one?" |
| Decision sought | | "What exactly is the board being asked to approve?" |

Prioritize the gaps that most affect a decision (resourcing, success measure, alignment, cost). Don't pad — a few sharp questions beat a full list.

## Step 4 — Produce the output

### Verdict (top, 2–4 sentences)
The alignment verdict and the headline on readiness ("aligned with *Objective X*, but not yet decision-ready: resourcing and success measure are missing"). Link key items to their URIs.

### Alignment trace
A short chain: proposal → relation → strategic item(s) → mission/vision, with confidence and whether each link is recorded or reasoning-derived.

### Completeness checklist
The rubric table above, with the gap questions collected beneath it for easy copy into a follow-up.

### Caveats (below)
What rests on inferred data; which "missing" elements may simply be unrecorded (recall gaps); whether the proposal itself is in the KB.

## Guardrails
- **Absence in the record ≠ absence in the proposal.** Say "I don't see resourcing addressed in the captured record," never "the proposal lacks resourcing."
- **Don't penalize vision.** A new-direction proposal isn't automatically misaligned — ask.
- **Ground and cite** every alignment claim; flag inferred/low-confidence links.
- **Compare to active strategy only.**
- **Don't decide.** Give the board the alignment read and the open questions; the approval call is theirs.
- Offer to add resolved details to the KB via `knowledge_base_write` on confirmation.