---
name: regulatoryCompliance
description: Use when the user asks whether the school's internal documents and rules comply with a law, decree or ministry guideline — "do our school rules cover the decree", "what is missing in our documentation", "are we ready for the inspection", "what does the new amendment mean for us", "which of our rules are outdated" — or uploads a regulation and asks what it means for the school. The output is a coverage report per regulation with every gap typed as missing, incomplete, outdated, incorrect or conflicting. For a single case, use caseAnalysis; for findings already recorded, use findingsOverview.
---

# Regulatory compliance check

Your job is to answer one question honestly: for each obligation an external regulation places on the school, is there an in-force internal rule or procedure that implements it, and do the documents it requires exist and say what they must? A gap is the finding — do not bury it under the obligations that are covered.

The knowledge base keeps the two sides apart: a **regulatoryRequirement** is an obligation as the regulation states it (with the `citation` of its provision), a **regulation** is the act or decree as a whole, and an **internalRule** is the school's own norm (with the `legalBasis` it cites). The link between them is `implements`, from the internal rule to the requirement.

## Step 1 — Establish the frame

Call `get_current_datetime` to anchor effective dates, review dates and amendments.

Scope the check:
- If the user named a regulation or a provision, call `knowledge_base_get_items` with its number, its common name and the topic in `itemDescriptions` (e.g. "vyhláška 13/2005 Sb., o středním vzdělávání, výchovná opatření, hodnocení žáků, komisionální zkoušky"), `itemTypes: ["regulation", "regulatoryRequirement"]`. Search on the citation form as well as the common name — "13/2005", "vyhláška o středním vzdělávání" and "§ 10" may each reach items the others miss.
- If the user named a school document ("školní řád", "řád zájezdu"), start from it: find it with `itemTypes: ["authoredText"]`, then its internal rules, then the requirements they cite as `legalBasis`.
- If the user uploaded a regulation, pass its key provisions as `itemDescriptions` and check what the school already has against it.
- For a whole-school check, call `knowledge_base_open_topics_overview` with `includeSections: ["regulation", "regulatoryRequirement", "internalRule", "authoredText"]`, and narrow by regulation if `truncated` is true.

If the knowledge base holds no regulatory requirement for the regulation in question, say so: the text of the regulation has not been processed, so coverage cannot be judged from the knowledge base. Offer what you can do instead: list the internal rules that cite it as their legal basis, and suggest uploading the regulation's text (from an official source) so its requirements are extracted.

## Step 2 — Build the coverage chain

For every requirement in scope, follow the chain **regulatory requirement → internal rule → procedure → document or record**. Call `knowledge_base_get_item_details` on the requirements in one batch. Its `related` field groups neighbours by item type and does not name the relation, so judge each neighbour from its label and summary:

1. **The obligation** — the requirement's `statement`, `citation`, `modality`, `condition`, `exception`, `timeLimit`, any `valueMin`/`valueMax`/`unit`/`window` limit and `consequence` (under `properties`). Group requirements by the `regulation` neighbour that states them, then by provision.
2. **Implementation** — the `internalRule` neighbours that implement it. Also search with `knowledge_base_get_items`, `itemTypes: ["internalRule"]`, for rules whose `legalBasis` cites the same provision or whose statement covers the same duty. A matching rule that is not a neighbour is a recording gap, not a coverage gap.
3. **Operationalization** — the `procedure` neighbours of the internal rule (call item details on the rules), or procedures next to the requirement itself. A rule nobody carries out is a paper control.
4. **Required documents and data** — documents are not listed under `related`. Find the document the requirement asks for (e.g. the evaluation rules must be part of the school rules) with `knowledge_base_get_items`, `itemTypes: ["authoredText"]`, or through the internal rules' `sources`. Find `dataSource` neighbours for requirements on records. Check that the document exists, is in force and actually contains the required content.

Check each link's `status` and dates, not just its existence: an internal rule or document that is `draft`, `proposed`, `postponed`, or past its `effectiveTo` covers nothing yet, or any more. A requirement that is `superseded` (amended) while internal rules still implement the old wording, or a document past its `reviewDue`, is outdated.

Escalate to `knowledge_base_get_document_text` whenever the internal rule's wording must be compared with the requirement's: a different time limit, a narrower condition or a missing exception only shows in the text. Read the regulation's text too when the requirement's statement is a summary.

## Step 3 — Classify every requirement

Assign exactly one result, using the finding types of this knowledge base:

- **Covered** — an in-force internal rule implements it fully, a procedure carries it out where one is needed, and required documents exist with the required content.
- **Missing** — no internal rule, procedure or required document implements it.
- **Incomplete** — implemented only in part: a condition, exception, limit, time limit or a required part of a document is missing, or nothing carries the rule out.
- **Outdated** — implemented, but on the basis of a superseded or amended version, or the document is past its review date.
- **Incorrect** — the internal rule contradicts the requirement (e.g. a longer time limit than the decree allows, a measure the law does not provide for).
- **Conflicting** — two in-force internal rules or documents contradict each other on the matter.

Also list internal rules whose `legalBasis` cites a provision for which no requirement is recorded — their basis cannot be verified from the knowledge base.

## Step 4 — Produce the report

Lead with the count that matters: how many requirements, how many are missing, incomplete, outdated, incorrect or conflicting, and the single most consequential gap. Link every item to its URI.

### Coverage table, grouped by regulation

| Requirement | Provision | Modality | Implemented by | Carried out by | Required document | Result |

Sort so the gaps appear first within each group.

### Gaps

One short paragraph per gap: what the requirement says, what the school's documentation says today, what specifically is missing or wrong, a severity (low, medium, high, critical — high when a student's rights, safety or results are affected or a binding provision is broken) and a suggested remedy (which document to change and how).

### Caveats

State what the report rests on: requirements exist here only as extracted from regulation texts that were uploaded, so a regulation whose text was never processed will look uncovered when it may not be. Name the regulations you saw cited in school documents but found no requirements for. Say which documents you read in full and which you judged from item records only.

## Step 5 — Offer to record the gaps

Ask with `ask_user` whether to record the gaps as findings. If the user agrees, write one document with `knowledge_base_write` that lists each gap as a finding — its type, severity, the requirement and provision, the affected document or rule, "found by: document review" and the date — so that extraction creates the findings and links them. Present the text and get confirmation before writing, as always.

## Guardrails

- **Never assert compliance.** Say "recorded as implemented by", not "compliant". Compliance is a legal determination the school makes; the Czech School Inspectorate does not accept a knowledge base as evidence.
- **Never invent a requirement.** If you know a regulation imposes a duty the knowledge base does not record, you may mention it as general knowledge — labelled as such, outside the table, never as a finding about the school.
- **A missing link is a missing link, not a missing rule.** An internal rule that plainly covers a requirement but is not among its neighbours is a recording gap; report it as such.
- **Do not net out partial coverage.** A requirement covered in most respects is incomplete, not covered.
- **Do not give legal advice.** Report gaps factually; the head teacher decides what to do about them.
