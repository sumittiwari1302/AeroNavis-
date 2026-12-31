"""Tests for Issue #53 model promotion gate."""

from __future__ import annotations

import unittest
from dataclasses import replace
from unittest.mock import patch

from ml.src.evaluation.promotion.promotion_gate import (
    PromotionDecision,
    TripPairedMetrics,
    evaluate_promotion_gate,
)


def _good_trips() -> list[TripPairedMetrics]:
    return [
        TripPairedMetrics(f"trip-{i}", baseline_p95_m=12.0, candidate_p95_m=8.0, baseline_coverage=0.96, candidate_coverage=0.97, baseline_availability=0.98, candidate_availability=0.98, candidate_false_turns=0)
        for i in range(6)
    ]


class PromotionGateTests(unittest.TestCase):
    def test_invalid_policy_and_unrepresentable_inputs_fail_closed(self):
        for seed in (-1, True, None):
            result = evaluate_promotion_gate("m", "d", "c", _good_trips(), 5, True, seed=seed)
            self.assertIn("INVALID_POLICY", result.reasons)
        trips = _good_trips()
        result = evaluate_promotion_gate("m", "d", "c", trips, 10**500, True)
        self.assertIsNone(result.p95_cpu_latency_ms)
        self.assertEqual(result.decision, PromotionDecision.OMIT_BASELINE_ONLY)
        trips[0] = replace(trips[0], baseline_p95_m=10**500)
        self.assertIn("INVALID_METRICS", evaluate_promotion_gate("m", "d", "c", trips, 5, True).reasons)

    def test_lower_error_but_worse_bound_coverage_fails(self) -> None:
        trips = [
            TripPairedMetrics(f"trip-{i}", 12.0, 7.0, 0.96, 0.91, 0.98, 0.98, 0)
            for i in range(6)
        ]
        res = evaluate_promotion_gate("tcn_int8", "mid", "tunnel", trips, p95_cpu_latency_ms=8.0, holdout_certifiable=True)
        self.assertEqual(res.decision, PromotionDecision.OMIT_BASELINE_ONLY)
        self.assertTrue(any("BOUND_COVERAGE_REGRESSION" in r for r in res.reasons))

    def test_bootstrap_ci_including_zero_improvement_fails(self) -> None:
        # Mixed trip outcomes: mean > 0, but CI spans negative/zero
        trips = [
            TripPairedMetrics("t1", 10.0, 8.0, 0.96, 0.96, 0.98, 0.98, 0),
            TripPairedMetrics("t2", 10.0, 11.5, 0.96, 0.96, 0.98, 0.98, 0),
            TripPairedMetrics("t3", 10.0, 9.0, 0.96, 0.96, 0.98, 0.98, 0),
            TripPairedMetrics("t4", 10.0, 10.8, 0.96, 0.96, 0.98, 0.98, 0),
            TripPairedMetrics("t5", 10.0, 8.5, 0.96, 0.96, 0.98, 0.98, 0),
        ]
        res = evaluate_promotion_gate("tcn_int8", "mid", "urban", trips, p95_cpu_latency_ms=8.0, holdout_certifiable=True)
        self.assertEqual(res.decision, PromotionDecision.OMIT_BASELINE_ONLY)
        self.assertTrue(any("CI_INCLUDES_ZERO" in r for r in res.reasons))

    def test_missing_or_uncollected_evidence_produces_documented_omission(self) -> None:
        res = evaluate_promotion_gate("tcn_int8", "entry", "tunnel", [], p95_cpu_latency_ms=None, holdout_certifiable=False)
        self.assertEqual(res.decision, PromotionDecision.OMIT_BASELINE_ONLY)
        self.assertIn("HOLDOUT_NOT_CERTIFIABLE_OR_UNCOLLECTED", res.reasons)

    def test_latency_exceeded_or_false_turn_fails(self) -> None:
        res_lat = evaluate_promotion_gate("tcn_f32", "entry", "urban", _good_trips(), p95_cpu_latency_ms=18.5, holdout_certifiable=True)
        self.assertEqual(res_lat.decision, PromotionDecision.OMIT_BASELINE_ONLY)
        self.assertTrue(any("LATENCY_BUDGET_FAILED" in r for r in res_lat.reasons))

    def test_invalid_evidence_cannot_promote(self):
        good = _good_trips()
        ids = {t.trip_id for t in good}
        for rows, reason in [([good[0]] * 5, "DUPLICATE_TRIP"), (good[:-1], "HOLDOUT_ROSTER_MISMATCH"),
                             (good, "INVALID_OR_MISSING_ARTIFACT")]:
            self.assertIn(reason, evaluate_promotion_gate("m","d","c",rows,5,True,expected_trip_ids=ids).reasons)
        for bad in (None, float("inf"), float("nan"), -1):
            rows = [replace(good[0], candidate_p95_m=bad), *good[1:]]
            self.assertIn("INVALID_METRICS", evaluate_promotion_gate("m","d","c",rows,5,True).reasons)

    @patch("ml.src.evaluation.promotion.promotion_gate._artifact_ok", return_value=True)
    def test_all_gates_passing_promotes_candidate(self, checked) -> None:
        res = evaluate_promotion_gate("tcn_int8", "mid", "tunnel", _good_trips(), p95_cpu_latency_ms=6.5, holdout_certifiable=True, expected_trip_ids={t.trip_id for t in _good_trips()})
        checked.assert_called_once()
        self.assertEqual(res.decision, PromotionDecision.PROMOTE)
        self.assertEqual(res.reasons, [])
        self.assertGreater(res.ci95_improvement_low_m, 0.0)


if __name__ == "__main__":
    unittest.main()
