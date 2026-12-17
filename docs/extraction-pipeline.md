# Knowledge graph extraction pipeline

ContextTwill is a general-purpose GraphRAG knowledge base for companies, teams and individuals. It turns documents (plans, notes, meeting minutes, reports, or documents an AI agent writes back) into a knowledge graph that both people and AI agents read. This page describes how a document becomes nodes, relationships and properties in that graph, and how the pipeline is configured. For how this design relates to other GraphRAG systems, see [ContextTwill and the GraphRAG state of the art](graphrag-comparison.md); for the schema and views, see [Customization](customization.md).

In short, the pipeline does **LLM-based knowledge graph construction** with **domain-specific, prompt-encoded schemas**, **incremental entity resolution** against the existing graph, and **lifecycle state tracking** of items across documents. The result is stored as one RDF file per document with per-claim provenance. The merged view across documents is a set of indexes derived from those files, which people and agents search.

## Contents

- [At a glance](#at-a-glance)
- [Stages in detail](#stages-in-detail)
- [What the graph looks like](#what-the-graph-looks-like)
- [Configuration](#configuration)
- [Known limitations](#known-limitations)
- [Code map](#code-map)

## At a glance

```mermaid
flowchart TD
    U[Upload or agent write-back] --> Q[Task queue<br/>PostgreSQL]
    Q -->|PDF or Office file| P[Preprocessing<br/>convert to PDF, split into overlapping page ranges]
    Q -->|text or Markdown| X
    P -->|one part| X
    P -->|several parts| C[LLM compression<br/>merge into one token-bounded text]
    C --> X
    subgraph D2G [DocToGraph]
        X[1. Entity extraction<br/>whole document, one call] --> R[2. In-document relation extraction]
        R --> M[3. Entity resolution<br/>candidates + scoring + LLM confirmation]
        M --> RC[4. Relation extraction with KG context]
        RC --> S[5. Status / property assessment]
        S --> SU[6. Node summary update + diff]
        SU --> DS[7. Document summary]
    end
    DS --> W[Graph write<br/>RDF Turtle, one file per document]
    W --> I["Indexing<br/>derived indexes: labels, notes, embeddings"]
    I --> A[Agents and UI<br/>MCP tools, semantic search]
    A -->|knowledge_base_write| U
```

| # | Stage | Component | Output |
|---|---|---|---|
| 0 | Upload and queue | Ingestion orchestrator | Extraction task in a queue |
| 1 | Preprocessing (PDF and Office files only) | Orchestrator + PDF converter | PDF parts (≤ 50 pages, 2 pages overlap) |
| 2 | Compression (only for multi-part documents) | ML service | One Markdown text within a token budget |
| 3 | DocToGraph: extraction, resolution, enrichment | ML service | Entities, relationships, mappings, properties, summaries |
| 4 | Graph write | Orchestrator → backend | One RDF file per document |
| 5 | Indexing | Backend + ML service | Derived indexes, the merged view of all documents: labels, notes, embeddings |
| 6 | Consumption | Agent tools, MCP server | Answers that link back to items and sources |

## Stages in detail

### 0. Upload and queue

A document arrives through the UI or through the agent tool `knowledge_base_write`. The file is stored and an extraction task is put on a persistent queue; workers claim tasks and drive the rest of the pipeline. The user confirms a **document date** at upload, which the frontend can prefill with an LLM guess. That date matters later: it orders claims from different documents.

### 1. Preprocessing

PDF and Office files are converted to PDF, and long PDFs are split into overlapping page ranges (50 pages, 2 pages of overlap by default). PDFs are passed to the model natively, so layout, tables and images are visible to the extractor rather than a lossy text dump.

Plain-text and Markdown files skip this stage and the next one and go to extraction as text. That includes the documents an agent writes back.

### 2. Compression instead of chunking

Extraction works on **the whole document in one call**, not on chunks. When a document is too long for that, each part is rewritten by an LLM into an information-dense Markdown text, and the parts are merged and compressed again into one text that fits a token budget (up to 20 parts). A document that splits into more than 20 parts fails; it is not cut.

The compression prompt is written for the downstream task: it must keep the evidence needed for entities, relationships, entity linking, lifecycle states and real-world changes, and must not add facts. This is a form of **query-agnostic, task-aware context compression**: it trades some recall on very long documents for extraction that sees the whole document's context at once (no cross-chunk coreference problem, no chunk-merge step).

### 3. DocToGraph

DocToGraph runs in the ML service as an asynchronous task that the worker polls. Entity extraction always runs. Entity resolution runs when the request asks for mapping to the existing graph, and each of the other steps is switched by an option (see [Configuration](#configuration)). If a step fails, the whole task fails and no partial graph is written.

Every LLM call reads its prompt from the workspace's [Customization Bundle](glossary.md#customization-bundle): the prompts of the workspace's type, falling back file by file to the defaults. The same code therefore serves different domains.

#### 3.1 Entity extraction

One LLM call over the whole document returns NDJSON lines of `{id, label, type, desc, metadata}`.

- `type` is the [item type](glossary.md#item-type) (for example: topic, question, named entity, event, fact, task, problem, decision, claim, risk, goal). An entity that comes back without a type becomes a `topic`, and the prompts' "named entity" is stored as the item type `entity`. A document that the text mentions (a policy, a report, earlier minutes) is extracted as `authoredText`, the item type of an uploaded document, in the bundles whose prompt lists that type.
- `desc` is what *this document* says about the entity. It is kept as a dated note, not merged into a single description (see [What the graph looks like](#what-the-graph-looks-like)).
- `metadata` carries typed properties that the bundle defines, for example `itemDate`, a due date in a personal bundle, or a strategic category in a company bundle.

The prompt also asks the model to add **named entities that other entities mention** (a problem "timing of Project Helios" also yields "Project Helios") and to **infer generalized parent entities** ("Products" above a specific product). It tells the model to keep topics time-independent ("Risk management", not "Risk management update March 2022") so that later documents attach updates to the same node instead of creating new ones.

#### 3.2 In-document relation extraction

A second call extracts relationships among the entities from step 3.1. Their names are free text, guided by a catalog of preferred relationship types written in the prompt (open relation extraction with soft guidance rather than a closed relation schema).

#### 3.3 Entity resolution (entity linking to the existing graph)

This is where incremental graph construction happens: each new entity is either linked to an existing node (it takes that node's URI) or becomes a new node.

1. **Blocking / candidate generation.** Candidates are existing items of the same item type that the uploading user can see. A lexical label search in OpenSearch finds items with the same or a similarly spelled name. If none of them has exactly the same name (compared trimmed, lowercased and ASCII-folded), a k-nearest-neighbour search over embeddings (`paraphrase-multilingual-MiniLM-L12-v2`) adds items whose names are close in meaning. Only an exact name makes the semantic search unnecessary, because "Project X2" is spelled like "Project X" and is still a different thing.
2. **Scoring.** Each candidate gets a weighted score from three signals:

   | Signal | Weight | What is compared |
   |---|---|---|
   | Label similarity | 10 | New label vs. candidate labels (and, with a small penalty, vs. candidate notes) |
   | Description similarity | 8 | New description vs. candidate notes |
   | Neighbourhood similarity | 5 | Entities around the new node in this document vs. the candidate's 1-hop and 2-hop neighbours in the graph, with a penalty when hop distances differ; the top half of matches are averaged |

   A three-band filter decides which candidates survive: a very similar label is enough on its own; a moderately similar label needs support from the description or the neighbourhood; a weakly similar label needs strong support. Uploaded documents are sent with the limits 0.5 / 0.6 / 0.7 and up to 13 candidates per entity.
3. **LLM adjudication.** Surviving pairs go to an LLM with the document's local graph, the candidates' descriptions and related concepts, and a scoring rubric (1.0 = same concept regardless of language or level of detail). Pairs scoring at least 0.9 are accepted. The match is one to one in both directions: each new entity is linked to at most one existing item, and each existing item to at most one entity of the document. When two entities are confirmed for the same item, the one with the higher score gets it, and the other falls back to its next confirmed candidate or stays new. The prompt is explicitly **cross-lingual**, so an English "Pricing strategy" can resolve to a Czech "Cenová strategie".

The neighbourhood signal is a structural (collective) entity-resolution feature: two "Jaguar" nodes are told apart by what they are connected to, not only by their text.

Resolution can still keep two items apart that are the same thing. That is corrected by hand: the owner or an administrator of a workspace can merge items, and the item that remains takes over the relationships and properties of the others in every graph of the workspace.

#### 3.4 Relation extraction with KG context

The step first looks for existing items whose names are close in meaning to the names of the entities just extracted, and keeps up to 100 of them. The LLM gets them together with the document and adds the relationships the document supports: an update or follow-up, a cause or consequence, a subtopic or parent topic. An existing item that gets a relationship joins the document's graph, so the following steps see it too. If no similar item is found, the step is skipped.

This is how a decision in this week's notes gets connected to the risk raised three documents ago, even when the current document does not name that risk.

#### 3.5 Status and property assessment

The LLM sees, for each entity, its existing labels and descriptions, the **current values** of its properties in the graph, the new description from this document, and the relevant relationships. It returns updated values for the properties that the bundle's status prompt covers: the lifecycle status, and whatever other properties the bundle assesses at this point (priority, due date, the validity period of a strategic item, ...). Only those properties are set. With `status_extraction_reasoning` on, the model also returns its reasoning, which is stored as the note `statusChangedReason`.

The lifecycle values belong to the bundle. In the `product-dev` bundle, for example, the open values include `draft`, `proposed`, `planned`, `active` and `blocked`, and the closed ones include `approved`, `completed`, `rejected` and `superseded`. The `board` bundle has no `completed` and closes work as `resolved`.

The step covers every entity in the document's graph: the ones extracted from the document and the existing items that steps 3.3 and 3.4 brought in. An existing item that the document does not name can therefore still change state, when the change follows from what the document says. An entity for which the model returns nothing keeps its values.

This step is what makes the graph a picture of the **current state** of work rather than a pile of facts: in a `product-dev` workspace, a task proposed in January and reported done in March ends up `completed`, with both documents as sources.

#### 3.6 Node summary update with change diff

For entities linked to existing nodes, the LLM rewrites the node's `summary` with the new information and emits a `diff`: what changed **in the real world** (not in the text). The diff is stored as the note `summaryDiff`, giving each item a readable change history, one entry per source document.

#### 3.7 Document summary

A final call writes a plain summary of the document, which becomes the summary of the document's own node.

### 4. Graph write (RDF)

The result is turned into RDF Turtle and saved through the backend.

There is **no graph database or triplestore**. Each document becomes its own RDF file, and these files are the **source of truth**. The merged view across them is a set of derived indexes, described in the next section, and every index can be rebuilt from the files. Documents can therefore be added, replaced or removed one file at a time. The graph of one document holds at most 3,000 items and relationships.

- Each document gets its **own graph** (one RDF file). Nodes are shared across documents through their URIs, so a node resolved in step 3.3 accumulates statements from every document that mentions it.
- The document itself is a node (item type `authoredText`) with its file location and summary.
- A node's item type is stored as its semantic type (`rdf:type`); relationships become edges between node URIs.
- Descriptions and property values are written as **notes**: reified, timestamped values with a group (the property name) and `srcDocument` provenance metadata.

### 5. Indexing

Saving a document's graph updates the indexes. All of them are **derived**: the RDF files stay the source of truth, and an index that is lost or out of date is rebuilt from them. Three kinds matter here:

- a full-text index of item names, for exact and near-exact name lookup;
- an embedding index with one record for each name and each note of an item, which also carries the item type, statuses, tags, graph and folder scopes for filtering;
- lookup tables in the backend's database, for listing and filtering items.

Because the RDF lives in per-document files, these indexes are also what joins them: together they are the **merged view of the graph** that entity resolution and agents search.

Retrieval is semantic. The query text is split into passages, and each passage runs its own nearest-neighbour search over the embedding index, with filters on item type, status and modification time. Matches below a similarity floor are dropped, and the result lists are combined by rank (**Reciprocal Rank Fusion**), so an item that more passages find, and at better positions, comes first. A separate label search covers exact and normalized name matches. The lexical and vector results are **not fused into one hybrid ranking** yet; see [Known limitations](#known-limitations).

### 6. Consumption and write-back

Agents read the graph through tools (also exposed as an MCP server), described in [Agent tools and the MCP server](mcp-tools.md). Every workspace has `knowledge_base_get_items` (semantic search returning items with status, dates, summary, latest change, sources and related items), `knowledge_base_get_item_details` (neighbours, change history, all source documents), `knowledge_base_open_topics_overview` (open items by type), `knowledge_base_get_document_text` and `knowledge_base_write`. Two more depend on the workspace's customization: `knowledge_base_get_strategy_context` exists when the Customization File declares a `strategicCategory` property, and `activate_skill` when the workspace has a [skill catalog](contracts/assistant-skill-catalog.md). What the tools return is defined in [Assistant tool results](contracts/assistant-tool-results.md).

A write creates a document that goes through **this same pipeline**, so agent memory and human documents share one graph, one schema and one provenance model.

## What the graph looks like

The graph keeps several kinds of time apart (see [Entity dates](contracts/entity-dates.md)):

| Time | Meaning | Also known as |
|---|---|---|
| `itemDate` | When the decision was made or the event happened, as stated by the document, with honest precision (`2024-06-11`, `2024-06`, `2024-Q2`, `2024`). A new item whose text states no date takes the confirmed document date | Valid time / event time |
| Claim date | The document's date; the status values and content notes written from that document carry it | Assertion time |
| `itemEnteredKB` | The day the item first entered the knowledge base, written once | Ingestion time of the item |
| Write stamp (`dc:modified`) | When the KB last touched the item | Transaction time |

Lists are sorted by a derived creation date: the `itemDate` of a new item, else the document date, else the moment of ingestion. A decision from 2019 that is uploaded today is therefore listed at its 2019 position. This date is a sort key only and is never shown.

The current value of a property is the **latest note by claim date**, not by upload order. Uploading an old document after a newer one does not overwrite the newer state, as long as both documents carry a date. [Entity dates](contracts/entity-dates.md#9-known-residual-caveats) lists the exceptions: a document without a date counts as dated at the moment it is processed, two documents with the same date have no defined winner, and `itemDate` itself is replaced only by a more precise value.

Each value keeps its source: any status, description or summary change can be traced to the document (and file) it came from. Agents return these sources with their answers, so a person can check what an answer rests on.

## Configuration

Two layers control the pipeline.

**Pipeline options** (the values sent with uploaded documents; see the [Code map](#code-map) for the file):

| Option | Value for uploads | Effect |
|---|---|---|
| `relation_extraction` | on | Step 3.2 |
| `mapping_llm`, `mapping_llm_reasoning` | on | LLM adjudication in step 3.3 |
| `mapping_topk` | 13 | Candidates per entity |
| `mapping_score_filter_lb` / `_mb` / `_ub` | 0.5 / 0.6 / 0.7 | Three-band candidate filter |
| `mapping_score_filter_llm` | 0.9 | LLM acceptance threshold |
| `relation_extraction_with_context` | on | Step 3.4 |
| `status_extraction`, `status_extraction_reasoning` | on | Step 3.5 and its stored reasoning |
| `summary_extraction` | on | Step 3.6 |
| `doc_summary_extraction` | on | Step 3.7 |
| `*_thinking` | mostly on | Extended reasoning per step |
| `llm_max_output_tokens` | 64000 | Output budget per call |
| `language` | the workspace's content language | Language of labels, descriptions and summaries |

The extraction service has its own defaults for options that a request leaves out, for example 0.7 for all three limits of the candidate filter when an LLM confirms the candidates. They are specified in [extraction-resource-mapping](../openspec/specs/extraction-resource-mapping/spec.md) and [extraction-document-to-graph](../openspec/specs/extraction-document-to-graph/spec.md).

**Customization Bundle** (per `typeId`): the Customization File `customization.json` defines item types, properties (with roles such as lifecycle, summary, date), notes, views and AI tasks, and the bundle's `prompts/` folder holds the extraction prompts for that domain. An installation reads both from `data/customizations/<typeId>/`. The bundles that come with ContextTwill are in [`customizations/`](../customizations/): `board`, `product-dev`, `personal`, `school` and `clinic-rules-compliance-2`. The worker adds `prompts_folder`, `language` and `company_name` to the options for each task. See [Customizing ContextTwill](customization.md) for the format, and the README section [Workspace templates and customizations](../README.md#workspace-templates-and-customizations) for the folders of an installation.

## Known limitations

- **The schema is enforced only through prompts.** The ML service does not read `customization.json`; item types and properties reach extraction through the hand-written prompts of each bundle. Nothing compares the two at run time. The authoring-time script `check-customization.py` reports where they disagree (see [Authoring a customization](customization-authoring.md#checks)).
- **Relationship types are open by choice.** `model.relationshipTypes` in `customization.json` is not read; relationships are extracted as free text guided by the prompt catalog. The current design view is that LLMs do not comply with a relationship schema reliably enough to depend on it, so the explanation of a relationship is better kept as facts linked to its subject and object. Typed relations remain a subject for future experiments.
- **No hybrid fusion in retrieval.** Lexical label search and embedding search run separately; fusing them (for example BM25 + kNN with RRF) is a known area for improvement.
- **The ontology is a specification, not a runtime check.** The RDF vocabulary is described by an [OWL ontology](datamodels/graph-schema.ttl) and [SHACL shapes](datamodels/graph-shapes.ttl), but nothing validates the graph against them at runtime.
- **No graph query language.** Without a graph database there is no SPARQL or Cypher endpoint; multi-hop questions are answered by agents traversing neighbours through tools.
- **No community detection or community summaries.** Global questions rely on inferred parent topics, strategic tags and the open-items overview instead.
- **Cost and latency.** Up to seven LLM calls per document (more with compression), most with extended thinking on by default.
- **Very long documents** are compressed, which can drop details, and a document that splits into more than 20 parts fails.
- **Documents written by an agent get different options.** A document written through `knowledge_base_write` is currently sent with a shorter set of options than an upload, so the candidate filter of step 3.3 uses the service defaults (0.7 for all three limits) and step 3.7 does not run. This is not intended and will be aligned with uploads.
- **Running extractions do not survive a restart.** A DocToGraph task lives in the memory of the ML service, so a restart of that service loses the tasks in progress.
- **No published evaluation yet.** Evaluation of extraction and resolution quality is in progress; earlier experiments were inconclusive.

## Code map

The sections above describe the workflow; this table is the only place that points into the implementation.

| Concern | Location |
|---|---|
| Queue, worker | `twill-apache/scripts/docmap-api/TaskQueueManager.php`, `Worker.php`, `LlmTaskHandler.php` |
| Preprocessing, compression call, graph write | `twill-apache/scripts/docmap-api/document_mapper.php` |
| Pipeline options | `twill-apache/scripts/docmap-api/settings/default_llm_options.json.php`, `twill-ml/cm/options.py` |
| DocToGraph orchestration | `twill-ml/api.py`, `twill-ml/cm/ml_ops.py` |
| Extraction steps | `twill-ml/cm/doc2kg.py`, `relations_extraction.py`, `status_extraction.py`, `summary_extraction.py`, `document_summary_extraction.py`, `document_compression.py` |
| Entity resolution | `twill-ml/cm/kg_mapper.py`, `kg_mapper_llm.py`, `kg_context_fetcher.py` |
| Customization Bundles | `customizations/<typeId>/` (bundled with ContextTwill), `data/customizations/<typeId>/` (in an installation) |
| Prompts | `twill-ml/prompts/` (defaults), `customizations/<typeId>/prompts/` (per domain), resolved by `cm/prompt_files.py` |
| Prompt per step | `compress.txt`, `merge-and-compress.txt` (2), `kg-extraction.txt` (3.1), `kg-relations-extraction.txt` (3.2), `kg-mapping.txt` (3.3), `kg-relations-extraction-with-context.txt` (3.4), `status-extraction.txt` (3.5), `summary-extraction.txt` (3.6), `doc-summary-extraction.txt` (3.7) |
| Indexing and search | `twill-ml/cm/opensearch.py`, `embeddings.py` |
| RDF file storage | `twill-api/` |
| Agent tools, MCP | `twill-apache/scripts/llm-api/tools/` |
