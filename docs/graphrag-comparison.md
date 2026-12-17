# ContextTwill and the GraphRAG state of the art

This page compares ContextTwill with current GraphRAG systems, using the community's own terms. The system itself is described, without comparison, in [Knowledge graph extraction pipeline](extraction-pipeline.md), [Customizing ContextTwill](customization.md) and [Agent tools and the MCP server](mcp-tools.md). Statements about other systems come from their papers and documentation, listed under [Sources](#sources).

## TL;DR

Most GraphRAG systems are **batch indexers over a static corpus**: they chunk text, extract entities and relations per chunk, merge duplicates by name, and cluster the graph into communities for corpus-wide questions. ContextTwill is a **living knowledge base for a team or an individual**. Documents arrive one at a time, each one is resolved against the graph that already exists, and each one can change the state of what is already known. Its closest relatives are Graphiti/Zep (incremental, time-aware agent memory) and iText2KG (incremental construction from distilled whole documents), not Microsoft GraphRAG.

**Unique advantages**

1. **It tracks state, not only facts.** Items such as tasks, decisions, risks and goals move through a lifecycle defined per workspace. Every new document can change an item's status, also on indirect evidence, and the LLM's reason for the change is stored.
2. **A change log in real-world terms.** Every summary update also records what changed about the item in the real world, per source document, instead of silently overwriting the old description.
3. **Entity resolution that uses graph structure.** Each new entity is matched against the existing items of its type that the user can see, by label, description and 1-hop/2-hop neighbourhood similarity, then confirmed by an LLM. Matching works across languages.
4. **Compression instead of chunking.** Extraction sees the whole document in one call. Oversized documents are rewritten by an LLM into a shorter version that preserves the evidence later steps need.
5. **Plain RDF files, no graph database.** Each document is one RDF file. The files are the source of truth, and the merged view is a set of indexes derived from them. Provenance sits on every value, a document can be re-extracted or removed alone, and there is no triplestore or Neo4j to run.
6. **Document-time ordering.** Values are ordered by the date of the document that states them, so dated documents can be loaded in any order.
7. **One customization drives extraction, storage, the user interface and the agent.** A Customization Bundle (one `customization.json` with its prompts and skills) defines item types, lifecycles, views and assistant tasks, so a new domain is a new bundle, not new code. In other systems the schema only steers extraction.
8. **One memory for people and agents.** Agents read the graph through tools and write documents back through the same pipeline, and people see the same graph in kanban and table views.

**Flaws and gaps**

1. **No community detection or global search.** There are no community reports, so corpus-wide "sensemaking" questions rely on inferred parent topics, strategic tags and the agent.
2. **No fusion of lexical and vector search.** Semantic search and label search run separately, with no combined ranking or reranking.
3. **No graph query language.** Without a graph store there is no SPARQL or Cypher endpoint. Multi-hop traversal is done by the agent through tools.
4. **Relationship types are not enforced.** Relationship names are free text. This is a design choice, but it means the relationship layer is less regular than in schema-strict systems.
5. **The schema reaches extraction only through hand-written prompts.** The Customization File and the prompts must be kept in agreement by the author. Nothing checks this at run time; a script reports mismatches at authoring time. The default prompts still lean towards the board domain.
6. **No validity intervals on facts.** Status and dates are tracked per item, but individual relationships do not carry valid-from and valid-to times as in Graphiti.
7. **The ontology is specification only.** An OWL ontology and SHACL shapes describe the data model, but nothing validates against them at runtime.
8. **No published evaluation yet.** Evaluation is in progress and earlier experiments were inconclusive, so this comparison is architectural.

## Contents

