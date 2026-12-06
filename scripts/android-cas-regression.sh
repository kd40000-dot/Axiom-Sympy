#!/usr/bin/env bash
# Keep the emulator alive long enough to collect evidence after native process death.
set -uo pipefail

target="${1:?Pass the tested APK application ID as argument}"
case "$target" in
    io.github.kd40000_dot.axiom|io.github.kd40000_dot.axiom.dev|io.github.kd40000_dot.axiom.debug|io.github.kd40000_dot.axiom.dev.debug) ;;
    *) echo "Unexpected application ID: $target" >&2; exit 2 ;;
esac
runner="$target.test/androidx.test.runner.AndroidJUnitRunner"
package=com.vishaltelangre.nerdcalci.cas
out=android-cas-diagnostics
mkdir -p "$out"
failed=0

# Fail immediately on mismatched installed instrumentation rather than running every test.
if ! adb shell pm list instrumentation | tr -d "\r" | tee "$out/installed-instrumentation.txt" | grep -Fx "instrumentation:$runner (target=$target)"; then
    echo "::error::Expected instrumentation $runner targeting $target not installed"
    cat "$out/installed-instrumentation.txt"
    exit 1
fi

run_case() {
    local name="$1" classes="$2" expected="$3" limit="${4:-150}" rc=0
    echo "::group::CAS test $name"
    adb shell am force-stop "$target" || true
    adb shell am force-stop "$target.test" || true
    adb logcat -b all -c || true
    timeout "${limit}s" adb shell am instrument -w -r -e class "$classes" "$runner" \
        2>&1 | tee "$out/$name-instrumentation.log"
    rc=${PIPESTATUS[0]}
    # These commands must execute BEFORE checking JUnit's result.
    adb logcat -d -b all -v threadtime > "$out/$name-logcat.log" 2>&1 || true
    adb logcat -d -b crash -v threadtime > "$out/$name-crash.log" 2>&1 || true
    adb shell dumpsys activity exit-info "$target" > "$out/$name-exit-info.log" 2>&1 || true
    grep -E 'AxiomRegression|AxiomKernel|AxiomTiming|AxiomLatex|AndroidRuntime|Fatal signal|SIGSEGV|SIGABRT|Fatal Python error|backtrace:|tombstoned|crash_dump|libpython|libchaquopy|libopenblas' \
        "$out/$name-logcat.log" | tail -n 180 || true
    cat "$out/$name-crash.log"
    if [[ "$rc" -ne 0 ]] || ! grep -Fq "OK ($expected test" "$out/$name-instrumentation.log"; then
        echo "::error::CAS test $name failed (instrumentation status $rc)"
        echo "$name: FAIL ($rc)" | tee -a "$out/summary.txt"
        failed=1
    else
        echo "$name: PASS" | tee -a "$out/summary.txt"
    fi
    echo "::endgroup::"
}

# Separate processes isolate the failure modes; do not skip later cases.
run_case text-only "$package.LogisticNotebookRegressionTest#textOnly" 1
run_case generate-latex "$package.LogisticNotebookRegressionTest#generateLatex" 1
run_case render-latex "$package.LogisticNotebookRegressionTest#renderLatex" 1
run_case baseline "$package.MathicsKernelTest,$package.SymbolicNotebookEvaluatorTest,$package.SymbolicLatexOutputTest" 7
run_case dsolve-replacement "$package.DSolveDiagnosticTest#replacement" 1 30
run_case dsolve-equality "$package.DSolveDiagnosticTest#equality" 1 30
run_case dsolve-simplify "$package.DSolveDiagnosticTest#simplify" 1 30
run_case plain-simplify "$package.DSolveDiagnosticTest#plainSimplify" 1 30
run_case notebook-migration "com.vishaltelangre.nerdcalci.data.local.NotebookModeMigrationTest" 1 60
run_case cell-identity-migration "com.vishaltelangre.nerdcalci.data.local.CellIdentityMigrationTest" 1 60
run_case explicit-cell-evaluation "$package.ExplicitCellEvaluationTest" 3 120

cat "$out/summary.txt"
cat "$out/"*-instrumentation.log > instrumentation.log
exit "$failed"
