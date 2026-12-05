import json
import unittest
import threading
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


if __name__ == "__main__":
    unittest.main()
