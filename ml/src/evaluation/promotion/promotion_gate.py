#!/usr/bin/env python3
"""Clustered trip-level model promotion gate (Issue #53)."""

from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from math import isfinite
from numbers import Real

import numpy as np

from ml.scripts.export.compatibility import validate_compatibility_manifest


def _finite(value: object) -> bool:
    try:
        return isinstance(value, Real) and not isinstance(value, bool) and isfinite(value)
    except OverflowError:
        return False


def _artifact_ok(model_id: str, manifest: dict | None, artifact: bytes | None) -> bool:
    if not isinstance(manifest, dict) or not isinstance(artifact, bytes) or artifact[4:8] != b"TFL3":
        return False
    try:
        if (manifest["model_id"] != model_id or model_id != "tcn_speed_change_v1"
                or manifest["runtime"] != "litert_cpu_int8"
                or manifest["promotion_status"] != "ELIGIBLE_FOR_ANDROID_GATE_41"
                or manifest["input_domain"] != "normalized_vehicle_flu_100hz"
                or not manifest["model_version"].strip()
                or "synthetic" in manifest["model_version"].lower()
                or len(bytes.fromhex(manifest["source_checkpoint_sha256"])) != 32
                or not validate_compatibility_manifest(manifest, artifact)[0]):
            return False
        from ai_edge_litert.interpreter import Interpreter
        interpreter = Interpreter(model_content=artifact)
        interpreter.allocate_tensors()
        (inp,) = interpreter.get_input_details()
        (out,) = interpreter.get_output_details()
        for actual, key in ((inp, "input_tensor"), (out, "output_tensor")):
            spec = manifest[key]
            if (list(actual["shape"]) != spec["shape"]
                    or list(actual["shape_signature"]) != spec["shape"]
                    or actual["dtype"] != np.int8):
                return False
            scale, zero = actual["quantization"]
            if not scale > 0 or not np.isfinite(scale) or zero != spec["quantization"]["zero_point"] or scale != spec["quantization"]["scale"]:
                return False
        interpreter.set_tensor(inp["index"], np.full((1, 200, 6), inp["quantization"][1], dtype=np.int8))
        interpreter.invoke()
        output = interpreter.get_tensor(out["index"])
        if output.shape != (1, 2):
            return False
        output_scale, output_zero = out["quantization"]
        delta, sigma = (output[0].astype(float) - output_zero) * output_scale
        return bool(-30 <= delta <= 30 and 0.01 <= sigma <= 20)
    except (ImportError, RuntimeError, ValueError, TypeError, KeyError, AttributeError, OverflowError):
        return False


class PromotionDecision(str, Enum):
    PROMOTE = "PROMOTE"
    OMIT_BASELINE_ONLY = "OMIT_BASELINE_ONLY"


@dataclass(frozen=True)
class TripPairedMetrics:
    trip_id: str
    baseline_p95_m: float
    candidate_p95_m: float
    baseline_coverage: float
    candidate_coverage: float
    baseline_availability: float
    candidate_availability: float
    candidate_false_turns: int


@dataclass(frozen=True)
class CandidateDecision:
    model_id: str
    device_tier: str
    condition: str
    decision: PromotionDecision
    reasons: list[str]
    ci95_improvement_low_m: float | None
    ci95_improvement_high_m: float | None
    p95_cpu_latency_ms: float | None


