"""Unit tests for Sarvam AI proxy configuration and language matrix."""

import os
import unittest

from backend.sarvam_proxy.languages import SUPPORTED_LANGUAGES


class SarvamProxyUnitTests(unittest.TestCase):
    def test_missing_provider_key(self):
        from unittest.mock import patch

        from backend.sarvam_proxy import app
        with patch.dict(os.environ, {"SARVAM_API_KEY": ""}), self.assertRaises(app.HTTPException) as error:
            app._get_api_key()
        self.assertEqual(error.exception.status_code,503)

    def test_supported_languages_include_11_verified_languages(self) -> None:
        self.assertEqual(len(SUPPORTED_LANGUAGES), 11)
        self.assertIn("hi-IN", SUPPORTED_LANGUAGES)
        self.assertIn("en-IN", SUPPORTED_LANGUAGES)
        self.assertEqual(SUPPORTED_LANGUAGES["od-IN"].bulbul_code, "od-IN")

    def test_env_example_contains_placeholder_only(self) -> None:
        env_path = os.path.join(os.path.dirname(__file__), ".env.example")
        with open(env_path, "r", encoding="utf-8") as fh:
            content = fh.read()
        self.assertIn("SARVAM_API_KEY=your_sarvam_api_key_here", content)

    def test_per_client_tokens_and_constant_time_auth(self) -> None:
        from unittest.mock import patch

        from backend.sarvam_proxy import app

        token_a = "a" * 32
        token_b = "b" * 32
        with patch.dict(
            os.environ,
            {
                "VOICE_GATEWAY_TOKEN": "",
                "VOICE_GATEWAY_TOKENS": f"alpha:{token_a}, beta:{token_b}, weak:short",
            },
        ):
            tokens = app._configured_tokens()
            self.assertEqual(set(tokens.keys()), {"alpha", "beta"})
            self.assertEqual(app._authenticate_client(f"Bearer {token_a}", tokens), "alpha")
            self.assertEqual(app._authenticate_client(f"Bearer {token_b}", tokens), "beta")
            self.assertIsNone(app._authenticate_client("Bearer short", tokens))
            self.assertIsNone(app._authenticate_client("Bearer " + "c" * 32, tokens))

    def test_rate_limiter_isolates_clients_and_evicts_stale_buckets(self) -> None:
        from backend.sarvam_proxy.app import SlidingWindowRateLimiter

        limiter = SlidingWindowRateLimiter(limit=2, window_sec=60.0, max_clients=2)
        self.assertTrue(limiter.allow("alpha", now=10.0))
        self.assertTrue(limiter.allow("alpha", now=11.0))
        self.assertFalse(limiter.allow("alpha", now=12.0))
        # Different client has its own bucket.
        self.assertTrue(limiter.allow("beta", now=12.0))
        # Bounded max_clients rejects new client while both buckets are active.
        self.assertFalse(limiter.allow("gamma", now=13.0))
        # After the window elapses, stale buckets are evicted so gamma succeeds.
        self.assertTrue(limiter.allow("gamma", now=80.0))

    def test_default_bucket_is_scoped_to_limiter_and_cleared(self) -> None:
        from backend.sarvam_proxy.app import SlidingWindowRateLimiter

        first = SlidingWindowRateLimiter(limit=1)
        second = SlidingWindowRateLimiter(limit=1)
        self.assertTrue(first.allow("default", now=1))
        self.assertFalse(first.allow("default", now=2))
        self.assertTrue(second.allow("default", now=2))
        first.clear()
        self.assertTrue(first.allow("default", now=3))
        self.assertFalse(second.allow("default", now=3))

    def test_distributed_rate_limit_backend_fails_closed(self) -> None:
        from unittest.mock import patch

        from backend.sarvam_proxy import app

        with patch.dict(os.environ, {"VOICE_RATE_LIMIT_BACKEND": "memory"}):
            self.assertTrue(app._check_rate_limit_backend())
        with patch.dict(os.environ, {"VOICE_RATE_LIMIT_BACKEND": "redis"}):
            self.assertFalse(app._check_rate_limit_backend())
        with patch.dict(os.environ, {"VOICE_RATE_LIMIT_BACKEND": "unknown"}):
            self.assertFalse(app._check_rate_limit_backend())


if __name__ == "__main__":
    unittest.main()
