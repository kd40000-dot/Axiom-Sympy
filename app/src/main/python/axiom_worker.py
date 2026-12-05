"""Run Mathics on one long-lived pthread with an explicitly sized C stack.

CPython 3.10 uses native stack space for recursive Python evaluation. Mathics
sets a much larger Python recursion limit than a normal Android JVM thread
can safely accommodate. threading.stack_size configures actual Python-created
threads, unlike Java's advisory Thread stack-size argument.
"""
from concurrent.futures import Future
from queue import Queue
from threading import Lock, Thread, current_thread, stack_size

STACK_BYTES = 32 * 1024 * 1024
_queue = Queue()
_start_lock = Lock()
_worker = None


def _loop():
    while True:
        function, future = _queue.get()
        if future.set_running_or_notify_cancel():
            try:
                future.set_result(function())
            except BaseException as exc:
                future.set_exception(exc)


def _ensure_worker():
    global _worker
    with _start_lock:
        if _worker is not None and _worker.is_alive():
            return _worker
        # The setting affects subsequently created Python threads; restore
        # immediately so unrelated threads keep their default stack sizes.
        previous_size = stack_size()
        try:
            stack_size(STACK_BYTES)
            thread = Thread(target=_loop, name="AxiomMathics", daemon=True)
            thread.start()
            _worker = thread
        finally:
            stack_size(previous_size)
        return _worker


def run_on_worker(function):
    worker = _ensure_worker()
    if current_thread() is worker:
        return function()
    future = Future()
    _queue.put((function, future))
    return future.result()
