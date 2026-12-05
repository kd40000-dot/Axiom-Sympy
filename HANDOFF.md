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

## Persistent notebook sessions (alpha.4)
Alpha.3 run 47489268425: host 7/7 passed, cached initialization only 1.046 s vs 1.212 s; Android 803/804 failed on coroutine test UncaughtExceptionsBeforeTest, no APK. Replace snapshot approach with bounded LRU (two live notebook sessions, keyed by stable syncId). Exact nonblank expression prefix is reused, newly appended expressions execute only once, unchanged Run reuses outputs, blank rows do not consume history. Earlier edits/deletions force clean replay. Explicit menu Run from start (reset kernel) re-evaluates all expressions including random/side-effecting calculations. Drop session after exception, clearing, deletion or mode switch; sessions are in-memory only, cold after process death or eviction. Revert Python snapshot because speed benefit was small and persistent sessions remove startup on append. Unit tests cover prefix, edits, deletion, reset, exception, isolation and eviction; emulator test measures first run vs append and checks actual history/replay. Address likely coroutine test leakage by injecting test dispatcher into additional ViewModels and canceling scopes before unmocking. Actual CI and device timings pending. Debug signing unchanged.

## Native LaTeX output (alpha.5)
Alpha.4 CI 47490154041 passed; emulator measured initial notebook 5090 ms vs appended expression 3 ms (different work, not like-for-like). Retain persistent LRU sessions. Mathics now formats one evaluation as text and LaTeX via its format map, preserving history; formatting failures fall back to text. Native JLaTeXMath Android 0.2.0 (GPL-2.0-or-later, https://github.com/noties/jlatexmath-android) typesets output offline without WebViews. Symbolic results are full-width below editable input; numeric notebooks remain unchanged. Theme colors, horizontal scrolling, tap to copy original text, separate messages, fallback for unsupported/oversized formulas. Room schema 11 adds nullable resultLatex and resultDiagnostics; explicit migration preserves existing lines, old results show plain text until Run. Persist both fields through session cache; clear on edits/mode change; export/sync formats still use original text, not typeset math or portable notebook engine metadata. CI logs newly generated schema for check-in; migration and real-render tests added. Build/device verification pending; no changes to signing or input notation.

## Logistic notebook crash regression (alpha.6)
Alpha.5 CI 47494646594 passed, user reported physical-device crash using a logistic differential equation notebook (screenshot Dec 5). Last visible output is line 5, before DSolve. Exact sequence transcribed to host and Android regression tests, keeping case, comments, assignment and replacements as supplied. No device crash log; root cause remains unconfirmed. Guard JLaTeXMath parsing/drawing, use bounded software-rendered bitmap instead of drawing third-party drawable during Compose layout, avoid intrinsic height on symbolic rows, enforce pixel-area cap and fall back to plain text. Kernel and renderer log stage/timing without logging expression content. Tests evaluate and render all eight expressions and verify kernel still responds, not mathematical validity of user's notebook. CI timeouts added. If still crashes, request AndroidRuntime/native crash log and inspect exact failing line. Numeric interface, persistent session behavior and debug signing remain unchanged. No promise of a verified crash fix until device confirmation.

## Android crash isolation
Alpha.6 CI run 47496169672: host 9/9, Android compilation and JVM tests passed; the exact reported notebook caused the Android instrumentation process to die. Previous workflow inadvertently checked JUnit success before dumping logcat, so no native crash trace was retained. This diagnostic revision retains alpha.6 app behavior; adds explicit text-only diagnostic entry point and three independent fresh-process regression runs: text-only evaluation, text+LaTeX generation, and text+LaTeX plus Android rendering. Capture main/system/crash logs and process exit info regardless of test success, including stage markers per line; run remaining cases even after one crashes; retain baseline tests. Upload complete diagnostic logs on failure, APK only after successful Android validation. Root cause still unknown; next inspect first failing line and native/Java stack trace, then implement targeted fix. No release or performance claims until verified.

## Dedicated Mathics execution stack (alpha.7)
Diagnostic CI 47497488222: all three isolated Android regression modes crash on line 7 (sol=B[2] /. {K->100, C[1]->10}); line 6 DSolve returns and renders successfully. Native SIGSEGV / SEGV_ACCERR in CPython with repeated interpreter frames, consistent with hitting a stack guard page; not proven until corrected test. Mathics 9.0.0 sets Python recursion limit to 200+30*n (6200 for default WL $RecursionLimit=200; upstream mathics/core/evaluation.py). Move initialization, evaluation, and reset onto a single long-lived Python-created daemon thread, requested 32 MiB native pthread stack using threading.stack_size, restoring the global thread-stack setting immediately after creation. Queue/Future propagates exceptions synchronously; preserve persistent notebook sessions, no lowered Mathics recursion limit, no backend changes. Added worker identity and exception tests, recursive-definition recovery tests, and exact regression output logging for synthetic notebook. Check whether line 7 returns correct result or recursion diagnostic, and whether baseline and all three regression modes pass. Crash cause not conclusively confirmed; user device validation needed. No APK published until CI passes. Debug signing unchanged.

## Interactive notebook semantics (alpha.8)
Alpha.7 CI 47498969123 passed all host and Android tests; reported line 7 now $Aborted rather than SIGSEGV, line 6 returns B'[t][[2]] (not a valid DSolve solution). User requests Enter creates new cell below result and live kernel on edits. Symbolic Enter now inserts blank after full current input, preserving unchanged result, following rows, focus; no implicit evaluation. Numeric editor retains split behavior. Run evaluates changed/new cell IDs in document order within existing kernel, caches unchanged outputs; edits clear only edited cell, unchanged historical results persist. Run current cell and Run all (keep kernel) explicitly rerun; Run from start (reset kernel) reconstructs clean state. Deleting cells, clearing document, undo/redo do not undo kernel definitions or In/Out history; reset required for reproducibility. Retain two live notebook sessions in LRU; eviction/app restart/bridge failure loses state; cold Run evaluates all cells. Tests cover insertion and edits, explicit execution/reset and preserved results. CI pending. No new schema/signing/backend changes.

## Symbolic shortcut row and bracket pairing (alpha.9)
Alpha.8 CI 47514930905 passed. User requested Wolfram symbol row and bracket pairing/cursor placement. Native numeric row unchanged. Symbolic row prioritizes square/curly brackets, commas, assignment/equality/delayed definition, patterns, rules, replacement, arithmetic, semicolon, history, parentheses; adds decimal, quote, derivative, pure functions, comparisons, named constants. Long press related operators; explicit Part and comment templates. Pure WolframEditor helper handles selection wrapping, skip existing closing bracket, paired Backspace, nested brackets, preserves dummy leading space, avoids auto-pairing inside quoted strings/comments, avoids altering multi-character paste or composing IME text. Same helper used for toolbar and keyboard single-character edits. Added unit tests for exact cursor positions, selection, nested comments, and paste behavior. No function palette yet, no kernel/database/signing changes. CI and device UI testing pending.
