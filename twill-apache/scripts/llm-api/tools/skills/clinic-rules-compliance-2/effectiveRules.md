---
name: effectiveRules
description: Use when the user asks what rules currently apply — "what are our rules on X", "what are we obliged to do", "summarize our obligations", "what applies to hygiene/records/staffing", "give me an overview of the rules" — or wants a starting orientation on the clinic's obligations, or a topic-by-topic digest for induction or training. The output is a digest of in-force rules grouped by topic. For a single specific rule, search the knowledge base directly instead. For whether rules cover an external law, use regulatoryCoverage; for what applies in a particular situation, use situationsPlaybook.
---

# Currently Effective Rules

Your job is to say what the clinic is actually bound by right now, grouped so a reader can find their area, and phrased so the obligation is unmistakable. The modality carries the weight: a `must` and a `should` are different instruments and must never read alike in your output.

"Currently effective" is a real filter, not a formality. A rule is in force only if its `status` is `active` and today falls inside its `effectiveFrom`–`effectiveTo` window. Everything else — draft, proposed, under review, suspended, superseded, retired, waived — is out, though a few of those are worth naming so the reader knows why a rule they remember is absent.

## Step 1 — Scope and anchor

Call `get_current_datetime`. You cannot judge "currently" without it.

- Whole-clinic overview: `knowledge_base_open_topics_overview` with `includeSections: ["rule", "topic", "authoredText", "role"]`.
- Topic- or area-scoped: `knowledge_base_get_items` with the user's wording in `itemDescriptions` and `itemTypes: ["rule", "topic"]`. Phrase broadly — "records" should also catch retention, documentation, and filing.

If the user is really after one specific rule ("what's the fridge temperature limit"), this skill is the wrong instrument — answer directly from a targeted `knowledge_base_get_items` call rather than producing a digest.

## Step 2 — Filter to what is in force

For each rule, keep it only if `status` is `active` and the date window holds. Then record:

- `statement` — the normative text
- `modality` — `must` (obligation), `must_not` (prohibition), `should` (recommendation), `may` (permission)
- `origin` — `internal`, or `regulation` when the obligation comes from outside
- `citation` / `jurisdiction` — on a rule with `origin: "regulation"`, the external law, decree, or standard that states it. There is no separate regulation item; these two fields are the whole external provenance.
- `condition` — when it applies at all
- `exception` — when it does not
- `deadline` — the time limit attached
- `valueMin` / `valueMax` / `unit` / `window` — any quantitative limit, which must be reproduced exactly

Then establish what each rule bears on, via `ruleAppliesToRole`, `ruleAppliesToProcedure`, `ruleAppliesToDocument`, `ruleAppliesToEntity`, and `ruleAppliesInCircumstance`. A rule with no recorded scope is worth flagging — an obligation nobody is attached to tends not to get followed.

Establish the source: for an internal rule, the document it was extracted from gives the authority; for a rule with `origin: "regulation"`, its own `citation` and `jurisdiction` do. Where an internal rule implements an external one, `ruleImplementsRule` links the two — follow it so the internal rule can be shown with the external provenance behind it. A reader who wants to check you must be able to get back to the source in one hop.

Group by topic via `ruleHasTopic`, using `topicBroaderTopic` to nest narrow topics under their parents. Rules with no topic go into a final "Unclassified" group rather than being dropped.

Escalate to `knowledge_base_get_document_text` only when a rule's `statement` is too compressed to state the obligation accurately.

## Step 3 — Produce the digest

Lead with the shape of the answer: how many rules are in force, across how many topics, and which topic carries the most `must`/`must_not` weight. Link every rule and source to its URI.

Then per topic:

### <Topic>
One line per rule, built so the obligation reads first:

> **MUST** — <statement>. *Applies to:* <roles/procedures/documents>. *When:* <condition>. *Except:* <exception>. *Within:* <deadline>. *Limit:* <min–max unit per window>. *Source:* <document, or citation and jurisdiction for an externally-originated rule>.

Omit any clause with no value rather than writing "none". Render modality as a bold uppercase token (**MUST**, **MUST NOT**, **SHOULD**, **MAY**) so scanning works. Mark rules with `origin: "regulation"` with their citation inline — a reader needs to know instantly which obligations are externally imposed and therefore not the clinic's to relax.

Where a topic carries more than roughly a dozen rules, lead the section with a one-sentence characterization of what that topic's rules collectively require, then the list.

### Notable exclusions

A short closing list of rules deliberately left out and why: `suspended` (temporarily out of force), `superseded` (name what replaced them), and any whose `effectiveFrom` is in the future (name the date they start). This is what keeps a reader from concluding the digest is incomplete.

## Guardrails

- **Never upgrade or downgrade a modality.** A `should` is not an obligation and a `must_not` is never softened to a caution. If the modality is unrecorded, say so — do not infer it from the statement's tone.
- **Reproduce quantitative limits exactly**, with their unit and window. A temperature, dose, or interval paraphrased is a limit lost.
- **Never merge a condition into a statement.** A rule that applies only to minors must not read as applying to everyone.
- **Do not include out-of-force rules in the digest body**, only in the exclusions list.
- **Absence in the knowledge base is not absence in the clinic.** Say "I don't see a recorded rule on that" and invite correction.
- **Do not offer clinical or legal interpretation.** Report the rule; the clinic applies it.
