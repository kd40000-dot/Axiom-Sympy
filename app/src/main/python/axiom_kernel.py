"""A local Wolfram-language session. Only execute explicitly trusted user input."""
import json
import pickle
from threading import Lock

from mathics.session import MathicsSession
from mathics.core.load_builtin import import_and_load_builtins

import_and_load_builtins()

# Mathics itself supports pickled built-in definitions to accelerate startup.
# Keep a private in-memory snapshot of a pristine, fully initialized session.
# Never deserialize notebook data or user-provided files.
_template = None
_template_lock = Lock()


def _new_session():
    global _template
    with _template_lock:
        if _template is None:
            session = MathicsSession(catch_interrupt=True)
            definitions = session.definitions
            _template = pickle.dumps(
                (definitions.builtin, definitions.user, definitions.pymathics,
                 definitions.current_context, definitions.context_path,
                 definitions._packages, definitions.now),
                protocol=pickle.HIGHEST_PROTOCOL,
            )
            return session

        snapshot = _template

    session = MathicsSession(add_builtin=False, catch_interrupt=True)
    definitions = session.definitions
    (definitions.builtin, definitions.user, definitions.pymathics,
     definitions.current_context, definitions.context_path,
     definitions._packages, definitions.now) = pickle.loads(snapshot)
    definitions.clear_cache()
    return session


class Kernel:
    def __init__(self):
        self.session = _new_session()

    def evaluate(self, expression):
        # The CLI evaluator preserves In/Out history and diagnostics, unlike
        # the lower-level MathicsSession.evaluate method.
        result = self.session.evaluate_as_in_cli(expression, form="text")
        return json.dumps(result.get_data(), ensure_ascii=False)

    def reset(self):
        self.session = _new_session()
