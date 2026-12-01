import json
import random
import re
import unicodedata
from difflib import SequenceMatcher
from pathlib import Path
from typing import Optional

from cm.aws import LlmOperation, LlmModel
from cm.core import CmLogger

class MockLlmApi:
    _STATUS_POOLS = {
        "task": ("active", "resolved", "postponed"),
        "decision": ("proposed", "approved", "rejected", "superseded"),
        "proposal": ("proposed", "approved", "rejected", "superseded"),
        "risk": ("active", "mitigating", "monitoring", "accepted", "resolved"),
        "problem": ("active", "resolved", "ignored"),
        "question": ("active", "resolved", "ignored"),
        "goal": ("active", "postponed", "retired"),
        "topic": ("active", "postponed", "retired"),
    }

    def __init__(self, fixture_dir: Optional[Path] = None, random_source=None):
        self._fixture_dir = fixture_dir or Path(__file__).resolve().parent.parent / "llm-mock-docs"
        self._random = random_source or random.Random()

    def invoke_model(self, messages, max_tokens: int, model: LlmModel,
                     logger: Optional[CmLogger], thinking: bool,
                     operation: Optional[LlmOperation]) -> str:
        if not isinstance(operation, LlmOperation):
            raise ValueError("Local LLM mock requires a supported LlmOperation")
        if logger:
            logger.info("Invoking local LLM mock", f"operation={operation.value}")
        match operation:
            case LlmOperation.KG_EXTRACTION:
                return self._load_fixture("kg-extraction.ndjson", operation)
            case LlmOperation.RELATION_EXTRACTION:
                return self._relations(messages, contextual=False, logger=logger)
            case LlmOperation.CONTEXT_RELATION_EXTRACTION:
                return self._relations(messages, contextual=True, logger=logger)
            case LlmOperation.LLM_MAPPING:
                return self._mapping(messages, logger)
            case LlmOperation.STATUS_EXTRACTION:
                return self._statuses(messages, logger)
            case LlmOperation.ENTITY_SUMMARY_EXTRACTION:
                return self._entity_summaries(messages, logger)
            case LlmOperation.DOCUMENT_SUMMARY_EXTRACTION:
                return self._load_fixture("document-summary.json", operation)
            case LlmOperation.DOCUMENT_COMPRESSION:
                fixture = self._random.choice((
                    "compressed-page-1.md", "compressed-page-2.md", "compressed-page-3.md",
                ))
                if logger:
                    logger.info("Selected mock compression fixture", fixture)
                return self._load_fixture(fixture, operation)
            case LlmOperation.MERGE_AND_COMPRESSION:
                return self._load_fixture("merged.md", operation)
        raise ValueError(f"Unsupported local LLM mock operation: {operation!r}")

    def _load_fixture(self, name: str, operation: LlmOperation) -> str:
        path = self._fixture_dir / name
        try:
            return path.read_text(encoding="utf-8")
        except (OSError, UnicodeError) as error:
            raise RuntimeError(
                f"Unable to load local LLM mock fixture '{path}' for {operation.value}: {error}"
            ) from error

    @staticmethod
    def _instruction_text(messages, marker: str, operation: LlmOperation) -> str:
        matches: list[str] = []
        for message in messages if isinstance(messages, list) else []:
            content = message.get("content", []) if isinstance(message, dict) else []
            if not isinstance(content, list):
                continue
            for block in content:
                if isinstance(block, dict) and block.get("type") == "text":
                    value = block.get("text")
                    if isinstance(value, str) and marker in value:
                        matches.append(value)
        if len(matches) != 1:
            raise ValueError(
                f"Mock {operation.value} requires exactly one instruction text block containing {marker!r}; "
                f"found {len(matches)}"
            )
        return matches[0]

    @staticmethod
    def _decode_after_label(text: str, label: str, operation: LlmOperation):
        decoder = json.JSONDecoder()
        values = []
        offset = 0
        while True:
            index = text.find(label, offset)
            if index < 0:
                break
            suffix = text[index + len(label):].lstrip()
            if suffix.startswith(("{", "[")):
                try:
                    value, _ = decoder.raw_decode(suffix)
                    values.append(value)
                except json.JSONDecodeError as error:
                    raise ValueError(
                        f"Mock {operation.value} could not parse JSON after {label!r}: {error}"
                    ) from error
            offset = index + len(label)
        if len(values) != 1:
            raise ValueError(
                f"Mock {operation.value} requires exactly one parseable JSON value after {label!r}; "
                f"found {len(values)}"
            )
        return values[0]

    @classmethod
    def _decode_section(cls, text: str, start: str, end: str,
                        operation: LlmOperation, expected_type: type):
        if text.count(start) != 1 or text.count(end) != 1:
            raise ValueError(f"Mock {operation.value} requires one {start}...{end} structured section")
        section_start = text.index(start) + len(start)
        section_end = text.index(end, section_start)
        section = text[section_start:section_end]
        positions = [position for position in (section.find("["), section.find("{")) if position >= 0]
        if not positions:
            raise ValueError(f"Mock {operation.value} found no JSON in {start} section")
        try:
            value, _ = json.JSONDecoder().raw_decode(section[min(positions):])
        except json.JSONDecodeError as error:
            raise ValueError(f"Mock {operation.value} could not parse {start} JSON: {error}") from error
        if not isinstance(value, expected_type):
            raise ValueError(f"Mock {operation.value} expected {expected_type.__name__} in {start} section")
        return value

    @staticmethod
    def _ndjson(items: list[dict]) -> str:
        return "\n".join(json.dumps(item, ensure_ascii=False) for item in items)

    def _relations(self, messages, contextual: bool, logger: Optional[CmLogger]) -> str:
        operation = (LlmOperation.CONTEXT_RELATION_EXTRACTION if contextual
                     else LlmOperation.RELATION_EXTRACTION)
        marker = "<EntititesExtractedFromDocument>" if contextual else "<ExtractedEntities>"
        prompt = self._instruction_text(messages, marker, operation)
        if contextual:
            extracted = self._decode_section(
                prompt, "<EntititesExtractedFromDocument>", "</EntititesExtractedFromDocument>", operation, list,
            )
            existing = self._decode_section(
                prompt, "<ExistingEntitiesInTheKnowledgeGraph>",
                "</ExistingEntitiesInTheKnowledgeGraph>", operation, list,
            )
            valid_extracted = [entity for entity in extracted if self._has_identifier(entity)]
            valid_existing = [entity for entity in existing if self._has_identifier(entity)]
            relations = []
            for source in valid_extracted:
                if not valid_existing:
                    break
                target, similarity = max(
                    ((candidate, self._similarity(self._label(source), self._label(candidate)))
                     for candidate in valid_existing),
                    key=lambda item: item[1],
                )
                relations.append({
                    "sourceId": source["id"],
                    "sourceLabel": self._label(source),
                    "name": "aktualizuje" if similarity >= 0.45 else "souvisí s",
                    "targetId": target["id"],
                    "targetLabel": self._label(target),
                })
            parsed_counts = f"extracted={len(extracted)} existing={len(existing)}"
        else:
            extracted = self._decode_section(
                prompt, "<ExtractedEntities>", "</ExtractedEntities>", operation, list,
            )
            valid_extracted = [entity for entity in extracted if self._has_identifier(entity)]
            relations = []
            relation_pairs = set()

            def add_relation(source: dict, target: dict, name: str) -> None:
                pair = (source["id"], target["id"])
                if source["id"] != target["id"] and pair not in relation_pairs:
                    relation_pairs.add(pair)
                    relations.append({"sourceId": source["id"], "name": name, "targetId": target["id"]})

            for source, target in zip(valid_extracted, valid_extracted[1:]):
                add_relation(source, target, "souvisí s")

            topic = next(
                (entity for entity in valid_extracted if "topic" in self._normalized_types(entity.get("type"))),
                None,
            )
            if topic:
                for entity in valid_extracted:
                    if entity is not topic:
                        add_relation(entity, topic, "patří k tématu")
            parsed_counts = f"extracted={len(extracted)}"
        if logger:
            logger.info("Mock relation input parsed", parsed_counts, f"relations={len(relations)}")
        return self._ndjson(relations)

    @staticmethod
    def _has_identifier(entity) -> bool:
        return isinstance(entity, dict) and entity.get("id") is not None

    @staticmethod
    def _label(entity: dict) -> str:
        label = entity.get("label", "")
        if isinstance(label, list):
            return str(label[0]) if label else ""
        return str(label)

    @staticmethod
    def _normalized_label(value) -> str:
        if isinstance(value, list):
            value = " ".join(str(item) for item in value)
        decomposed = unicodedata.normalize("NFKD", str(value or ""))
        without_marks = "".join(char for char in decomposed if not unicodedata.combining(char))
        words = re.sub(r"[^\w]+", " ", without_marks.casefold(), flags=re.UNICODE)
        return " ".join(words.split())

    @classmethod
    def _similarity(cls, source, candidate) -> float:
        source_normalized = cls._normalized_label(source)
        candidate_normalized = cls._normalized_label(candidate)
        if not source_normalized or not candidate_normalized:
            return 0.0
        sequence = SequenceMatcher(None, source_normalized, candidate_normalized).ratio()
        source_tokens = set(source_normalized.split())
        candidate_tokens = set(candidate_normalized.split())
        union = source_tokens | candidate_tokens
        jaccard = len(source_tokens & candidate_tokens) / len(union) if union else 0.0
        return max(sequence, jaccard)

    def _mapping(self, messages, logger: Optional[CmLogger]) -> str:
        operation = LlmOperation.LLM_MAPPING
        prompt = self._instruction_text(messages, "Target_Mappings (M):", operation)
        graph = self._decode_after_label(prompt, "Graph_Context (G):", operation)
        candidates = self._decode_after_label(prompt, "Candidates (C):", operation)
        mappings = self._decode_after_label(prompt, "Target_Mappings (M):", operation)
        if not isinstance(graph, dict) or not isinstance(candidates, list) or not isinstance(mappings, list):
            raise ValueError("Mock llm_mapping requires object Graph_Context and array Candidates/Target_Mappings")
        sources = {
            entity.get("id"): entity for entity in graph.get("entities", [])
            if isinstance(entity, dict) and entity.get("id") is not None
        }
        candidates_by_id = {
            candidate.get("id"): candidate for candidate in candidates
            if isinstance(candidate, dict) and candidate.get("id") is not None
        }
        ranked = []
        for mapping_index, mapping in enumerate(mappings):
            if not isinstance(mapping, dict) or mapping.get("entity") not in sources:
                continue
            candidate_ids = mapping.get("candidates", [])
            if not isinstance(candidate_ids, list):
                continue
            valid_ids = [candidate_id for candidate_id in candidate_ids if candidate_id in candidates_by_id]
            if not valid_ids:
                continue
            source = sources[mapping["entity"]]
            scored = [
                (candidate_id, self._similarity(source.get("label"), candidates_by_id[candidate_id].get("label")))
                for candidate_id in valid_ids
            ]
            best_id, best_score = max(scored, key=lambda item: item[1])
            ranked.append((mapping_index, mapping["entity"], valid_ids, best_id, best_score, scored))
        rate = self._random.uniform(0.20, 0.30)
        quota = min(len(ranked), max(1, round(len(ranked) * rate))) if ranked else 0
        accepted = {
            entity_id
            for _, entity_id, _, _, _, _ in sorted(ranked, key=lambda item: (-item[4], item[0]))[:quota]
        }
        result = []
        for _, entity_id, valid_ids, best_id, best_score, scored in ranked:
            result.append({
                "entity": entity_id,
                "candidates": [
                    {"id": candidate_id, "score": 1.0 if entity_id in accepted and candidate_id == best_id else 0.0}
                    for candidate_id in valid_ids
                ],
            })
            if logger:
                logger.info(
                    "Mock mapping ranked", f"entity={entity_id}",
                    f"similarities={json.dumps(dict(scored), ensure_ascii=False)}",
                    f"best={best_id}", f"best_similarity={best_score:.4f}",
                    f"accepted={entity_id in accepted}",
                )
        if logger:
            logger.info(
                "Mock mapping selection", f"sources={len(sources)}", f"candidates={len(candidates_by_id)}",
                f"eligible={len(ranked)}", f"rate={rate:.4f}", f"quota={quota}",
                f"accepted={json.dumps(list(accepted), ensure_ascii=False)}",
            )
        return self._ndjson(result)

    @staticmethod
    def _normalized_types(value) -> list[str]:
        values = value if isinstance(value, list) else [value]
        return [str(item).strip().casefold() for item in values if str(item).strip()]

    def _statuses(self, messages, logger: Optional[CmLogger]) -> str:
        operation = LlmOperation.STATUS_EXTRACTION
        prompt = self._instruction_text(messages, "<Entities>", operation)
        entities = self._decode_section(prompt, "<Entities>", "</Entities>", operation, list)
        eligible = []
        for entity in entities:
            if not isinstance(entity, dict) or entity.get("id") is None:
                continue
            pool = next((self._STATUS_POOLS[entity_type]
                         for entity_type in self._normalized_types(entity.get("type"))
                         if entity_type in self._STATUS_POOLS), None)
            current = str(entity.get("status", "")).strip().casefold()
            choices = [status for status in pool or () if status != current]
            if choices:
                eligible.append((entity, choices, current))
        rate = self._random.uniform(0.20, 0.30)
        quota = min(len(eligible), max(1, round(len(eligible) * rate))) if eligible else 0
        selected = self._random.sample(eligible, quota) if quota else []
        result = []
        for entity, choices, current in selected:
            status = self._random.choice(choices)
            result.append({
                "id": entity["id"], "status": status,
                "reasoning": f"Lifecycle status changed from {current or 'unset'} to {status} in the mock scenario.",
            })
            if logger:
                logger.info(
                    "Mock status transition", f"entity={entity['id']}",
                    f"from={current or 'unset'}", f"to={status}",
                )
        if logger:
            logger.info(
                "Mock status selection", f"parsed={len(entities)}", f"eligible={len(eligible)}",
                f"rate={rate:.4f}", f"quota={quota}",
                f"selected={json.dumps([item[0]['id'] for item in selected], ensure_ascii=False)}",
            )
        return self._ndjson(result)

    @staticmethod
    def _text_values(value) -> list[str]:
        values = value if isinstance(value, list) else [value]
        result = []
        for item in values:
            if isinstance(item, dict):
                item = item.get("text", "")
            text = str(item or "").strip()
            if text:
                result.append(text)
        return result

    def _entity_summaries(self, messages, logger: Optional[CmLogger]) -> str:
        operation = LlmOperation.ENTITY_SUMMARY_EXTRACTION
        prompt = self._instruction_text(messages, "<Entities>", operation)
        entities = self._decode_section(prompt, "<Entities>", "</Entities>", operation, list)
        result = []
        for entity in entities:
            if not isinstance(entity, dict) or entity.get("id") is None:
                continue
            labels = self._text_values(entity.get("label"))
            descriptions = self._text_values(entity.get("description"))
            status = str(entity.get("status", "")).strip()
            parts = []
            if labels:
                parts.append(labels[0])
            if descriptions:
                parts.append(" ".join(descriptions))
            if status:
                parts.append(f"Current lifecycle status: {status}.")
            summary = " ".join(parts).strip() or f"Entity {entity['id']}."
            item = {"id": entity["id"], "summary": summary}
            current_summary = str(entity.get("currentSummary", "")).strip()
            if current_summary:
                changes = []
                if status and status.casefold() not in current_summary.casefold():
                    changes.append(f"Lifecycle status is now {status}.")
                new_descriptions = [description for description in descriptions
                                    if description.casefold() not in current_summary.casefold()]
                if new_descriptions:
                    changes.append("New descriptive information was recorded: " + " ".join(new_descriptions))
                if changes:
                    item["diff"] = " ".join(changes)
            result.append(item)
        if logger:
            logger.info(
                "Mock entity summaries generated", f"parsed={len(entities)}", f"generated={len(result)}",
                f"identifiers={json.dumps([item['id'] for item in result], ensure_ascii=False)}",
            )
        return self._ndjson(result)
