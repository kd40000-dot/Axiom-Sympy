# Axiom handoff

Upstream: https://github.com/vishaltelangre/NerdCalci
Pinned revision: ca6acaa94f445041edd8869fc9330f4e940a1263 (4.9.8).
Preserve GPL-3.0 and upstream attribution and history.
App ID: io.github.kd40000_dot.axiom; existing Kotlin namespace retained.
Baseline: launcher name, application ID, project name and development version changed.
CI runs the existing Android unit tests and assembles a debug APK.
Pending: verify CI, configure permanent signing, embed SymPy offline,
add a tested Wolfram-language compatibility layer and integrate a
separate symbolic notebook mode without regressing numerical notebooks.
No full Wolfram compatibility or CAS support is claimed at this stage.
