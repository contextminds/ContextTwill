from __future__ import annotations

import threading
import time
import traceback
import uuid
from abc import ABC, abstractmethod
from collections import deque
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Callable, Optional, Iterable, Generic, TypeVar, Any, TYPE_CHECKING

from cm.core import CmLogger

if TYPE_CHECKING:
    from cm.json_formats import JsonWriter, JsValue

T = TypeVar('T')


@dataclass(frozen=True)
class TaskLog:
    timestamp: float  # Unix epoch seconds from time.time().
    name: str
    message: str

    @classmethod
    def create(cls, name: str, message: str) -> "TaskLog":
        return cls(timestamp=time.time(), name=name, message=message)  # Unix epoch seconds.


@dataclass(frozen=True)
class PartialResult(Generic[T]):
    timestamp: float  # Unix epoch seconds from time.time().
    name: str
    data: T
    json_writer: JsonWriter[T]

    def to_json(self) -> JsValue:
        from cm.json_formats import JsLiteral, JsObject

        return JsObject(
            # Partial-result JSON keeps the external timestamp in Unix epoch milliseconds.
            ("timestamp", JsLiteral(int(self.timestamp * 1000))),
            ("name", JsLiteral(self.name)),
            ("data", self.json_writer.write(self.data))
        )

    @classmethod
    def create(cls, name: str, data: T, json_writer: JsonWriter[T]) -> "PartialResult":
        return cls(timestamp=time.time(), name=name, data=data, json_writer=json_writer)  # Unix epoch seconds.


@dataclass(frozen=True)
class SuccessfulResult(Generic[T]):
    timestamp: float  # Unix epoch seconds from time.time().
    data: T


@dataclass(frozen=True)
class ErrorResult:
    timestamp: float  # Unix epoch seconds from time.time().
    msg: str


@dataclass(frozen=True)
class TaskSnapshot(Generic[T]):
    started_at: float  # Unix epoch seconds from time.time().
    logs: Iterable[TaskLog]
    total_steps: float
    current_step: float
    partial_results: Iterable[PartialResult]
    result: Optional[SuccessfulResult[T] | ErrorResult]


class TaskType(Generic[T], ABC):
    pass


class TaskFiller(Generic[T], ABC):
    @abstractmethod
    def enqueue_log(self, log: TaskLog, step: Optional[float] = None, delta_step: Optional[float] = None):
        pass

    @abstractmethod
    def enqueue_partial_result(self, partial_result: PartialResult):
        pass

    @property
    @abstractmethod
    def total_steps(self) -> float:
        pass

    @total_steps.setter
    @abstractmethod
    def total_steps(self, value: float):
        pass

    @property
    @abstractmethod
    def current_step(self) -> float:
        pass

    @current_step.setter
    @abstractmethod
    def current_step(self, value: float):
        pass


class EmptyTaskFiller(Generic[T], TaskFiller[T]):
    def enqueue_log(self, log: TaskLog, step: Optional[float] = None, delta_step: Optional[float] = None):
        pass

    def enqueue_partial_result(self, partial_result: PartialResult):
        pass

    @property
    def total_steps(self) -> float:
        return 0.0

    @total_steps.setter
    def total_steps(self, value: float):
        pass

    @property
    def current_step(self) -> float:
        return 0.0

    @current_step.setter
    def current_step(self, value: float):
        pass


class TestTaskFiller(TaskFiller[Any]):
    def __init__(self):
        self._logger = CmLogger("TestTaskFiller")
        self._total_steps = 1.0
        self._step = 0.0
        self._partial_results: list[PartialResult[Any]] = []

    def enqueue_log(self, log: TaskLog, step: Optional[float] = None, delta_step: Optional[float] = None):
        if step:
            self._step = step
        elif delta_step:
            self._step += delta_step
        self._logger.info(f"{log.name} ({int((self._step / self.total_steps) * 100)}%): {log.message}")

    def enqueue_partial_result(self, partial_result: PartialResult):
        self._partial_results.append(partial_result)

    def print_partial_results(self, print_json: bool = False):
        for partial_result in self._partial_results:
            print(f"-------- PARTIAL RESULT: {partial_result.name} ---------")
            if print_json:
                print(partial_result.to_json().to_json_str())
            else:
                print(partial_result.data)

    @property
    def total_steps(self) -> float:
        return self._total_steps

    @total_steps.setter
    def total_steps(self, value: float):
        self._total_steps = value

    @property
    def current_step(self) -> float:
        return self._step

    @current_step.setter
    def current_step(self, value: float):
        self._step = value

    def clear(self):
        self._total_steps = 1.0
        self._step = 0.0
        self._partial_results = []


