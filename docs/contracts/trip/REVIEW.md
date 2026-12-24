# Issue #6 review evidence

Use [the lifecycle](README.md) and [synthetic messages](examples.json) offline. Each row below is an independent walkthrough. Commands are a catalogue, not a log. Match route requests to results by trip, request and pin. Each alternative result replaces the corresponding success in a separate run. Geometry references stand for in-memory handles. Distances are illustrative.

Start with T1 on pilot v1. For a live setup, apply open → P → OK(P) → begin → fresh reliable fix and mount checks → L → OK(L). For each event write down phase, pending ID, accepted route and cue eligibility. Reject invalid callbacks before altering any of those fields. Compare the final state with the expected column.

| Ordered events | Expected | Observed in manual contract walkthrough |
|---|---|---|
| open → P with permission denied → OK(P) → ask denied | Manual preview remains usable | Preview P retained 1,200 m and two maneuvers. No live pose, service or cue. |
| Preview P → begin → wait without a fix → fresh checks → L → OK(L) | Pin cannot act as a fix | Acquiring waited. L used a different origin, then Guiding used L at 1,350 m. |
| Live setup → A pending → B replaces A → OK(B) → OK(A), repeat with CANCELLED(A) | B wins even if A finishes last | B consumed the slot. In both runs A failed the pending check. B remained at 980 m with LEFT at 400 m. |
| Live setup → A → B → cancelA → OK(A) → OK(B) | Old cancellation cannot cancel B | B stayed pending through both obsolete events and then became current. |
| P pending → select another destination with fresh request Q → OK(P) | Never display P for Q | Planning kept Q pending with no accepted route. |
| Live setup → A → activate v2 → receive A tagged v2 → OK(A) tagged v1 | Use v1 throughout T1 | Wrong pin rejected. Valid A used v1. New sessions can select v2. |
| Live setup → B → pinned files disappear → late OK(B) | Missing region blocks guidance | Service stopped, Browse showed REGION_MISSING and no geometry. B had no valid trip. |
| Live setup → rotate → process dies → restore T2 → late OK(L) | Rotation keeps guidance, restart cannot resume it | Rotation read L once. Cold Restore had no pin or endpoints. T2 ignored T1, even with a previously displayed arrow. |
| Live setup → A → notification Stop → map Stop → OK(A) | Stop wins and teardown happens once | First Stop invalidated T1. Neither the repeated Stop nor A changed Stopped. |
| Live setup → B → permission revoked → OK(B) | No live route after revocation | Tracking ended before B could publish. Only the valid manual preview could remain. |
| Guiding on B → credible progress 390–410 m → network reconnects | Withhold the 400 m turn | Remaining interval spanned zero. Guidance stayed PAUSED through reconnection. |
| P → OUTSIDE_COVERAGE, repeat independently with NO_PATH or UNSUPPORTED_DEVICE | Distinct failures with no fabricated path | The first identified the polygon cutout, the second had no legal route and the third named the unavailable router. None carried geometry. |

## Reproduction and limitations

From the repository root run `python3 -m json.tool docs/contracts/trip/examples.json` to check syntax. Checked with Python 3.15.2. Review each success for matching identity, ordered offsets and terminal ARRIVE. Check that no failure carries a route. Compare the cutout with the [boundary fixture](../../coverage/cases.json).

These are desk checks of a proposed interface. No Android lifecycle, real geometry, permission dialog, service, concurrent worker, timing threshold or engine performance was tested. Reviewer `shahkhushi0307` should repeat the walkthrough before merge. Carry the ordering cases into #8 and #14, stale display checks into #15 and lease loss into #24.
