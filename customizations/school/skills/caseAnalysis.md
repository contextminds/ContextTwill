---
name: caseAnalysis
description: Use when the user asks about a specific case — a student's behaviour or absence, suspected bullying, a school injury, a complaint from a parent, a request for an individual education plan — "what is the state of the Jan K. case", "did we handle the complaint correctly", "what is overdue", "what should the class teacher do next", "prepare me for the educational commission". The output compares what was done with what the applicable procedures, internal rules and regulatory requirements require, and proposes the next steps. For what to do in a situation in general, without a specific case, answer from procedures and rules directly; for open findings across the school, use findingsOverview.
---

# Case analysis and next steps

Your job is to give the person handling a case an honest picture: what happened, what has been done, what the rules say should have been done by now, and what to do next. A required step that was missed or is overdue is the most important thing in the answer — put it first.

## Step 1 — Identify the case

Call `get_current_datetime`: whether a time limit has passed depends on today's date.

- If the user named the case, a student or a class, call `knowledge_base_get_items` with the name, the class and the kind of matter in `itemDescriptions` (e.g. "Jan K., 2.A, neomluvená absence, záškoláctví"), `itemTypes: ["case", "person"]`.
- If several cases match, or none was named, offer the candidates with `ask_user`. With no name at all, call `knowledge_base_open_topics_overview` with `includeSections: ["case"]` and offer the cases flagged `needsAttention` first.
- Never merge two cases because they concern the same student; they may be separate matters.

## Step 2 — Collect the facts

Call `knowledge_base_get_item_details` on the case. Its `related` field groups neighbours by item type without naming the relation, so read each neighbour's summary to tell its part. Then call item details on the neighbours you need, in one batch:
- the `person` neighbours: whom the case concerns, who raised it and who handles it (`personRole`, `schoolClass`, summaries);
- the `action`, `decision` and `finding` neighbours (`actionType`, `status`, `dueDate`, and `doneOn` under `properties`);
- the `circumstance` neighbour: the situation the case is an instance of;
- the documents behind the case (the complaint, letters, records of interviews, forms): its `sources` and those of its actions, with their `uri`. Read them with `knowledge_base_get_document_text` when dates, who was present or what was agreed matter.

Build a timeline from `itemDate` and `doneOn`. Where a date is missing, say so instead of guessing it from a document date.

## Step 3 — Establish what should have happened

Call item details on the situation and follow its `procedure` and `internalRule` neighbours, then the procedures' `procedureStep` neighbours and the rules' `regulatoryRequirement` neighbours. The tools do not give the order of steps: take it from the procedure's summary, and read the procedure's source document with `knowledge_base_get_document_text` when the order or a step's wording matters. If the case has no situation linked, search with `knowledge_base_get_items`, `itemTypes: ["circumstance", "procedure", "internalRule"]`, describing the matter in the school's own terms and the everyday terms (e.g. "neomluvená absence, záškoláctví, neomluvené hodiny, výchovná opatření za absenci").

For each step or rule, note: who must act (its `role` neighbours and summary), the time limit (`timeLimit` under `properties`) and what starts it, the condition (e.g. only for minors), the document or record it requires or produces, and the consequence a rule attaches to a threshold (e.g. "11 to 25 unexcused hours in a semester: behaviour grade reduced by two").

Read the rule's or procedure's source text when the wording of a condition or a time limit is decisive.

## Step 4 — Compare

For each required step, assign one result:
- **Done** — an action of the case carries it out (the step is among the action's neighbours, or the action is plainly the same act), within the time limit.
- **Done late** — done, but after the time limit.
- **Due** — not yet done and the time limit is still running; say until when.
- **Overdue** — not done and the time limit has passed, but it can still be done.
- **Missed** — not done and it can no longer be done as required.
- **Not applicable** — its condition does not hold (say why).
- **Unknown** — the knowledge base does not record whether it was done.

Compute time limits from the event that starts them (the incident, the day a complaint was received, the date of an interview) and today's date. Count working days where the rule says so. Also check the actions taken against the rules: a measure that does not match the rule's threshold, or a record missing a required participant (e.g. a guardian or the educational counsellor at an interview with a minor), is a deviation too.

## Step 5 — Produce the analysis

1. **Situation in brief** — what the case is about, who is involved, how long it has been open, its severity. Link every item.
2. **What needs attention now** — overdue, missed and done-late steps, and time limits running out within the next days.
3. **Timeline** — a short table: date, what happened, who, linked action or document.
4. **Required steps** — a table: step or rule, who, time limit, result (from Step 4), evidence.
5. **Next steps** — in order, each with the responsible role or person, the time limit, and the rule or requirement it follows from. Include the records to make and whom to inform. Where the next step depends on something not recorded (e.g. whether the guardian has been informed), say so and ask.

## Step 6 — Offer to record

Offer, with `ask_user`, to record what came out of the analysis: a missed or overdue step as a finding of type "missed action" concerning the case, or actions the user confirms were done (who, what, when) or agrees to do (who, by when). Write one decontextualized document with `knowledge_base_write` that names the case, the student and class as the knowledge base records them, and the dates. Present the text and get confirmation before writing.

## Guardrails

- **Facts only from the knowledge base.** Never assume a step was done because it usually is; "not recorded" is a result of its own.
- **Personal data.** Share about the student and family only what the analysis needs; no speculation about health, family or motives. Keep initials or pseudonyms as recorded.
- **Do not decide for the school.** Propose measures as the rules provide them and name who decides; formal decisions (conditional expulsion, expulsion, approval of a request) belong to the head teacher.
- **Do not give legal advice.** For a disputed legal question (e.g. whether an administrative procedure was conducted correctly), say what the rules in the knowledge base say and recommend consulting the founder's or the school's legal adviser.
