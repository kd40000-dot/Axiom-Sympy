"""Independent, bounded diagnostic of the exact hanging Wolfram expression."""
import faulthandler
import json
import sys
from axiom_kernel import Kernel

faulthandler.enable()
faulthandler.dump_traceback_later(12, repeat=False)
kernel = Kernel()

def evaluate(expression):
    print("START", expression, flush=True)
    response = json.loads(kernel.evaluate(expression))
    print("RESULT", json.dumps(response, ensure_ascii=False), flush=True)
    return response

mode = sys.argv[1]
try:
    if mode == "plain":
        assert evaluate("Simplify[Cos[t] == Cos[t]]")["result"] == "True"
    else:
        solution = evaluate("s = DSolve[{u'[t] == v[t], v'[t] == -u[t], u[0] == 1, v[0] == 0}, {u[t],v[t]}, t]")
        assert not solution["out"], solution
        assert evaluate('Context[t] === "Global`"')["result"] == "True"
        assert evaluate('Context[u] === "Global`"')["result"] == "True"
        if mode == "part":
            evaluate("s[[1,1,2]]")
            assert evaluate("s[[1,1,2]] === Cos[t]")["result"] == "True"
        elif mode == "replacement":
            evaluate("u[t] /. s[[1]]")
            assert evaluate("(u[t] /. s[[1]]) === Cos[t]")["result"] == "True"
        elif mode == "equality":
            assert evaluate("(u[t] /. s[[1]]) == Cos[t]")["result"] == "True"
        elif mode == "simplify":
            assert evaluate("Simplify[(u[t] /. s[[1]]) == Cos[t]]")["result"] == "True"
        else:
            raise ValueError(mode)
finally:
    faulthandler.cancel_dump_traceback_later()
