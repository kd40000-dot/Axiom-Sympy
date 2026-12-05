# Axiom handoff

Upstream: NerdCalci 4.9.8, ca6acaa94f445041edd8869fc9330f4e940a1263.
Imported with original Git history. GPL-3.0; preserve attribution.
App ID io.github.kd40000_dot.axiom; existing Kotlin namespace retained.
Baseline import succeeded; CI ran 804 tests, 1 failed due to a fixed past date.
The failing date test now uses a rolling future date; verification pending.

## Backend decision
Mathics3 10.0.1 is the primary symbolic backend; SymPy 1.14 is an internal dependency.
No custom Wolfram parser. Chaquopy 17.2.0, Python 3.11, min API 24,
arm64-v8a and x86_64. Android wheels and runtime not yet verified.
Kernel bridge preserves evaluation history and diagnostics; host and Android tests added.
The kernel is not a sandbox. Only evaluate explicit trusted input; do not auto-evaluate
imported notebooks. UI integration, isolation/cancellation, rendered output,
dependency lock and signing remain pending. No APK or successful build yet verified.

Next: inspect CI results, resolve Android wheel/runtime issues if any, then add a separate
symbolic notebook UI while retaining numerical NerdCalci features.