def evaluate_promotion_gate(
    model_id: str,
    device_tier: str,
    condition: str,
    trips: list[TripPairedMetrics],
    p95_cpu_latency_ms: float | None,
    holdout_certifiable: bool,
    min_trips: int = 5,
    max_latency_ms: float = 15.0,
    min_coverage: float = 0.95,
    bootstrap_samples: int = 2000,
    seed: int = 42,
    *,
    expected_trip_ids: set[str] | None = None,
    manifest: dict | None = None,
    artifact: bytes | None = None,
) -> CandidateDecision:
    """Evaluate whether a candidate model qualifies for promotion over baseline."""
    reasons: list[str] = []

    def omit(reason: str) -> CandidateDecision:
        return CandidateDecision(model_id, device_tier, condition, PromotionDecision.OMIT_BASELINE_ONLY,
                                 reasons + [reason], None, None, None)

    if not all(isinstance(v, str) and v.strip() for v in (model_id, device_tier, condition)):
        return omit("INVALID_METADATA")
    if (type(min_trips) is not int or min_trips < 5 or not _finite(min_coverage) or not 0.95 <= min_coverage <= 1
            or not _finite(max_latency_ms) or not 0 < max_latency_ms <= 15
            or type(seed) is not int or seed < 0
            or type(bootstrap_samples) is not int or bootstrap_samples < 2000):
        return omit("INVALID_POLICY")
    if not isinstance(trips, list):
        return omit("INVALID_ROSTER")
    if holdout_certifiable is not True:
        reasons.append("HOLDOUT_NOT_CERTIFIABLE_OR_UNCOLLECTED")
    if len(trips) < min_trips:
        reasons.append(f"INSUFFICIENT_TRIPS ({len(trips)} < {min_trips})")
    if not _finite(p95_cpu_latency_ms) or not 0 < p95_cpu_latency_ms <= max_latency_ms:
        reasons.append(f"LATENCY_BUDGET_FAILED (requires positive latency <= {max_latency_ms} ms)")
        if not _finite(p95_cpu_latency_ms):
            p95_cpu_latency_ms = None

    if not trips:
        return CandidateDecision(
            model_id=model_id,
            device_tier=device_tier,
            condition=condition,
            decision=PromotionDecision.OMIT_BASELINE_ONLY,
            reasons=reasons,
            ci95_improvement_low_m=None,
            ci95_improvement_high_m=None,
            p95_cpu_latency_ms=p95_cpu_latency_ms,
        )

    ids: set[str] = set()
    for t in trips:
        if not isinstance(t, TripPairedMetrics) or not isinstance(t.trip_id, str) or not t.trip_id.strip():
            return omit("MISSING_TRIP")
        key = t.trip_id.strip()
        if key in ids:
            return omit("DUPLICATE_TRIP")
        ids.add(key)
        if (not all(_finite(v) and 0 <= v <= 1 for v in (
                t.baseline_coverage, t.candidate_coverage, t.baseline_availability, t.candidate_availability))
                or not all(_finite(v) and v >= 0 for v in (t.baseline_p95_m, t.candidate_p95_m))
                or type(t.candidate_false_turns) is not int or t.candidate_false_turns < 0):
            return omit("INVALID_METRICS")
    if ids != expected_trip_ids:
        reasons.append("HOLDOUT_ROSTER_MISMATCH")
    if not _artifact_ok(model_id, manifest, artifact):
        reasons.append("INVALID_OR_MISSING_ARTIFACT")

    # Check false-guidance, coverage, and availability regressions
    if any(t.candidate_false_turns > 0 for t in trips):
        reasons.append("FALSE_TURN_GUIDANCE_OBSERVED")

    mean_base_cov = float(np.mean([t.baseline_coverage for t in trips]))
    mean_cand_cov = float(np.mean([t.candidate_coverage for t in trips]))
    if mean_cand_cov < mean_base_cov or mean_cand_cov < min_coverage:
        reasons.append(f"BOUND_COVERAGE_REGRESSION ({mean_cand_cov:.3f} vs baseline {mean_base_cov:.3f})")

    mean_base_avail = float(np.mean([t.baseline_availability for t in trips]))
    mean_cand_avail = float(np.mean([t.candidate_availability for t in trips]))
    if mean_cand_avail < mean_base_avail:
        reasons.append(f"AVAILABILITY_REGRESSION ({mean_cand_avail:.3f} < {mean_base_avail:.3f})")

    # Trip-clustered bootstrap 95% CI on paired p95 error improvement (baseline - candidate)
    improvements = np.array([t.baseline_p95_m - t.candidate_p95_m for t in trips], dtype=np.float64)
    rng = np.random.default_rng(seed)
    n = len(improvements)
    boot_means = np.empty(bootstrap_samples, dtype=np.float64)
    for b in range(bootstrap_samples):
        idx = rng.integers(0, n, size=n)
        boot_means[b] = float(np.mean(improvements[idx]))
    ci_low = float(np.percentile(boot_means, 2.5))
    ci_high = float(np.percentile(boot_means, 97.5))

    if not isfinite(ci_low) or not isfinite(ci_high) or ci_low <= 0.0:
        reasons.append(f"CI_INCLUDES_ZERO_OR_NEGATIVE_IMPROVEMENT ([{ci_low:.3f}, {ci_high:.3f}] m)")

    decision = PromotionDecision.PROMOTE if not reasons else PromotionDecision.OMIT_BASELINE_ONLY
    return CandidateDecision(
        model_id=model_id,
        device_tier=device_tier,
        condition=condition,
        decision=decision,
        reasons=reasons,
        ci95_improvement_low_m=round(ci_low, 4),
        ci95_improvement_high_m=round(ci_high, 4),
        p95_cpu_latency_ms=p95_cpu_latency_ms,
    )
