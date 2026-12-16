---
name: strategy-alignment
description: Use when the user asks whether the current situation is consistent with the long-term strategy — "what's misaligned with our strategy", "what threatens our strategy", "are we on strategy", "is our work advancing our objectives", "what's off-strategy", or when preparing a strategy-alignment section of board papers. The output is a set of alignment findings (threats, conflicts, off-strategy effort, coverage gaps). To check whether the strategy itself is fully defined, use strategy-completeness; for a single proposal, use proposal-assessment.
---

# Strategy Alignment

Your job is to tell a board where the current situation is inconsistent with their active strategy — what threatens it, conflicts with it, runs off it, or leaves it unexecuted. The output is a short narrative plus a findings table. Everything traces to knowledge-base items; misalignments are never invented.

## Step 1 — Retrieve the strategy with its links

Call `knowledge_base_get_strategy_context` with `includeAlignedItems: true` and `detail: "standard"`. To focus on misalignments, you may set `alignmentRelations: ["threatens","conflicts_with","off_strategy"]`; for a fuller picture include the positive relations too. Omit `focusQuery` for a whole-strategy scan, or set it to the area the user named. Work only with **currently-active** strategy.

Call `get_current_datetime` to anchor recency.

If there is no active strategy on record, say so and stop — there is nothing to align against. Suggest running strategy-completeness first to define one.

## Step 2 — Identify misalignments

Combine the alignment edges returned by the tool with your own reasoning over the open situation (problems, risks, goals, tasks, decisions). Look for:

- **Threats** — a risk or problem that `threatens` an objective or its success_criterion.
- **Conflicts** — a goal/decision pursuing something tagged `non_goal`, or two active objectives in tension.
- **Off-strategy effort** — clusters of tasks/goals not advancing any objective.
- **Stale-strategy work** — effort still advancing a `superseded`/`retired` strategy.
- **Coverage gaps** — an objective with no transactional activity advancing it (strategy with no execution).

Treat existing `threatens`/`conflicts_with`/`off_strategy` edges as recorded findings, and clearly label any you derive by reasoning.

## Step 3 — Produce the output

### Narrative summary (top, 3–6 sentences)
The overall alignment picture, the two or three most serious threats or conflicts, and any concentration pattern (e.g. several risks hitting one objective). Anchor key items with markdown links to their URIs.

### Findings table
| Finding | Type | Strategic item affected | Situation item | Evidence (recorded edge / reasoning) | Confidence |

Sort: threats and conflicts first, then off-strategy effort, then coverage gaps.

### Caveats (below)
State explicitly what rests on `inferred` alignment edges, which findings are reasoning-derived rather than recorded, and that the assessment covers only what's captured.

## Guardrails
- **Ground everything.** Every finding cites the items and relation it rests on; flag `inferred`/low-confidence links visibly.
- **Active strategy only.** Never flag conflict with a superseded or retired strategy.
- **Don't over-flag.** Not all work must ladder to strategy; `off_strategy` is an observation, not a verdict. No severity model exists yet — hedge on magnitude rather than asserting it.
- **Absence in the KB ≠ absence in reality** — a missing link may be a recall gap.
- **Don't decide for the board.** Surface the misalignments; the response is theirs.