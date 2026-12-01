import json
from abc import ABC, abstractmethod
from typing import Self, Tuple

from cm.core import CmLogger
from cm.json_formats import JsValueObj


# def md_to_text(md):
#     import markdown
#     from bs4 import BeautifulSoup
#     html = markdown.markdown(md)
#     soup = BeautifulSoup(html, features='html.parser')
#     return soup.get_text()


class LlmResultParser[T](ABC):
    @abstractmethod
    def parse_json_object(self, json_object: dict[str, JsValueObj]) -> Self:
        pass

    @property
    @abstractmethod
    def logger(self) -> CmLogger:
        pass

    @abstractmethod
    def build(self) -> Tuple[T, int]:
        pass


def parse_llm_result[T](ndjson_response: str, parser: LlmResultParser[T], ndjson: bool) -> T:
    tries = 0
    lines = ndjson_response.splitlines() if ndjson else [ndjson_response]
    for line in lines:
        start_index = line.find('{')
        end_index = line.rfind('}')
        if start_index == -1 or end_index == -1 or start_index > end_index:
            continue
        tries += 1
        json_str = line[start_index: end_index + 1]
        try:
            obj = json.loads(json_str)
            parser = parser.parse_json_object(obj)
        except (json.JSONDecodeError, KeyError, TypeError, ValueError) as e:
            parser.logger.error(f"JSON Object parsing error for: {json_str} with error {e}")
            # Skip malformed lines or lines with incorrect data types/structure
            continue

    result, size = parser.build()
    if tries > size:
        parser.logger.warning(f"Warning: Total JSON object documents: {tries}, parsed: {size}")
        parser.logger.info(ndjson_response)

    return result
