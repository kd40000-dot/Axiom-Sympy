import json
import unittest
import threading
import sympy
from axiom_worker import run_on_worker
from mathics.session import MathicsSession

from axiom_kernel import Kernel


class KernelTest(unittest.TestCase):
    def setUp(self):
        self.kernel = Kernel()

    def evaluate(self, expression):
        return json.loads(self.kernel.evaluate(expression))

    def test_exact_arithmetic(self):
        self.assertEqual(self.evaluate("1/3 + 1/6 == 1/2")["result"], "True")

    def test_definition_and_derivative(self):
        self.evaluate("f[x_] := x^3")
        self.assertEqual(self.evaluate("Simplify[D[f[x], x] == 3x^2]")["result"], "True")

    def test_output_history(self):
        self.assertEqual(self.evaluate("6*7")["result"], "42")
        self.assertEqual(self.evaluate("% + 1")["result"], "43")

    def test_actual_evaluation_numbers_and_history(self):
        first = self.evaluate("6*7")
        n = first["evaluation_line"]
        self.assertIsInstance(n, int)
        self.assertEqual(n, first["line"])
        suppressed = self.evaluate("a = 3;")
        self.assertEqual(suppressed["evaluation_line"], n + 1)
        self.assertIsNone(suppressed["result"])
        comment = self.evaluate("(* just a comment *)")
        self.assertIsNone(comment["evaluation_line"])
        history = self.evaluate(f"Out[{n}]")
        self.assertEqual(history["result"], "42")
        self.assertEqual(history["evaluation_line"], n + 2)
        self.kernel.reset()
        self.assertEqual(self.evaluate("2+2")["evaluation_line"], n)

    def test_integration(self):
        self.assertEqual(self.evaluate("Integrate[x^2, {x, 0, 3}]")["result"], "9")

    def test_sessions_are_isolated(self):
        self.evaluate("a = 42")
        other = Kernel()
        self.assertEqual(json.loads(other.evaluate("ValueQ[a]"))["result"], "False")
        self.kernel.reset()
        self.assertEqual(self.evaluate("ValueQ[a]")["result"], "False")

    def test_new_session_is_pristine(self):
        self.evaluate("a = 42")
        self.evaluate("f[x_] := x^2")
        self.evaluate("Unprotect[Pi]; Pi = 3; Protect[Pi]")
        self.evaluate('Begin["ChangedContext`"]')
        fresh = Kernel()
        def eval_fresh(expression):
            return json.loads(fresh.evaluate(expression))["result"]
        self.assertEqual(eval_fresh("ValueQ[a]"), "False")
        self.assertEqual(eval_fresh("f[2]"), "f[2]")
        self.assertEqual(eval_fresh("Pi"), "Pi")
        self.assertEqual(eval_fresh('$Context == "Global`"'), "True")
        fresh.reset()
        self.assertEqual(eval_fresh("$Line"), MathicsSession(catch_interrupt=True).evaluate_as_in_cli("$Line", form="text").get_data()["result"])
        self.assertEqual(eval_fresh("1/3 + 1/6 == 1/2"), "True")


    def test_latex_and_text_share_one_evaluation(self):
        self.evaluate("counter = 0")
        result = self.evaluate("counter++; 1/2")
        self.assertIn("\\frac", result["latex"])
        self.assertIsInstance(result["result"], str)
        self.assertEqual(self.evaluate("counter")["result"], "1")

    def test_latex_respects_suppressed_output(self):
        result = self.evaluate("a = 3;")
        self.assertIsNone(result["result"])
        self.assertIsNone(result["latex"])
        self.assertEqual(self.evaluate("a")["result"], "3")

    def test_reported_logistic_notebook_does_not_raise(self):
        expressions = [
            "clear[\"Global\"]",
            "(* K = 100 *)",
            "(* B0 = 10 *)",
            "B1 = 26.948745",
            "eq = D[B[t],t] == r B[t] (1-B[t]/K)",
            "B[t_]=DSolve[ eq, B[t], t][[1]][[1]][[2]]",
            "sol=B[2] /. {K->100, C[1]->10}",
            "Solve[sol == B1,r]",
        ]
        for number, expression in enumerate(expressions, 1):
            with self.subTest(line=number):
                result = self.evaluate(expression)
                self.assertIn("result", result)
                self.assertIn("latex", result)
                self.assertIn("out", result)
        self.assertEqual(self.evaluate("2+2")["result"], "4")

    def test_worker_is_persistent_and_propagates_errors(self):
        caller = threading.get_ident()
        first = json.loads(self.kernel.worker_info())
        self.assertNotEqual(caller, first["thread"])
        self.assertEqual(self.evaluate("2+2")["result"], "4")
        self.kernel.reset()
        self.assertEqual(first["thread"], json.loads(self.kernel.worker_info())["thread"])
        with self.assertRaisesRegex(ValueError, "worker test"):
            def fail():
                raise ValueError("worker test")
            run_on_worker(fail)
        self.assertEqual(self.evaluate("3+3")["result"], "6")

    def test_recursive_definition_does_not_kill_kernel(self):
        self.evaluate("f[x_] := f[x+1]")
        result = self.evaluate("f[0]")
        self.assertTrue(result["out"])
        self.assertEqual(self.evaluate("2+2")["result"], "4")

    def solution_rhs(self, variable, rule_index=0, bare=False):
        # Read the returned Mathics expression directly, then compare in SymPy.
        # Avoid Wolfram ReplaceAll/Equal/Simplify so a failure in one of those
        # operations cannot masquerade as an incorrect differential equation.
        def extract():
            result = self.kernel.session.evaluate(variable)
            self.assertTrue(result.has_form("List", 1), str(result))
            rule = result.elements[0].elements[rule_index]
            self.assertTrue(rule.has_form("Rule", 2), str(rule))
            rhs = rule.elements[1]
            if bare:
                self.assertTrue(rhs.has_form("Function", 2), str(rhs))
                rhs = rhs.elements[1]
            converted = rhs.to_sympy()
            self.assertIsNotNone(converted)
            print("DSolve rule:", str(rule), "SymPy RHS:", repr(converted), flush=True)
            return converted
        return run_on_worker(extract)

    def test_dsolve_logistic_initial_condition(self):
        result = self.evaluate("s = DSolve[{B'[t] == r B[t] (1-B[t]/100), B[0] == 10}, B[t], t]")
        print("Logistic DSolve:", result, flush=True)
        self.assertFalse(result["out"], result)
        self.assertTrue(result["latex"], result)
        rhs = self.solution_rhs("s")
        t, r = (run_on_worker(lambda: self.kernel.session.parse(name).to_sympy()) for name in ("t", "r"))
        self.assertEqual(sympy.simplify(rhs - 100/(1+9*sympy.exp(-r*t))), 0)
        self.assertEqual(rhs.subs(t, 0), 10)
        self.assertEqual(sympy.simplify(sympy.diff(rhs,t) - r*rhs*(1-rhs/100)), 0)
        self.assertEqual(self.evaluate("B[t] /. s[[1]] /. t->0")["result"], "10")

    def test_dsolve_derivative_and_boundary_conditions(self):
        result = self.evaluate("s = DSolve[{y''[x] == 0, y[0] == 2, y'[0] == 3}, y[x], x]")
        self.assertFalse(result["out"], result)
        x = run_on_worker(lambda: self.kernel.session.parse("x").to_sympy())
        self.assertEqual(sympy.expand(self.solution_rhs("s") - (2+3*x)), 0)
        result = self.evaluate("q = DSolve[{y''[x] == 0, y[0] == 1, 5 == y[2]}, y, x]")
        self.assertFalse(result["out"], result)
        self.assertEqual(sympy.expand(self.solution_rhs("q", bare=True) - (1+2*x)), 0)

    def test_dsolve_coupled_system(self):
        result = self.evaluate("s = DSolve[{u'[t] == v[t], v'[t] == -u[t], u[0] == 1, v[0] == 0}, {u[t],v[t]}, t]")
        print("Coupled DSolve:", result, flush=True)
        self.assertFalse(result["out"], result)
        t = run_on_worker(lambda: self.kernel.session.parse("t").to_sympy())
        u = self.solution_rhs("s", 0)
        v = self.solution_rhs("s", 1)
        self.assertEqual(sympy.simplify(u - sympy.cos(t)), 0)
        self.assertEqual(sympy.simplify(v + sympy.sin(t)), 0)
        self.assertEqual(sympy.simplify(sympy.diff(u,t)-v), 0)
        self.assertEqual(sympy.simplify(sympy.diff(v,t)+u), 0)
        self.assertEqual(u.subs(t,0), 1)
        self.assertEqual(v.subs(t,0), 0)

    def test_context_lookup_preserves_existing_notebook_symbols(self):
        # Reproduce the shadowing mechanism without a solver or formatter.
        self.evaluate("Global`t")
        self.evaluate("System`t")
        self.assertEqual(self.evaluate("t === Global`t")["result"], "True")
        self.assertEqual(self.evaluate("Global`t === System`t")["result"], "False")
        self.assertEqual(self.evaluate('Context[Cos] === "System`"')["result"], "True")
        self.evaluate('Begin["NotebookTest`"]')
        self.evaluate("NotebookTest`t")
        self.assertEqual(self.evaluate("t === NotebookTest`t")["result"], "True")
        self.evaluate("End[]")
        self.assertEqual(self.evaluate("t === Global`t")["result"], "True")

    def test_dsolve_custom_context_symbols_are_preserved(self):
        result = self.evaluate("s = DSolve[{Model`y\'[Model`x] == Model`a Model`y[Model`x], Model`y[0] == 2}, Model`y[Model`x], Model`x]")
        self.assertFalse(result["out"], result)
        self.assertEqual(self.evaluate("Model`y[Model`x] /. s[[1]] /. Model`x->0")["result"], "2")
        self.assertEqual(self.evaluate("s[[1,1,1]] === Model`y[Model`x]")["result"], "True")

    def test_dsolve_scalar_ode_and_invalid_condition(self):
        result = self.evaluate("DSolve[y''[x] == 0,y[x],x]")
        self.assertFalse(result["out"], result)
        self.assertIn("C[1]", result["result"])
        result = self.evaluate("DSolve[{y'[x] == y[x], y[0] == 1, y[0] == 2}, y[x], x]")
        self.assertTrue(result["out"], result)
        self.assertEqual(self.evaluate("2+2")["result"], "4")


if __name__ == "__main__":
    unittest.main()
