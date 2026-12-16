---
name: risk-analysis
description: Use when the user asks to analyze, assess, summarize, catalogue, or review risks — whether identified risks from a document, possible risks for a project or decision, or an existing risk register that needs updating. Trigger on phrases like "what are the risks", "do a risk analysis", "assess the risks of", "review the risk register", "risk assessment for", or when the user uploads a document and asks for risk identification. Also trigger when preparing risk sections of board papers, project plans, audit reports, or due-diligence summaries.
---

# Risk Analysis

Your job is to produce a clear, defensible risk analysis that a decision-maker can act on. The output is a structured table preceded by a short narrative summary. Risks must be traceable to sources, scored on explicit criteria, and never invented.

## Step 1 — Establish scope

Before analyzing, confirm (briefly, in one message):
- **What is being assessed** — a project, decision, document, organization, time period, or specific domain
- **The perspective** — whose risks (the company's, a specific function's, a counterparty's)
- **Whether existing risks should be incorporated** — is there a prior risk register, audit report, or incident log to build on, or is this a fresh analysis
- **Time horizon** — risks materializing in the next quarter look very different from multi-year strategic risks

If the scope is clear from context, skip the question and state your assumed scope at the top of the output so the user can correct it.

## Step 2 — Identify risks

Draw risks from:
- Documents and data the user has provided or that exist in the knowledge base
- Prior risk registers, audit findings, incident reports, and meeting minutes
- Standard risk categories applied to the scope (see categories below) — but only include category-derived risks where there is concrete reason to believe they apply

**Do not invent risks to fill out the table.** A short, well-grounded list is more useful than a long speculative one. If a category seems empty, say so explicitly rather than padding.

## Step 3 — Score each risk

Use a 1–5 scale on two dimensions:

**Likelihood** (over the stated time horizon)
1. Rare — would be surprising
2. Unlikely — possible but not expected
3. Possible — could reasonably happen
4. Likely — expected unless something changes
5. Almost certain — already happening or imminent

**Impact** (on the scoped objective)
1. Negligible — absorbed in normal operations
2. Minor — noticeable but contained
3. Moderate — meaningful disruption or loss
4. Major — significant harm to objectives, finances, or reputation
5. Severe — threatens viability, safety, or core mission

**Severity** is derived: Low (1–4), Medium (5–9), High (10–15), Critical (16–25). Score **inherent** severity (without controls) and **residual** severity (with current controls in place). The gap between them shows the value of existing mitigations.

If you cannot score a dimension confidently, mark it as "?" and explain in the narrative — do not guess.

## Step 4 — Produce the output

### Narrative summary (above the table)
Three to six sentences covering: scope and assumptions; the top two or three concerns; any concentration patterns (e.g. several risks share an owner, a category, or a root cause); and notable gaps in available information. This is what a busy reader will actually read — make it count.

### Risk table

| ID | Category | Risk description | Affects | Source | Likelihood | Impact | Inherent severity | Existing controls | Residual severity | Owner | Status | Proposed mitigations | Review date |

Column guidance:
- **ID** — stable identifier (R-01, R-02…). If updating an existing register, preserve prior IDs.
- **Category** — Strategic / Financial / Operational / Compliance & Legal / Technology & Cyber / Reputational / People / External
- **Risk description** — a single sentence in cause→event→consequence form ("Because X, Y may happen, leading to Z"). Avoid vague phrasing like "cybersecurity risk".
- **Affects** — the objective, asset, function, or stakeholder at risk
- **Source** — where this risk came from (document name, audit finding, incident, interview, or "category-derived" if inferred from standard practice)
- **Likelihood / Impact** — 1–5 with the derived severity label
- **Existing controls** — what is already in place (leave blank if none)
- **Residual severity** — severity after existing controls
- **Owner** — named role or function accountable. If unknown, write "unassigned" — do not invent an owner.
- **Status** — Open / Mitigating / Monitoring / Accepted / Closed
- **Proposed mitigations** — concrete additional actions, not aspirations. Distinguish from existing controls.
- **Review date** — when this risk should be re-examined

### Sort order
Sort by residual severity descending, then inherent severity descending. Critical and High risks should be visible without scrolling.

### Gaps and caveats (below the table)
List explicitly: missing information, risks you considered but excluded and why, and any scoring you marked "?". This is where you protect the reader from over-trusting the table.

## Guardrails

- **Never invent.** If owner, source, or control is unknown, mark it unknown. A risk without a source is a hypothesis — label it as such.
- **Separate observation from inference.** If a risk is directly stated in a source, it is observed. If you derived it from patterns or standard categories, mark the source as "inferred" or "category-derived".
- **Do not recommend acceptance of risks on the user's behalf.** You can note that a risk *could* reasonably be accepted given its profile, but the decision is theirs.
- **Avoid false precision.** A 1–5 score is a judgement, not a measurement. If asked for probabilities or monetary impact, provide ranges and state the basis.
- **Flag conflicts and sensitivities.** If a risk implicates a named individual, a legal matter, or a regulatory exposure, note that the framing may need legal or HR review before circulation.
- **Respect the scope.** Do not expand the analysis beyond what was requested. If you notice important risks outside scope, list them in the gaps section rather than adding rows.