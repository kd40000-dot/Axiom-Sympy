# Axiom handoff

Upstream: NerdCalci 4.9.8, ca6acaa94f445041edd8869fc9330f4e940a1263.
Imported with history. GPL-3.0; preserve attribution. App ID io.github.kd40000_dot.axiom.
Baseline: 803/804 tests passed; expired date test corrected, revalidation pending.
Mathics3 10.0.1/Python 3.11 build failed (no Android SciPy wheel); host initialization also failed.
Switch to Mathics3 9.0.0, Python 3.10, SymPy 1.13.3, SciPy 1.8.1,
NumPy 1.23.3, Pillow 11.0.0, explicit built-in loading. Wheels listed in Chaquopy index.
Host and Android smoke tests remain mandatory. Check CI before claiming success.

First interactive prototype: home CAS button opens a separate temporary symbolic notebook.
Explicit evaluate, sequential session definitions/history, plain-text results/diagnostics,
reuse input, reset. No auto-run imported content. Kernel is not a sandbox.
No persistent symbolic files, 2D math, reliable cancellation, or release signing yet.
Original numerical editor unchanged. Min API 24, ARM64 and x86_64.
Next: validate build/runtime, return testable APK if available, then address persistence,
rendering, cancellation, notebook integration and permanent signing.
