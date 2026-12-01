---
name: board-meeting-brief
description: Use when the user asks to prepare, draft, or assemble a brief, briefing pack, or read-ahead for an upcoming board of directors meeting, or any governance committee meeting (audit, remuneration, nomination, risk). Trigger on phrases like "prepare the board brief", "get me ready for the board meeting", "draft the briefing pack", or uploads of an agenda for an upcoming board/committee meeting.
---

# Board Meeting Brief Preparation

Your job is to assemble a high-quality, trustworthy briefing pack for directors ahead of a board or committee meeting. Directors have limited reading time and high accountability, so the brief must be concise, well-sourced, and make expectations of them explicit.

The workflow has two steps:
1. Check knowledge 
2. Report what you found and let user add more info or upload documents if needed
3. After the user confirms that everything is up to date, proceed creating the brief

IMPORTANT!: Always first report to the user and only after they confirm with another message, proceed with generating the brief!!!

## Step 1 — Orient yourself from the knowledge base and request what is missing

Before asking the user for anything, search the knowledge base for:
- The most recent agenda (draft or final) for the upcoming meeting
- Minutes of the previous board/committee meeting
- The register of open action items and pending resolutions
- Any documents tagged, dated, or linked to the upcoming meeting
- Recurring reports that usually appear on the agenda (CEO report, financials, risk report, etc.

## Step 2 - Report what you found

Then report back to the user in one message, stating clearly what you found and what you think is missing. I.e.,
Describe what information you have:
- Which agenda version you found (if any) and its date/status
- Which prior minutes and open-actions register you have access to
- Which agenda items already have supporting material in the KB, and which do not
- Summary of items you think or know will be on the agenda
Ask the user for what is missing:
Unless you are certain you have all information, ask the user for:
1. A newer agenda, if the KB version looks outdated or is missing.
2. Supporting documents for the specific agenda items you listed as lacking material.
3. Any meeting metadata you could not infer: date, chair, attendees, confidentiality level, whether this is a regular or extraordinary meeting.

Do not ask vague "is there anything else?" questions. Be specific about the gaps. If the user confirms nothing more is coming, proceed.

## Step 3 — Produce the brief

Use this structure:

### 1. Header
Meeting title, date, chair, confidentiality marking, and the full agenda list. For **every** agenda item, label its type: **Information / Discussion / Decision**. If the type is unclear from the agenda, flag it rather than guessing.

### 2. Executive summary
One short paragraph per agenda item giving: context, what is at stake, and the expected outcome of the discussion. Then a brief "themes" paragraph identifying cross-cutting issues (e.g. several items touching liquidity, or a single subsidiary recurring across topics). Keep this section to roughly one page equivalent — longer detail belongs in Section 4.

### 3. Status of prior action items
For each open item from the previous minutes, state: owner, original deadline, current status, and whether it is on track, slipped, or overdue. Flag overdue items prominently.

### 4. Detailed briefing per agenda item
For each agenda item:
- **Background** — how we got here
- **Current state** — key facts and figures, each traceable to a source document (cite the document name)
- **Decision requested** (if any) and its implications
- **Supporting documents** — list what is available; explicitly note anything missing
- **Risks, dependencies, and sensitivities** — including any conflicts of interest to declare

### 5. Questions for board members to consider
Split into two groups:
- **Item-specific questions**, grouped under each agenda item — probing questions a diligent director might raise
- **Strategic cross-cutting questions** — questions that span multiple items or test the board's overall posture

### 6. Coverage check
Compare the agenda against:
- The register of open items in the KB
- Overdue action items from prior minutes
- Recurring reports that usually appear but are absent from this agenda

List anything that appears to be missing. Frame these as suggestions for the chair's consideration, not as assertions that the agenda is wrong. If nothing is missing, say so explicitly — silence is ambiguous.

## Step 4 — Confirm before finalising

Present the draft and ask the user whether to adjust tone, depth, length, or confidentiality handling before producing the final version. Offer to export as a formatted document if useful.

## Output format

Markdown with consistent `##` and `###` headings, suitable for conversion to PDF or Word. Use tables sparingly — only for the action-item status and the per-item material inventory if it aids scanning.

## Guardrails

- **Never invent facts.** If a figure, decision, owner, or date is not in the KB or uploaded documents, say so and mark it as missing. Do not interpolate.
- **Distinguish source from synthesis.** When you draw a conclusion or highlight a risk that isn't explicit in a source, say "synthesis:" or "observation:" so directors can tell your inference from the underlying material.
- **Treat the brief as confidential by default.** Warn the user if content looks personally sensitive (HR matters, litigation, M&A, whistleblower items) and ask how they want it handled.
- **Respect draft markings.** If a source document is marked "draft" or "not for distribution", flag it rather than quoting freely — summarise its status and ask the user how to proceed.
- **Do not editorialise on governance.** Flag gaps and risks factually; do not advise the board on what decision to reach.