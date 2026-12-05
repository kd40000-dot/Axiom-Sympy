"""A local Wolfram-language session. Only execute explicitly trusted user input."""
import json

from mathics.session import MathicsSession
from mathics.core.evaluation import Evaluation
from mathics.core.load_builtin import import_and_load_builtins

import_and_load_builtins()


class NotebookEvaluation(Evaluation):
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
        # Mathics supports several output formats from the same evaluated
        # expression. This retains In/Out history and never runs the input twice.
        result = self.session.evaluate_as_in_cli(
            expression, form={"text": "text", "latex": "latex"} if include_latex else "text"
        )
        data = result.get_data()
        output = data["result"]
        data["latex"] = output.get("latex") if isinstance(output, dict) else None
        data["result"] = output.get("text") if isinstance(output, dict) else output
        return json.dumps(data, ensure_ascii=False)

    def reset(self):
        self.session = MathicsSession(catch_interrupt=True)
        self.session.evaluation = NotebookEvaluation(
            definitions=self.session.definitions, catch_interrupt=True
        )
