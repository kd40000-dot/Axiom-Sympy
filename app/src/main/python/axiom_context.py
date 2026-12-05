"""Session-local context resolution for Mathics 9.0.0.

Mathics' lookup_name documents checking the current context first, but the
implementation searches $ContextPath before the current context. Evaluation
can create empty System-context definitions for internal pattern variables;
these must not shadow already established notebook symbols.
"""
from mathics.core.definitions import Definitions
from mathics.session import MathicsSession


class NotebookDefinitions(Definitions):
    def __init__(self, add_builtin=True):
        self._notebook_lookup_enabled = False
        super().__init__(add_builtin=add_builtin)
        # Keep upstream bootstrap/autoload semantics; discard transient aliases
        # before accepting notebook expressions.
        self._notebook_lookup_enabled = True
        self.clear_cache()

    def lookup_name(self, name):
        if not self._notebook_lookup_enabled:
            return super().lookup_name(name)
        # Fully qualified symbols never alias another context.
        if name.startswith("\x60"):
            return self.current_context + name.lstrip("\x60")
        if "\x60" in name:
            return name

        # Do not use a cached unqualified alias: evaluation may have created
        # a definition, or the user may have changed $Context/$ContextPath.
        current = self.current_context + name
        if self._exists(current):
            return current
        for context in self.context_path:
            candidate = context + name
            if self._exists(candidate):
                return candidate
        return current

    def _exists(self, name):
        return name in self.user or name in self.builtin or name in self.pymathics

    def get_definition(self, name, only_if_exists=False):
        if self._notebook_lookup_enabled:
            name = self.lookup_name(name)
        return super().get_definition(name, only_if_exists=only_if_exists)


class NotebookSession(MathicsSession):
    """Use our Definitions from session construction, not a global monkeypatch."""

    def reset(self, add_builtin=True, catch_interrupt=False):
        from mathics.core.evaluation import Evaluation
        self.definitions = NotebookDefinitions(add_builtin)
        self.evaluation = Evaluation(
            definitions=self.definitions, catch_interrupt=catch_interrupt
        )
        self.last_result = None
