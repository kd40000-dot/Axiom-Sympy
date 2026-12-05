"""Extend Mathics 9 DSolve list input using SymPy's existing ODE solver.

Keep upstream scalar ODE/PDE behavior unchanged. The adapter is installed before
session definitions are constructed, so nested calls and assignments work
through the regular evaluator. No source-text rewriting or second evaluation.
"""
import sympy

from mathics.builtin.numbers.diffeqns import DSolve
from mathics.core.convert.sympy import from_sympy
from mathics.core.expression import Expression
from mathics.core.list import ListExpression
from mathics.core.symbols import Symbol
from mathics.core.systemsymbols import SymbolFunction, SymbolRule

_original_eval = DSolve.eval


def _dependent(y, x):
    if isinstance(y, Symbol):
        return Expression(y, x), True
    if isinstance(y, Expression) and isinstance(y.head, Symbol) and (
        len(y.elements) == 1 and y.elements[0].sameQ(x)
    ):
        return y, False
    raise ValueError("Invalid dependent function")


def _condition_key(expr, functions, variable, conversion):
    """Recognize f[a] and Derivative[n][f][a] structurally.

    Mathics' ordinary derivative converter cannot differentiate with respect
    to a numerical point. Differentiate at the independent variable first.
    """
    if not isinstance(expr, Expression) or len(expr.elements) != 1:
        return None
    head = expr.head
    order = 0
    if isinstance(head, Symbol):
        name = head.name
    elif isinstance(head, Expression) and len(head.elements) == 1:
        derivative = head.head
        fn = head.elements[0]
        if not (isinstance(fn, Symbol) and isinstance(derivative, Expression)
                and derivative.has_form("Derivative", 1)):
            return None
        name = fn.name
        order = derivative.elements[0].get_int_value()
        if order is None or order < 0:
            return None
    else:
        return None
    if name not in functions:
        return None
    point = expr.elements[0].to_sympy(**conversion)
    if point is None or variable in point.free_symbols:
        return None
    f = functions[name]
    if order:
        return sympy.Subs(sympy.diff(f, variable, order), variable, point)
    return f.subs(variable, point)


def _solve_list(eqn, y, x, evaluation):
    if not isinstance(x, Symbol):
        # PDE systems/boundary data are not handled by this ODE adapter.
        evaluation.message("DSolve", "symsys")
        return
    targets = list(y.elements) if y.has_form("List", None) else [y]
    if not targets or not eqn.elements:
        evaluation.message("DSolve", "deqn", eqn)
        return
    try:
        specs = [_dependent(target, x) for target in targets]
        names = [f.get_head_name() for f, _ in specs]
        if len(set(names)) != len(names):
            raise ValueError("Duplicate dependent function")
        conversion = {"converted_functions": set(names)}
        variable = x.to_sympy()
        functions = {name: f.to_sympy(**conversion)
                     for name, (f, _) in zip(names, specs)}
        if not all(isinstance(f, sympy.Function) for f in functions.values()):
            raise ValueError("Function conversion failed")
        equations, conditions = [], {}
        for item in eqn.elements:
            if not item.has_form("Equal", 2):
                raise ValueError("Expected equation")
            lhs, rhs = item.elements
            # Initial/boundary data can have the dependent value on either side.
            key = _condition_key(lhs, functions, variable, conversion)
            value = rhs
            if key is None:
                key = _condition_key(rhs, functions, variable, conversion)
                value = lhs
            if key is not None:
                value = value.to_sympy(**conversion)
                if value is None or variable in value.free_symbols or any(
                    a.func in {f.func for f in functions.values()}
                    for a in value.atoms(sympy.Function)
                ):
                    raise ValueError("Invalid condition value")
                if key in conditions and conditions[key] != value:
                    raise ValueError("Conflicting conditions")
                conditions[key] = value
                continue
            ode = item.to_sympy(**conversion)
            if not isinstance(ode, sympy.Equality):
                raise ValueError("Equation conversion failed")
            if not any(d.expr in functions.values() and variable in d.variables
                       for d in ode.atoms(sympy.Derivative)):
                raise ValueError("Expected differential equation or point condition")
            equations.append(ode)

        if len(equations) != len(functions):
            raise ValueError("Expected one ODE per dependent function")
        kwargs = {"ics": conditions} if conditions else {}
        sym_functions = list(functions.values())
        if len(sym_functions) == 1:
            raw = sympy.dsolve(equations[0], sym_functions[0], **kwargs)
            branches = [[s] for s in raw] if isinstance(raw, list) else [[raw]]
        else:
            raw = sympy.dsolve(equations, sym_functions, **kwargs)
            # dsolve returns a flat list for a single system solution,
            # or a list of lists for multiple solution branches.
            branches = [raw] if raw and isinstance(raw[0], sympy.Equality) else raw

        results = []
        for branch in branches:
            if not isinstance(branch, (list, tuple)) or not all(
                isinstance(s, sympy.Equality) for s in branch
            ):
                raise ValueError("Unexpected solver result")
            by_function = {s.lhs: s.rhs for s in branch}
            if set(by_function) != set(sym_functions):
                raise ValueError("Solver returned an implicit or incomplete solution")
            rules = []
            for target, (func, bare), sym_func in zip(targets, specs, sym_functions):
                body = from_sympy(by_function[sym_func])
                if bare:
                    body = Expression(SymbolFunction, ListExpression(x), body)
                rules.append(Expression(SymbolRule, target, body))
            results.append(ListExpression(*rules))
        return ListExpression(*results)
    except (ValueError, NotImplementedError, TypeError, AttributeError, KeyError, IndexError):
        evaluation.message("DSolve", "symimp")
        return


def _extended_eval(self, eqn, y, x, evaluation):
    "DSolve[eqn_, y_, x_]"
    if eqn.has_form("List", None):
        return _solve_list(eqn, y, x, evaluation)
    return _original_eval(self, eqn, y, x, evaluation)


def install():
    DSolve.eval = _extended_eval
