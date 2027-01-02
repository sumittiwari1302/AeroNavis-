# 09 — Automated Test Results

All automated suites on `origin/develop` (`8cdffeb`):

| Suite | Command | Result |
|---|---|---|
| Android Unit Tests | `cd /tmp/aero-mvp-verify/android && ANDROID_HOME=$HOME/Library/Android/sdk ./gradlew testDebugUnitTest` | **BUILD SUCCESSFUL in 58s** (`163 actionable tasks: 163 executed`, 0 failures) |
| Python ML Tests | `.venv/bin/python -m unittest discover -s ml/tests -v` | **61 ran — OK (skipped=1)** (`0.639s`; `.venv-export` runs 13/13) |
| Replay Baselines | `.venv/bin/python -m unittest discover -s tools/replay/baselines -v` | **2/2 passed** (`0.000s`) |
| Trip Replay | `.venv/bin/python -m unittest discover -s tools/replay/trip -v` | **2/2 passed** (`0.000s`) |
| Field Cohort Audit | `.venv/bin/python -m unittest discover -s docs/validation/field -v` | **10/10 passed** (`0.005s`) |
| Sarvam Backend | `.venv/bin/python -m unittest backend.sarvam_proxy.test_matrix backend.sarvam_proxy.test_sarvam_proxy -v` | **8/8 passed** (`0.571s`) |
| Pack-Builder | `.venv/bin/python -m unittest discover -s tools/pack-builder -v` | **9/9 passed** (`0.065s`) |
| Live Sarvam Proxy | `https://aeronavis.onrender.com/api/v1/voice/languages` | **HTTP 200** (11 languages) |
