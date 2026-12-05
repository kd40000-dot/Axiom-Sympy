"""A local Wolfram-language session. Only execute explicitly trusted user input."""
import json

from mathics.session import MathicsSession
from mathics.core.load_builtin import import_and_load_builtins

import_and_load_builtins()


class Kernel:
    def __init__(self):
        self.session = MathicsSession(catch_interrupt=True)

    def evaluate(self, expression):
        # The CLI evaluator preserves In/Out history and diagnostics, unlike
        # the lower-level MathicsSession.evaluate method.
        result = self.session.evaluate_as_in_cli(expression, form="text")
        return json.dumps(result.get_data(), ensure_ascii=False)

    def reset(self):
        self.session = MathicsSession(catch_interrupt=True)
