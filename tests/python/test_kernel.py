import json
import unittest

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


if __name__ == "__main__":
    unittest.main()
