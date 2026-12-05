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

## Android packaging follow-up (2026-12-05)
Run 47483763333: all five host tests passed; Android packaging failed only at
stopit resolution in the observed log. NumPy, SciPy and Pillow ARM64 wheels
were located. Chaquopy 17 uses binary-only resolution; stopit 1.1.2 is a
pure-Python source-only PyPI release. CI now builds the upstream universal
wheel before Gradle and passes its local directory through --find-links.
Stopit and mpmath are pinned to the successful host versions. No timeout
implementation is replaced or disabled. Android runtime still unverified.
Local Android build prerequisite (Python 3.10, from repository root):

    python3.10 -m pip wheel --no-deps --wheel-dir app/build/mathics-wheelhouse stopit==1.1.2
    ./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest

If Gradle clean is run, regenerate the wheel afterward. Inspect next CI before
claiming an APK is ready. Do not claim permanent signing for debug artifacts.

## Native notebook integration
First verified build 47485772260 (commit 4c67735): host, Android unit and emulator smoke tests passed; debug APK artifact 15918537367.
User requested native notebook interface, not separate CAS screen. Removed CAS home entry and route, reused CalculatorScreen and LineEntity storage. New normal notebooks default to symbolic mode; existing notebooks retain calculator mode until switched in editor menu. Per-notebook engine mode stored locally by stable syncId, not yet portable through backup/sync. Explicit Run evaluates lines in order using fresh Mathics session, stores plain-text output and diagnostics in original result column. No automatic execution on typing, opening or import; edited line and downstream results invalidated. Numeric notebooks retain original engine. Wolfram syntax highlighting/autocomplete and structured rendering are pending; original numeric suggestions/transform disabled in symbolic rows. Added Android notebook evaluator smoke test. Build and UI validation pending; signing still debug.

## Warm notebook kernel (alpha.3)
Alpha.2 verified green in CI run 47487913116 and user confirmed native interface works on device. User reported each Run has first-evaluation startup latency. Root cause: each notebook replay constructs MathicsSession, loading all built-in definitions/autoload rules again. Cache pristine initialized definitions in memory using a private pickle snapshot (Mathics 9.0.0 supports serialization of built-ins). Each Run constructs an empty session and restores a separate copy of the snapshot; all notebook expressions still run sequentially, so edits, deletion, history and notebook isolation remain correct. No result memoization or reuse of stale user definitions. No disk/user-supplied pickle loading. Host tests check fresh/reset state, system-symbol modification, contexts, history and compare initialization timing; Android smoke test checks warm creation and isolation. Actual phone performance still needs validation. Alpha.3 remains debug-signed.