class Task(Generic[T], TaskFiller[T]):
    _id: str
    _started_at: float
    _logs: deque[TaskLog]
    _total_steps: float
    _current_step: float
    _partial_results: deque[PartialResult]
    _result: Optional[SuccessfulResult[T] | ErrorResult]
    _task_type: TaskType[T]

    def __init__(self, task_type: TaskType[T]):
        self._id = str(uuid.uuid4())
        self._started_at = time.time()  # Unix epoch seconds.
        self._logs = deque()
        self._total_steps = 0.0
        self._current_step = 0.0
        self._partial_results = deque()
        self._result = None
        self._task_type = task_type

    @property
    def task_type(self) -> TaskType[T]:
        return self._task_type

    @property
    def id(self) -> str:
        return self._id

    @property
    def started_at(self) -> float:
        return self._started_at

    @property
    def current_step(self) -> float:
        return self._current_step

    @current_step.setter
    def current_step(self, value: float):
        self._current_step = (
            value if value < self._total_steps or self._total_steps == 0.0 else self._total_steps) if value > 0.0 else 0.0

    def enqueue_log(self, log: TaskLog, step: Optional[float] = None, delta_step: Optional[float] = None):
        self._logs.append(log)
        if step is not None:
            self.current_step = step
        elif delta_step is not None:
            self.current_step = self.current_step + delta_step

    def dequeue_logs(self) -> list[TaskLog]:
        x = []
        try:
            while True:
                x.append(self._logs.popleft())
        except IndexError:
            pass
        return x

    def enqueue_partial_result(self, partial_result: PartialResult):
        self._partial_results.append(partial_result)

    def dequeue_partial_result(self) -> list[PartialResult]:
        x = []
        try:
            while True:
                x.append(self._partial_results.popleft())
        except IndexError:
            pass
        return x

    @property
    def result(self) -> Optional[SuccessfulResult[T] | ErrorResult]:
        return self._result

    def success(self, result: T):
        if self._total_steps > 0.0:
            self._current_step = self._total_steps
        self._result = SuccessfulResult(time.time(), result)  # Unix epoch seconds.

    def error(self, msg: str):
        if self._total_steps > 0.0:
            self._current_step = self._total_steps
        self._result = ErrorResult(time.time(), msg)  # Unix epoch seconds.

    @property
    def total_steps(self) -> float:
        return self._total_steps

    @total_steps.setter
    def total_steps(self, value: float):
        self._total_steps = value if value > 0.0 else 0.0


class TaskManager:
    _executor: ThreadPoolExecutor
    _tasks: dict[str, Task]
    _lock: threading.Lock
    _result_ttl: int
    _closed: bool

    def __init__(self, max_workers: int, result_ttl_seconds: int = 300):
        self._executor = ThreadPoolExecutor(max_workers=max_workers)
        self._tasks = {}
        self._lock = threading.Lock()
        self._result_ttl = result_ttl_seconds
        self._closed = False

        self._gc_thread = threading.Thread(target=self._gc_loop, daemon=True)
        self._gc_thread.start()

    def _gc_loop(self):
        while not self._closed:
            time.sleep(10)
            with self._lock:
                now = time.time()  # Unix epoch seconds; result TTL is configured in seconds.
                keys_to_delete = []
                for task_id, task in self._tasks.items():
                    res = task.result
                    if res is not None:
                        if now - res.timestamp > self._result_ttl:
                            keys_to_delete.append(task_id)
                for task_id in keys_to_delete:
                    del self._tasks[task_id]

    def _worker_wrapper(self, task: Task[T], func: Callable[[TaskFiller[T]], T]):
        try:
            task.success(func(task))
        except Exception as e:
            traceback.print_exc()
            task.error(str(e))

    def close(self):
        self._closed = True
        self._executor.shutdown()

    def submit_task(self, task_type: TaskType[T], func: Callable[[TaskFiller[T]], T]) -> str:
        task = Task(task_type)
        with self._lock:
            while self._tasks.get(task.id) is not None:
                task = Task(task_type)
            self._tasks[task.id] = task
        self._executor.submit(self._worker_wrapper, task, func)
        return task.id

    def get_task_info(self, task_type: TaskType[T], task_id: str) -> Optional[TaskSnapshot[T]]:
        with self._lock:
            task = self._tasks.get(task_id)
            if task is not None and task.task_type == task_type:
                snapshot = TaskSnapshot(
                    started_at=task.started_at,
                    total_steps=task.total_steps,
                    current_step=task.current_step,
                    logs=task.dequeue_logs(),
                    partial_results=task.dequeue_partial_result(),
                    result=task.result
                )
                if snapshot.result is not None:
                    del self._tasks[task.id]
                return snapshot
        return None
