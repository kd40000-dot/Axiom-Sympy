"""A local Wolfram-language session. Only execute explicitly trusted user input."""
import json
import sys
from threading import get_ident
from axiom_worker import run_on_worker

from axiom_context import NotebookSession
from mathics.core.evaluation import Evaluation
from mathics.core.load_builtin import import_and_load_builtins

def _initialize_builtins():
    from axiom_dsolve import install
    install()
    import_and_load_builtins()


run_on_worker(_initialize_builtins)


class NotebookEvaluation(Evaluation):
    # evaluate_as_in_cli also returns a Result on parser failure or comment-only
    # input, with the PREVIOUS line number. Mark actual evaluation explicitly.
    did_evaluate = False

    def evaluate(self, *args, **kwargs):
        self.did_evaluate = True
        return super().evaluate(*args, **kwargs)

    def format_output(self, expr, format=None):
        # A renderer/boxing failure must not discard the ordinary result.
        if format == "latex":
            try:
                return super().format_output(expr, format)
            except Exception:
                return None
        return super().format_output(expr, format)


class Kernel:
    def __init__(self):
        self.reset()

    def evaluate(self, expression, include_latex=True):
        return run_on_worker(lambda: self._evaluate(expression, include_latex))

    def _evaluate(self, expression, include_latex):
        # Mathics supports several output formats from the same evaluated
        # expression. This retains In/Out history and never runs the input twice.
        self.session.evaluation.did_evaluate = False
        result = self.session.evaluate_as_in_cli(
            expression, form={"text": "text", "latex": "latex"} if include_latex else "text"
        )
        data = result.get_data()
        data["evaluation_line"] = data["line"] if self.session.evaluation.did_evaluate else None
        output = data["result"]
        data["latex"] = output.get("latex") if isinstance(output, dict) else None
        data["result"] = output.get("text") if isinstance(output, dict) else output
        return json.dumps(data, ensure_ascii=False)

    def worker_info(self):
        return run_on_worker(lambda: json.dumps({
            "thread": get_ident(),
            "python_recursion_limit": sys.getrecursionlimit(),
        }))

    def reset(self):
        run_on_worker(self._reset)

    def _reset(self):
        self.session = NotebookSession(catch_interrupt=True)
        self.session.evaluation = NotebookEvaluation(
            definitions=self.session.definitions, catch_interrupt=True
        )
