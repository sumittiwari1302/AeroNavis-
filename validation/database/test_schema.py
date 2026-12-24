"""Synthetic host tests for the proposed local contract. No user database access."""
import sqlite3
import tempfile
import unittest
from pathlib import Path

SCHEMA = Path(__file__).resolve().parents[2] / "docs/database/schema_v1.sql"
TTL = 30 * 24 * 60 * 60 * 1000


class LocalContract(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name) / "fixture.db"
        self.db = self.connect()
        self.db.executescript(SCHEMA.read_text(encoding="utf-8"))

    def connect(self):
        db = sqlite3.connect(self.path, isolation_level=None)
        self.addCleanup(db.close)
        db.execute("PRAGMA foreign_keys=ON")
        return db

    def scalar(self, sql, args=()):
        return self.db.execute(sql, args).fetchone()[0]

    def pack(self, seq, state="verified"):
        self.db.execute(
            "INSERT INTO region_version VALUES ('r',?,?,100,?,'polygon','2026-01-01',"
            "'v1',?,?,1,1,1)", (str(seq), seq, f"packs/{seq}", "a"*64, state)
        )

    def select_first(self):
        self.pack(1)
        self.db.execute("INSERT INTO active_region VALUES ('r','1',1,1,1)")

    def consent(self, enabled):
        self.db.execute("UPDATE privacy_preferences SET history_enabled=?,"
                        "generation=generation+1,updated_at_ms=updated_at_ms+1", (enabled,))

    def save(self, connection=None, **changes):
        data = dict(session_id="s", mode="car", start_utc_ms=500, elapsed_ms=500,
                    tracked_m=10, estimated_m=2, unknown_ms=400, outage_ms=450,
                    max_bound_m=None, end_reason="completed", consent_generation=1,
                    created_at_ms=1000, updated_at_ms=1000, expires_at_ms=1000+TTL)
        data.update(changes)
        fields = ",".join(data)
        params = ",".join(":"+key for key in data)
        (connection or self.db).execute(
            f"INSERT INTO navigation_session ({fields}) VALUES ({params})", data)

    def test_fresh_store(self):
        self.assertEqual(self.scalar("PRAGMA user_version"), 1)
        self.assertEqual(self.scalar("SELECT history_enabled FROM privacy_preferences"), 0)
        self.assertEqual(self.scalar("PRAGMA integrity_check"), "ok")
        self.assertFalse(self.db.execute("PRAGMA foreign_key_check").fetchall())
        with self.assertRaises(sqlite3.IntegrityError):
            self.save(consent_generation=0)

    def test_composite_fk_and_quarantine(self):
        self.pack(1, "quarantined")
        self.pack(2)
        for key in ("1", "3"):
            with self.assertRaises(sqlite3.IntegrityError):
                self.db.execute("INSERT INTO active_region VALUES ('r',?,?,1,1)", (key,int(key)))
        self.db.execute("INSERT INTO active_region VALUES ('r','2',2,1,1)")
        for sql in ["DELETE FROM region_version WHERE version='2'",
                    "UPDATE region_version SET state='quarantined' WHERE version='2'",
                    "UPDATE region_version SET bytes=101 WHERE version='2'",
                    "UPDATE active_region SET version='1'"]:
            with self.assertRaises(sqlite3.IntegrityError):
                self.db.execute(sql)

    def test_interrupted_switch_and_reopen(self):
        self.select_first()
        self.db.execute("BEGIN")
        self.pack(2)
        self.db.execute("UPDATE active_region SET version='2',max_release_seq=2")
        self.db.close()
        self.db = self.connect()
        self.assertEqual(self.scalar("SELECT version FROM active_region"), "1")
        self.assertEqual(self.scalar("SELECT count(*) FROM region_version"), 1)

    def test_local_rollback_keeps_sequence_floor(self):
        self.select_first()
        self.pack(2)
        self.db.execute("UPDATE active_region SET version='2',max_release_seq=2")
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("UPDATE active_region SET version='1',max_release_seq=1")
        self.db.execute("UPDATE active_region SET version='1'")
        self.assertEqual(self.scalar("SELECT max_release_seq FROM active_region"), 2)

    def test_transfer_resume(self):
        self.db.execute("INSERT INTO transfer VALUES "
                        "('t','r','2',3,10,'validator','paused',NULL,1,1)")
        for clause in ["bytes_received=11", "state='staged'", "bytes_received=-1"]:
            with self.assertRaises(sqlite3.IntegrityError):
                self.db.execute("UPDATE transfer SET "+clause)
        self.assertEqual(self.connect().execute("SELECT bytes_received FROM transfer").fetchone(), (3,))
        self.db.execute("UPDATE transfer SET bytes_received=10,state='staged',updated_at_ms=2")
        self.db.execute("DELETE FROM transfer WHERE state='staged'")
        self.assertEqual(self.scalar("SELECT count(*) FROM transfer"), 0)

    def test_summary_constraints_and_expiry(self):
        self.consent(1)
        for bad in [dict(estimated_m=11), dict(unknown_ms=501), dict(max_bound_m=-1),
                    dict(outage_ms=501), dict(expires_at_ms=1001+TTL)]:
            with self.assertRaises(sqlite3.IntegrityError):
                self.save(**bad)
        self.save()
        self.assertIsNone(self.scalar("SELECT max_bound_m FROM navigation_session"))
        with self.assertRaises(sqlite3.IntegrityError):
            self.save()
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("UPDATE navigation_session SET tracked_m=15")
        read = "SELECT count(*) FROM navigation_session WHERE expires_at_ms>?"
        self.assertEqual(self.scalar(read,(999+TTL,)),1)
        self.assertEqual(self.scalar(read,(1000+TTL,)),0)
        self.db.execute("DELETE FROM navigation_session WHERE expires_at_ms<=?",(1000+TTL,))
        self.assertEqual(self.scalar("SELECT count(*) FROM navigation_session"),0)

    def test_late_writer_after_clear_and_reenable(self):
        self.consent(1)
        stale = self.connect()
        self.save()
        self.consent(1)  # clear and retain opt-in
        self.assertEqual(self.scalar("SELECT count(*) FROM navigation_session"),0)
        with self.assertRaises(sqlite3.IntegrityError):
            self.save(stale)
        self.save(consent_generation=2)
        self.consent(0)
        self.consent(1)
        with self.assertRaises(sqlite3.IntegrityError):
            self.save(stale, consent_generation=2)
        self.assertEqual(self.scalar("SELECT count(*) FROM navigation_session"),0)

    def test_policy_change_requires_new_consent(self):
        self.consent(1)
        self.save()
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute("UPDATE privacy_preferences SET policy_version=2,generation=2")
        self.db.execute("UPDATE privacy_preferences SET policy_version=2,generation=2,history_enabled=0")
        self.assertEqual(self.scalar("SELECT count(*) FROM navigation_session"),0)

    def test_map_removal_preserves_opted_in_history(self):
        self.select_first()
        self.consent(1)
        self.save()
        self.db.execute("DELETE FROM active_region")
        self.db.execute("DELETE FROM region_version")
        self.db.close()
        self.db = self.connect()
        self.assertEqual(self.scalar("SELECT count(*) FROM navigation_session"),1)
        self.assertFalse(self.db.execute("PRAGMA foreign_key_check").fetchall())

    def test_replace_cannot_bypass_update_guards(self):
        self.select_first()
        self.consent(1)
        self.save()
        for table in ("privacy_preferences", "navigation_session", "region_version", "active_region"):
            with self.subTest(table=table), self.assertRaises(sqlite3.IntegrityError):
                self.db.execute(f"INSERT OR REPLACE INTO {table} SELECT * FROM {table}")
