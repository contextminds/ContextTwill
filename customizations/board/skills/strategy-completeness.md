---
name: strategy-completeness
description: Use when the user asks whether the company's strategy is fully defined or what is missing from it — "is our strategy complete", "what's missing in our strategy", "review our strategic objectives", "do we have clear goals/success measures", or when defining or refining the strategy and checking for gaps. The output is a gap analysis with concrete questions to fill the gaps. For checking whether the current situation is consistent with the strategy, use strategy-alignment; for a single proposal, use proposal-assessment.
---

# Strategy Completeness

Your job is to tell a board whether their strategy is fully and clearly defined, and to turn every gap into a concrete question whose answer would fill it. The output is a short narrative plus a gaps table. Everything traces to knowledge-base items; nothing is invented.

## Step 1 — Retrieve the strategy

Call `knowledge_base_get_strategy_context` with `detail: "standard"` (you do **not** need `includeAlignedItems` here — this skill examines the strategy scaffold itself). Omit `focusQuery` for a whole-strategy check, or set it to the area the user named. Work with **currently-active** strategy unless asked otherwise.

Call `get_current_datetime` to anchor freshness judgments.

If the tool returns little or nothing, say so plainly: there is no strategy on record to assess yet, and the right next step is to define one. Offer to help capture it. Do not manufacture a strategy.

## Step 2 — Walk the completeness checklist

Mark each slot **OK / Gap / Inferred-unconfirmed / Stale**, and for every non-OK slot write a concrete, evidence-anchored question.

- **Mission** — one clear statement of purpose.
- **Vision** — present, with a time horizon.
- **Objectives** — at least one active objective; each ladders to mission/vision.
- **Success criteria** — each objective has ≥1 `success_criterion`, ideally measurable and dated.
- **Owner** — each objective has an accountable owner.
- **Non-goals** — the major scope boundaries are explicit.
- **Strategic info** — market context, business model, and capital/resourcing stance are present (values optional).
- **Provenance** — strategic items with `source: inferred` are flagged for confirmation.
- **Freshness** — no active objective has gone unmentioned beyond ~2 quarters.
- **Consistency** — no orphan success_criteria; no two active objectives that pull against each other.

Questions must be specific ("Objective *Double enterprise ARR* has no success criterion — what target, by when?"), never generic ("what's your strategy?"). Prioritize by leverage: success_criterion and owner gaps first, since they block alignment reasoning downstream. Cap the list at the ~5 highest-value items and offer to go deeper.

For any slot a company may legitimately leave empty (e.g. no M&A/capital strategy), add "if intentionally none, disregard."

## Step 3 — Produce the output

### Narrative summary (top, 3–6 sentences)
The overall state of the strategy definition, the two or three most important gaps, and the single most useful question to resolve first. Anchor key items with markdown links to their URIs.

### Gaps table
| Slot | Status | What's there now | Gap / question | Based on (source, confidence) |

Sort so Gaps and Inferred-unconfirmed slots appear first.

### Caveats (below)
State explicitly what rests on `inferred` data, and that a "gap" may be a recall gap rather than a real absence.

## Guardrails
- **Ground everything.** Every gap cites the items it rests on; flag `inferred`/low-confidence data visibly. "I don't have a record of that" is a valid answer.
- **Absence in the KB ≠ absence in reality.** Phrase gaps as "I don't see X in the captured record," correctable.
- **Don't nag.** Respect legitimately-empty slots; don't treat every blank as a defect.
- **Don't decide for the board.** Surface gaps and questions; the board fills them.
- Offer to persist answers the user provides via `knowledge_base_write` (decontextualized), but only on confirmation.