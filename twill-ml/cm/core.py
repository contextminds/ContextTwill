import io
import itertools
import logging
import time
import jinja2
from collections.abc import Sized
from datetime import datetime, timezone
from typing import Callable, Optional, Protocol, List, Iterator, Iterable, Collection, Tuple, Any

logging.basicConfig(
    format='%(asctime)s %(levelname)s %(message)s',
    level=logging.INFO,
    force=True
)


class MixinBase:
    def __init__(self, **kwargs):
        super().__init__()


def singleton(cls):
    instances = {}

    def get_instance(*args, **kwargs):
        if cls not in instances:
            instances[cls] = cls(*args, **kwargs)
        return instances[cls]

    return get_instance


def optional[T](f: Callable[[], T], or_else: T = None, or_else_lazy: Callable[[], T] = None) -> Optional[T] | T:
    try:
        return f()
    except (TypeError, AttributeError, KeyError, IndexError):
        if or_else is not None:
            return or_else
        if or_else_lazy is not None:
            return or_else_lazy()
        return None


def get_optional[T](x: Optional[T]) -> T:
    if x is None:
        raise ValueError("Value is None")
    return x


def get_or_else[T](value: Optional[T], default_func: Callable[[], T]) -> T:
    return value if value is not None else default_func()


class CmLogger:
    def __init__(self, name: str, with_task_id: bool = False):
        self.name = name
        self.with_task_id = with_task_id
        if with_task_id:
            self.task_id = str(round(time.time() * 1000))  # Unix epoch milliseconds used as a log correlation ID.

    @staticmethod
    def _escape(msg: str) -> str:
        if len(msg) > 1 and msg.startswith('[') and msg.endswith(']'):
            # Vezmeme vnitřní část řetězce
            inner_content = msg[1:-1]
            # Escapujeme vnitřní závorky
            escaped_content = inner_content.replace('[', r'\[').replace(']', r'\]')
            return f"[{escaped_content}]"
        return msg

    def _msg(self, *msg: str) -> str:
        msgs: Iterator[str] = itertools.chain([self.name], [self.task_id] if self.with_task_id else [], msg)
        return " ".join([f"[{self._escape(x)}]" for x in msgs])

    def info(self, *msg: str):
        logging.info(self._msg(*msg))

    def warning(self, *msg: str):
        logging.warning(self._msg(*msg))

    def error(self, *msg: str):
        logging.error(self._msg(*msg))


def how_long[T](f: Callable[[], T], names: str | list[str], logger: CmLogger = None) -> T:
    if logger is None:
        logger = CmLogger("Timer")
    start_time = time.time()  # Unix epoch seconds used only to measure elapsed time.
    res = f()
    duration = (time.time() - start_time) * 1000  # Elapsed milliseconds.
    name: list[str]
    if isinstance(names, str):
        name = [names]
    else:
        name = names
    logger.info(*name, f"{duration:.2f}")
    return res


class Option[T]:
    x: Optional[T]

    def __init__(self, x: Optional[T]):
        self.x = x

    def map[A](self, f: Callable[[T], Optional[A]]) -> "Option[A]":
        if self.x is not None:
            return Option(f(self.x))
        return self

    def filter(self, f: Callable[[T], bool]) -> "Option[T]":
        if self.x is not None and f(self.x):
            return self
        return Option(None)

    def get_or_else(self, f: Callable[[], T]) -> T:
        if self.x is not None:
            return self.x
        return f()


class FileReader(Protocol):

    @property
    def file_name(self) -> str:
        ...

    def read(self, size: int) -> bytes:
        """
        Read data from file
        :param size: number of bytes to read
        """
        ...

    def close(self):
        ...


class TextFileReader(FileReader):
    _filename: str
    _bytes: io.BytesIO

    def __init__(self, filename: str, text: str):
        self._filename = filename
        self._bytes = io.BytesIO(text.encode())

    @property
    def file_name(self) -> str:
        return self._filename

    def read(self, size: int) -> bytes:
        return self._bytes.read(size)

    def close(self):
        return self._bytes.close()