- [Community vocabulary](#community-vocabulary)
- [The landscape in brief](#the-landscape-in-brief)
- [Stage-by-stage mapping](#stage-by-stage-mapping)
- [Schema handling compared](#schema-handling-compared)
- [What is unique, in detail](#what-is-unique-in-detail)
- [Flaws and gaps, in detail](#flaws-and-gaps-in-detail)
- [Sources](#sources)

## Community vocabulary

| Term | Meaning | Where it comes from |
|---|---|---|
| Indexing pipeline / graph construction | Offline phase that turns documents into a graph | Microsoft GraphRAG |
| Text unit / chunk | Fixed-size slice of a document (GraphRAG default 1,200 tokens) that is the unit of extraction | Microsoft GraphRAG, LightRAG |
| Schema-based vs schema-free extraction | Extraction constrained by a predefined schema or ontology vs open extraction | Survey of LLM-based KG construction |
| Entity resolution / deduplication / knowledge fusion | Deciding that two mentions are the same real-world thing | KG and database literature |
| Blocking (candidate generation) | Cheap retrieval of candidate matches before expensive comparison | Entity-resolution literature |
| Collective entity resolution | Using a node's neighbours, not just its name, as matching evidence | Entity-resolution literature |
| Entity summarization | Merging several descriptions of an entity into one | Microsoft GraphRAG, LightRAG ("LLM profiling") |
| Community detection / community reports | Graph clustering plus LLM summaries for global queries | Microsoft GraphRAG, Graphiti, Neo4j |
| Covariates / claims | Time-bounded statements attached to entities | Microsoft GraphRAG |
| Bi-temporal model, edge invalidation | Facts carry valid time and transaction time, contradicted facts are closed | Graphiti / Zep |
| Episode | Unit of ingestion kept as the provenance source | Graphiti / Zep |
| Local / global / hybrid retrieval, RRF | Entity-neighbourhood search, community-level search, fusion of lexical and vector results | GraphRAG, LightRAG, Graphiti |
| Agentic GraphRAG / agent memory | An LLM agent queries and writes the graph through tools | Graphiti, Cognee, MCP servers |

## The landscape in brief

| System | Unit of extraction | Schema | Entity resolution | Incremental updates | Time and state | Storage | Global queries |
|---|---|---|---|---|---|---|---|
| **Microsoft GraphRAG** | Text unit (chunk) | Entity type list in the prompt; auto prompt tuning generates domain prompts | Exact match on title and type; descriptions concatenated, then LLM-summarised | `graphrag update` merges new documents into an existing index to limit re-indexing; before 1.0 every change needed a full re-index | Optional claims (covariates) with dates | Parquet tables plus a vector store | Leiden communities and community reports; local, global and DRIFT search. LazyGraphRAG defers LLM work to query time |
| **LightRAG** | Chunk | Schema-free | Merge of identical names | Union of new nodes and edges with the existing graph, no rebuild | None | Pluggable key-value, vector and graph stores | Dual-level (low/high) keyword retrieval instead of communities |
| **LlamaIndex PropertyGraphIndex** | Chunk | `SchemaLLMPathExtractor` (strict or not), `DynamicLLMPathExtractor` (guided) | Not built in | Insert of new nodes | None | Property graph stores | Retriever composition, text-to-Cypher |
| **Neo4j LLM Graph Builder / `SimpleKGPipeline`** | Chunk; chunks linked and embedded | Node types, relationship types and allowed patterns; custom prompt instructions | Exact or fuzzy label resolvers; optional consolidation job | Per-document ingestion | None | Neo4j (labelled property graph) | Leiden communities and a global community retriever |
| **Graphiti / Zep** | Episode (message or document), with previous episodes as context | Custom entity and edge types as Pydantic models, edge type map | Hybrid candidate search (embedding and full text), then LLM duplicate judgement; summaries updated | Native, per episode | Bi-temporal edges; LLM invalidates contradicted facts | Labelled property graph (Neo4j, FalkorDB and others) | Label-propagation communities; BM25, vector and graph search with RRF, MMR and rerankers |
| **iText2KG** | "Semantic blocks" from a Document Distiller that rewrites each document by a blueprint | Blueprint (JSON schema) | Exact match, then cosine-similarity threshold against the global entity set | Native, per document | None | Neo4j | None |
| **Cognee** | Chunk | Optional OWL ontology used to ground and validate entity types | Ontology name and type matching | Native | None | Graph and vector stores | Graph completion search |
| **ContextTwill** | **Whole document**, or an **LLM-compressed** rewrite when it is too long | **Customization Bundle**: item types, lifecycle properties and views in one file, with per-domain prompts. Relationship names open | **Lexical and embedding blocking, weighted label/description/neighbourhood score, LLM confirmation** against the existing graph; cross-lingual | **Native, per document**; nodes keep their identifiers across documents | **Lifecycle status per item with stored reasoning; real-world summary diffs**; item date, document date and write time kept apart | **One RDF file per document, no graph database**; derived indexes are the merged view | No communities. Inferred parent topics, strategic tags, open-items overview, agent tools |

## Stage-by-stage mapping

The stages are described in [Knowledge graph extraction pipeline](extraction-pipeline.md).

| ContextTwill stage | Community term | Most similar to | What is different in ContextTwill |
|---|---|---|---|
| Convert PDF and Office files, split very long ones by pages | Document loading | Everyone | Splitting is coarse (page ranges, not token chunks) and only a fallback for very long documents. Text and Markdown files go straight to extraction. |
| Compression of long documents | Document distillation; long-context extraction | iText2KG Document Distiller | The LLM rewrites the document into a token-bounded, information-dense version that explicitly preserves what later steps need (names and aliases, decisions and their state, owners, deadlines, negations, contradictions) and resolves pronouns. Extraction then sees one coherent text, which avoids the cross-chunk coreference and duplicate-entity problems that chunk-based systems repair later by merging. iText2KG fills a fixed blueprint; ContextTwill keeps the document's narrative. |
| Per-workspace prompt set | Domain adaptation / prompt tuning | GraphRAG auto prompt tuning and custom prompts | Prompts are written by hand per workspace type and fall back, file by file, to defaults. |
| Entity extraction | Schema-guided entity extraction | GraphRAG entity extraction; Graphiti custom entity types | One call over the whole document. Extracted entities are mostly **operational items** (task, decision, risk, goal, problem, question) besides named entities; most systems extract people, organizations, places and events. |
| In-document relation extraction | Relation extraction, open IE with a guided catalog | LlamaIndex `DynamicLLMPathExtractor` (guided, not strict) | Relationship names are free text guided by a catalog in the prompt. The design deliberately does not depend on an LLM following a relation schema exactly. |
| Entity linking against the existing graph | Entity resolution with blocking, collective evidence and an LLM judge | Graphiti entity resolution; iText2KG matcher | Candidates are existing items of the same type, found by lexical label search and, when no name matches exactly, by embedding search with a multilingual model. They are scored by a weighted mix of label, description and **1-hop/2-hop neighbourhood similarity**, filtered by graded thresholds, and **confirmed by an LLM** that assigns at most one existing node per concept. GraphRAG and LightRAG merge only identical names; Graphiti does not use neighbourhood structure as evidence; iText2KG uses a single cosine threshold. |
| Relation extraction with graph context | Context-aware relation extraction | iText2KG "global context" relation extraction | The most similar existing entities are retrieved and described to the LLM, so it can link new facts to old items and build relationships that span documents. |
| Status and property assessment | Entity state tracking; knowledge update | Graphiti edge invalidation | Graphiti closes contradicted *facts* (edges) with timestamps. ContextTwill moves *items* through a domain **lifecycle** (in the `product-dev` bundle, for example, from `proposed`, `planned`, `active` or `blocked` to `completed`, `rejected` or `superseded`), also on indirect evidence, and stores the LLM's **reasoning** with the change. |
| Item summary update with diff | Entity summarization | GraphRAG description summarization; Graphiti summary updates | Besides the new summary, the LLM writes a **diff of what changed in the real world**, kept per source document as a change log. |
| Graph write | KG materialisation | GraphRAG (file-based index); Cognee (OWL grounding) | **RDF instead of a labelled property graph, files instead of a database.** One RDF file per document, nodes shared across files by identifier, every value linked to its source document. Values are ordered by document date, not load order. |
| Indexing | Vector and lexical index | Graphiti, Neo4j local retriever | The indexes are derived from the RDF files and are also the merged view of the graph. Search runs one kNN query per passage of the query text, with filters, and combines the result lists with RRF; a separate label search covers names. Lexical and vector results are not fused, unlike Graphiti (BM25, vector and graph distance with RRF/MMR). |
| Agent tools and write-back | Agentic GraphRAG / agent memory | Graphiti/Zep memory API and MCP server; Cognee | Agents use MCP tools to read, and what they write goes through the same extraction pipeline as any document. |

## Schema handling compared

The format is described in [Customizing ContextTwill](customization.md).

| Concern | Microsoft GraphRAG | LlamaIndex `SchemaLLMPathExtractor` | Neo4j `SimpleKGPipeline` | Graphiti (Zep) | ContextTwill |
|---|---|---|---|---|---|
| Entity types | `entity_types` list injected into the extraction prompt | `possible_entities` | `node_types` in the schema | Custom entity types as Pydantic models | Item types in the Customization File, spelled out in the extraction prompt of the same bundle |
| Relationship types | Free-text relationship descriptions | `possible_relations` plus a validation schema of allowed triples | `relationship_types` plus `patterns` (allowed source/type/target triples) | Custom edge types plus an edge type map | Open relationship names guided by a catalog in the prompt; typed declarations are documentation only, by choice |
| Node properties | None beyond descriptions (optional claims) | Entity properties | Typed node properties | Fields of the Pydantic model | Properties with datatypes, enumerated values and **roles** (lifecycle, summary, importance, date) |
| Prompt customization | Prompt tuning, automatic or manual | Custom extraction prompt | Custom prompt template | Custom instructions | A folder of prompt templates per workspace type, with per-file fallback to defaults |
| Schema enforcement | None | Optional strict mode drops non-conforming triples | Schema-based pruning of the extracted graph | Typed extraction into the declared models | None: the graph stores what the prompts produce, the interface shows what the Customization File declares |
| Temporal / state handling | None | None | None | Bi-temporal edges with invalidation | A lifecycle property with open and closed phases, re-assessed on every new document |
| Drives the interface and the agent | No | No | No | No | Yes: views, item detail, filters, assistant tool definitions and task catalog |

In short: the extraction steps resemble Microsoft GraphRAG and LightRAG (LLM extraction of entities and relations, then summarization), the guided but non-strict schema resembles LlamaIndex's dynamic extractor, whole-document extraction with distillation resembles iText2KG, and incremental resolution with state over time is closest to Graphiti/Zep.

## What is unique, in detail

Each point names the closest relative, so the claim is not overstated.

1. **Built for state, not only for facts.** The question is not "what does the corpus say" but "what is the current state of the things we track". Lifecycle values are tagged open or closed, each new document can move an existing item through its lifecycle, and the reason is stored. The graph is closer to an event-sourced work tracker than to a static entity graph. Graphiti is the only mainstream system that models change over time, and it does so through validity of individual facts, not through domain lifecycles of items.
2. **Real-world change log.** The diff written at each summary update is an explicit record of what happened to an item, per document. In GraphRAG, LightRAG and Graphiti, description merging replaces the old text.
3. **Entity resolution that uses graph structure.** Matching combines lexical and embedding blocking, a neighbourhood (collective) similarity score and LLM confirmation. It runs for every new document, against the existing items of the same type that the user can see, and works across languages. Most GraphRAG systems merge only identical names inside one batch. A match that resolution misses can be repaired by hand, because the owner or an administrator of a workspace can merge items.
4. **Compression instead of chunking.** Whole-document extraction keeps context that is spread across a text, as in meeting minutes, and reduces duplicate entities at the source. iText2KG's Document Distiller is the closest idea.
5. **RDF files per document, no graph database.** The files are the source of truth: every index is derived from them and can be rebuilt. Provenance and document-level replacement come from the layout itself, the data stays in an open standard, and deployment needs no triplestore or Neo4j. Almost every other GraphRAG stack is a labelled property graph in a graph database. Cognee reads OWL ontologies but does not store RDF. Microsoft GraphRAG is also file-based, but with Parquet tables rebuilt per index run.
6. **Document-time ordering of claims.** Item date (when it happens), document date (when it was stated) and write time (when it was stored) are kept apart, and the latest document wins, so history can be backfilled in any order as long as the documents carry dates. A document without a date counts as stated when it is processed, and two documents with the same date have no defined winner. Graphiti's bi-temporal model is richer for facts; ContextTwill applies the idea to item properties.
7. **One customization for extraction, storage, interface and agent.** Item types, properties and views live in one Customization File per workspace, which forms a bundle with a folder of prompts and a folder of skills. Three details have no counterpart in the schemas of GraphRAG, Graphiti, LlamaIndex or Neo4j, which only steer extraction:
   - **Property roles.** Platform code asks for the property with the role `lifecycle`, `summary`, `importance` or `dateTime` instead of a property name, so it stays domain-agnostic. A few lookups still go by identifier: `itemDate`, `itemEnteredKB`, `strategicCategory` and the lifecycle value `deleted`.
   - **Two kinds of items.** Each type is structural knowledge (people, products, topics, facts) or transactional (tasks, decisions, problems, risks). Transactional items are what the assistant lists as open work.
   - **Localization in the schema.** Labels can be given per interface language, and the file sets the workspace's content language. Extraction writes in that language whatever the language of the document, which is why entity resolution has to work across languages.
8. **Record, do not reject.** Extraction output is never filtered against the schema. A type or value that only the prompt knows is still stored, indexed and shown with a neutral style. Strict modes in LlamaIndex and Neo4j drop such data; ContextTwill trades strictness for never losing extracted knowledge.
9. **Shared understanding rather than opaque agent memory.** Every description, status and summary links to its source document, agents return these links, and people browse the same graph the agents use.

## Flaws and gaps, in detail

- **No community detection or global search.** There are no Leiden or label-propagation communities and no community reports. Corpus-wide questions rely on inferred parent topics, strategic tags, the open-items overview and the agent. This fits an operational knowledge base, but ContextTwill is not directly comparable on GraphRAG's global sensemaking benchmarks.
- **No fusion of lexical and vector results.** Graphiti and the Neo4j retrievers combine both rankings. This is a known area for improvement.
- **No graph query language.** There is no SPARQL or Cypher endpoint, so multi-hop questions depend on the agent's tool use.
- **Relationship types are not enforced, by design.** Enforcement is not planned. The intended direction is to keep relationship explanations as facts linked to the subject and object, which is close to Graphiti's edges that carry a fact description. Typed relationships remain a possible experiment.
- **The schema reaches extraction only through prompts.** The extraction service does not read the Customization File; item types and statuses are written into the per-type prompts by hand. Nothing compares prompts and file at run time; the authoring-time script `check-customization.py` reports where they disagree, by comparing their text. The default prompts are flavoured by the board domain, and a few behaviours are still tied to specific property identifiers instead of roles.
- **No validity intervals on relationships.** Status changes and item dates cover much of the need, but relationships do not carry valid-time intervals as Graphiti's do.
- **Ontology as specification only.** Nothing validates the graph against the OWL ontology or SHACL shapes at runtime.
- **No published evaluation yet.** Evaluation is in progress; earlier experiments were inconclusive.

## Sources

- Edge et al., *From Local to Global: A Graph RAG Approach to Query-Focused Summarization* (Microsoft GraphRAG), 2024. https://arxiv.org/abs/2404.16130
- Microsoft GraphRAG, default dataflow. https://microsoft.github.io/graphrag/index/default_dataflow
- Microsoft GraphRAG, command line reference (`update`). https://microsoft.github.io/graphrag/cli/
- Microsoft GraphRAG, prompt tuning. https://microsoft.github.io/graphrag/prompt_tuning/overview
- Microsoft Research, *Moving to GraphRAG 1.0*. https://www.microsoft.com/en-us/research/blog/moving-to-graphrag-1-0-streamlining-ergonomics-for-developers-and-users/
- Microsoft Research, *LazyGraphRAG*. https://www.microsoft.com/en-us/research/blog/lazygraphrag/
- Guo et al., *LightRAG: Simple and Fast Retrieval-Augmented Generation*, 2024. https://arxiv.org/abs/2410.05779
- Rasmussen et al., *Zep: A Temporal Knowledge Graph Architecture for Agent Memory* (Graphiti), 2025. https://arxiv.org/abs/2501.13956
- Graphiti, custom entity and edge types. https://help.getzep.com/graphiti/core-concepts/custom-entity-and-edge-types
- LlamaIndex, Property Graph Index guide. https://developers.llamaindex.ai/python/framework/module_guides/indexing/lpg_index_guide/
- LlamaIndex, property graph with a predefined schema. https://developers.llamaindex.ai/python/examples/property_graph/property_graph_advanced/
- Neo4j, LLM Knowledge Graph Builder, 2025 release. https://neo4j.com/blog/developer/llm-knowledge-graph-builder-release/
- Neo4j, *GraphRAG Python package: Knowledge Graph Builder user guide*. https://neo4j.com/docs/neo4j-graphrag-python/current/user_guide_kg_builder.html
- Lairgi et al., *iText2KG: Incremental Knowledge Graphs Construction Using Large Language Models*, 2024. https://arxiv.org/abs/2409.03284
- Cognee, ontology support. https://docs.cognee.ai/guides/ontology-support
- Peng et al., *Graph Retrieval-Augmented Generation: A Survey*, 2024. https://arxiv.org/abs/2408.08921
- Bian, *LLM-empowered knowledge graph construction: A survey*, 2025. https://arxiv.org/abs/2510.20345
