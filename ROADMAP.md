# Axiom roadmap

Stable development checkpoint: alpha.10 (`checkpoint/alpha.10`), validated host/Android CI 47523425481.

1. Production identity and permanent signing: Noesis-style independent development/production keys, isolated debug IDs, gated release builds, certificate verification, user-owned key and backup, physical-device validation and safe migration from debug alpha. **Development signing validated in alpha.17; production signing deferred.**
2. Release infrastructure: reproducible dependency locking, supported Python runtime, dependency verification, correct optimized release instrumentation/R8 validation, static analysis, release provenance, licensing and ARM64/page-size compatibility.
3. Preservation of scientific work (in progress; alpha.18 native ZIP backups): versioned notebook format, engine and stable cell IDs, CAS-aware backup/sync/restore/export, revision-safe transactional edits and execution.
4. Predictable kernel behaviour: explicit lifecycle and history, cancellation/timeouts, typed bridge, process isolation and clear historical output semantics.
5. Mathematical reliability: extensive ODE and symbolic regression tests with residual and condition checks, explicit supported/unsupported behavior, documented upstream patches.
6. Expand mathematical capabilities only after these foundations are validated: DSolveValue, NDSolve, plotting, assumptions, symbolic linear algebra, vector calculus, tensors and structured input.

Scope: offline open-source CAS with Wolfram Language semantics where Mathics implements them. SymPy extensions only for verified gaps. No full Mathematica compatibility claimed.