class BytesFileReader(FileReader):
    _filename: str
    _bytes: io.BytesIO

    def __init__(self, filename: str, data: bytes):
        self._filename = filename
        self._bytes = io.BytesIO(data)

    @property
    def file_name(self) -> str:
        return self._filename

    def read(self, size: int) -> bytes:
        return self._bytes.read(size)

    def close(self):
        return self._bytes.close()


class LocalFileReader(FileReader):
    _path: str
    _file: io.BufferedReader

    def __init__(self, path: str):
        self._path = path
        self._file = open(path, 'rb')

    @property
    def file_name(self) -> str:
        return self._path

    def read(self, size: int) -> bytes:
        return self._file.read(size)

    def close(self):
        self._file.close()


def get_list_item[T](x: List[T], i: int, default: Optional[T] = None) -> Optional[T]:
    return x[i] if 0 <= i < len(x) else default


def opt_to_it[T](data: Optional[T]) -> Iterator[T]:
    if data is not None:
        yield data


def is_empty[T](iterable: Iterable[T]) -> Tuple[bool, Iterable[T]]:
    if isinstance(iterable, Sized):
        if len(iterable) == 0:
            return True, iterable  # type: ignore
        return False, iterable  # type: ignore

    iterator = iter(iterable)

    try:
        head = next(iterator)
        if iterator is iterable:
            return False, itertools.chain([head], iterator)
        else:
            return False, iterable
    except StopIteration:
        return True, []


def reciprocal_rank_fusion[T](search_results: Iterable[Iterable[T]], k=60) -> list[tuple[T, float]]:
    rrf_scores = {}

    for results_list in search_results:
        for rank, entity_id in enumerate(results_list, start=1):
            if entity_id not in rrf_scores:
                rrf_scores[entity_id] = 0

            rrf_scores[entity_id] += 1 / (k + rank)

    sorted_entities = sorted(rrf_scores.items(), key=lambda x: x[1], reverse=True)
    return sorted_entities


def template(path: str, **kwargs: Any) -> str:
    with open(path, "r", encoding="utf-8") as f:
        t = jinja2.Template(f.read())
        return t.render(**kwargs)


def required[T](x: Optional[T], name: str) -> T:
    if x is None:
        raise ValueError(f"Value '{name}' is required.")
    return x


def timestamp_to_iso_datetime(timestamp: int | float, milliseconds: Optional[bool] = None) -> str:
    """Format a Unix timestamp expressed in milliseconds, seconds, or an explicitly selected unit."""
    if milliseconds is None:
        # Unit inference is retained for legacy callers; new boundary code should pass it explicitly.
        milliseconds = abs(timestamp) >= 10_000_000_000
    seconds = timestamp / 1000 if milliseconds else timestamp
    return datetime.fromtimestamp(seconds, tz=timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def iso_datetime_to_timestamp(date_time: str, milliseconds: bool = True) -> int:
    """Parse an ISO date to Unix epoch milliseconds by default, or seconds when requested."""
    normalized_date_time = date_time.strip()
    if normalized_date_time.endswith("Z"):
        normalized_date_time = f"{normalized_date_time[:-1]}+00:00"

    parsed_date_time = datetime.fromisoformat(normalized_date_time)
    if parsed_date_time.tzinfo is None:
        parsed_date_time = parsed_date_time.replace(tzinfo=timezone.utc)

    timestamp = parsed_date_time.timestamp()
    return round(timestamp * 1000) if milliseconds else round(timestamp)


class View[T](Iterable[T]):
    def __init__(self, generator_factory: Optional[Callable[[], Iterator[T]]] = None,
                 collection: Optional[Iterable[T]] = None):
        self._factory = generator_factory
        self._collection = collection

    @classmethod
    def from_collection(cls, x: Collection[T]):
        return cls(collection=x)

    @classmethod
    def from_iterator(cls, x: Callable[[], Iterator[T]]):
        return cls(generator_factory=x)

    def __iter__(self):
        if self._collection is not None:
            return iter(self._collection)
        if self._factory is not None:
            return self._factory()
        return iter([])

    def __bool__(self):
        if self._collection is not None:
            return bool(self._collection)
        if self._factory is not None:
            try:
                next(self._factory())
                return True
            except StopIteration:
                return False
        return False
