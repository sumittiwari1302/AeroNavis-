# AeroNavis Mounted-Car Pilot Protocol (`#59`)

## Pilot Drives (`docs/validation/field/FIELD_COHORT_LEDGER.md`)
- **`PILOT-PENDING-01` (Open Sky / Offline):** Baseline GNSS + 100 Hz IMU continuity + offline routing without internet.
- **`PILOT-PENDING-02` (Genuine Tunnel / Offline):** Real GNSS-denied tunnel (never simulated by disabling permissions), IMU propagation, drift, and recovery.
- **`PILOT-PENDING-03` (Urban Fork / Connected):** Urban canyon GNSS degradation, competing road hypotheses, and fork guidance correctness.

## Safety & Integrity Rules
- All device interaction must be performed by a passenger or before the vehicle starts moving.
- Record monotonic sensor timestamps (`elapsedRealtimeNanos`), device model, Android version, and consent metadata.
- Never upload continuous location history or raw sensor recordings to Sarvam AI.
- Post-drive validation: `.venv/bin/python -m unittest discover -s docs/validation/field -v`.
