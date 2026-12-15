# Resource Mapping Specification

## Purpose

Find the items in the knowledge base that are the same thing as a node of a graph, or very close to it. `MapResources` in `twill-ml` returns them for any graph. [extraction-document-to-graph](../extraction-document-to-graph/spec.md) uses the same search and scores to connect a new document with the knowledge base. "Resource" is the name of a KB item in the backend.

## Requirements

### Requirement: Find candidates

For each node, the mapping SHALL look for items of the same item type that the user can see in the scope of the request:

1. up to 25 items with the same or a similarly spelled name;
2. if none of them has exactly the same name, also up to 25 items with a similar meaning of the name. Letter case, accents, and white space around the name don't matter for this comparison.

Items that are already in the given graph SHALL NOT be candidates.

#### Scenario: The same name exists

- **WHEN** the knowledge base has an item of the same type with exactly the same name
- **THEN** the items with a similarly spelled name are the candidates, and no search by meaning is made

#### Scenario: Only a similar name exists

- **WHEN** a node is called `Project X`, and the knowledge base has `Project X2` and `X project`
- **THEN** both can be candidates, because the search by meaning runs as well

#### Scenario: The user can't see an item

- **WHEN** the only item with the same name is in a folder the user can't read
- **THEN** it isn't a candidate

### Requirement: Score candidates

Each candidate SHALL get a score from 0 to 1 from the similarity of the names, of the notes, and of the related items, with the weights 10, 8, and 5. What is missing on either side doesn't lower the score.

When the score filter is on, a candidate with a less similar name SHALL be kept only if its notes or its related items are similar enough. The options `mapping_score_filter_lb`, `mapping_score_filter_mb`, and `mapping_score_filter_ub` set the limits of the filter; the defaults are 0.7, 0.8, and 0.9, and 0.7 for all three when a model confirms the candidates. A request that maps single items (`MapResources`) with the option `mapping_strictly` SHALL always use 0.7, 0.8, and 0.9.

#### Scenario: Similar name, different context

- **WHEN** the score filter has the default limits, no name search found the candidate, and the names have the similarity 0.75
- **THEN** the candidate is kept only if the similarity of its notes is at least 0.8 or that of its related items at least 0.9

### Requirement: Confirmation by a language model

When the option `mapping_llm` is true, the language model from `llm_mapping_model` SHALL get the nodes with their relationships and the candidates with their names, notes, and directly related items, and give each candidate a score. The options `mapping_llm_thinking` and `mapping_llm_reasoning` turn on thinking and a written reason. The document itself isn't sent. A candidate that the model doesn't score SHALL be left out.

#### Scenario: The model rejects a candidate

- **WHEN** the model gives a candidate a score below the limit
- **THEN** the candidate isn't returned

### Requirement: MapResources returns several candidates

`MapResources` SHALL return for each node up to `mapping_topk` items, 5 by default, with their URIs and names. The best one SHALL come first. The same item can be returned for several nodes. The final score SHALL be at least `mapping_score_filter_llm`, by default 0.8 with a model and 0.7 without one.

The request can name the nodes to map; otherwise, all nodes are mapped. It can also name the graph, so that items that are in this graph aren't found by the search by meaning. Without a model, the score filter SHALL be on only when `mapping_strictly` is true, and it then uses the default limits.

#### Scenario: Several items match

- **WHEN** three items reach the limits for one node
- **THEN** all three are returned, the best one first

#### Scenario: Map one node

- **WHEN** the request names one node of a graph with twenty
- **THEN** only items for that node are returned, and the other nodes are used as its context
