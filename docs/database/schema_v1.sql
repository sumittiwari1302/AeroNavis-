-- Disposable SQLite reference only. Run on an empty database.
PRAGMA foreign_keys = ON;
BEGIN;
CREATE TABLE region_version (
    region_id TEXT NOT NULL CHECK(length(region_id)>0),
    version TEXT NOT NULL CHECK(length(version)>0),
    release_seq INTEGER NOT NULL CHECK(release_seq>0),
    bytes INTEGER NOT NULL CHECK(bytes>0),
    relative_path TEXT NOT NULL UNIQUE,
    coverage_path TEXT NOT NULL,
    source_date TEXT NOT NULL,
    graph_format TEXT NOT NULL,
    manifest_digest TEXT NOT NULL CHECK(length(manifest_digest)=64 AND manifest_digest NOT GLOB '*[^0-9a-f]*'),
    state TEXT NOT NULL CHECK(state IN ('verified','quarantined')),
    verified_at_ms INTEGER NOT NULL CHECK(verified_at_ms>=0),
    created_at_ms INTEGER NOT NULL CHECK(created_at_ms>=0),
    updated_at_ms INTEGER NOT NULL CHECK(updated_at_ms>=created_at_ms),
    PRIMARY KEY(region_id, version),
    UNIQUE(region_id, release_seq)
);
CREATE TABLE active_region (
    region_id TEXT NOT NULL PRIMARY KEY,
    version TEXT NOT NULL,
    max_release_seq INTEGER NOT NULL CHECK(max_release_seq>0),
    created_at_ms INTEGER NOT NULL CHECK(created_at_ms>=0),
    updated_at_ms INTEGER NOT NULL CHECK(updated_at_ms>=created_at_ms),
    FOREIGN KEY(region_id, version) REFERENCES region_version(region_id, version)
        ON DELETE RESTRICT ON UPDATE RESTRICT
);
CREATE TRIGGER prevent_pack_replacement BEFORE INSERT ON region_version
WHEN EXISTS (SELECT 1 FROM region_version WHERE relative_path=NEW.relative_path
 OR (region_id=NEW.region_id AND (version=NEW.version OR release_seq=NEW.release_seq)))
BEGIN SELECT RAISE(ABORT, 'pack already installed'); END;
CREATE TRIGGER active_insert BEFORE INSERT ON active_region
WHEN EXISTS (SELECT 1 FROM active_region WHERE region_id=NEW.region_id)
 OR NOT EXISTS (SELECT 1 FROM region_version
    WHERE region_id=NEW.region_id AND version=NEW.version AND state='verified'
      AND release_seq=NEW.max_release_seq)
BEGIN SELECT RAISE(ABORT, 'invalid first activation'); END;
CREATE TRIGGER active_change BEFORE UPDATE ON active_region
WHEN NEW.region_id<>OLD.region_id OR NEW.max_release_seq<OLD.max_release_seq
 OR NOT EXISTS (SELECT 1 FROM region_version
    WHERE region_id=NEW.region_id AND version=NEW.version AND state='verified'
      AND NEW.max_release_seq=max(OLD.max_release_seq,release_seq))
BEGIN SELECT RAISE(ABORT, 'invalid region switch'); END;
CREATE TRIGGER prevent_active_quarantine BEFORE UPDATE OF state ON region_version
WHEN NEW.state<>'verified' AND EXISTS (SELECT 1 FROM active_region
    WHERE region_id=OLD.region_id AND version=OLD.version)
BEGIN SELECT RAISE(ABORT, 'region in use'); END;
CREATE TRIGGER immutable_pack BEFORE UPDATE OF region_id, version, release_seq,
    bytes, relative_path, coverage_path, source_date, graph_format, manifest_digest ON region_version
BEGIN SELECT RAISE(ABORT, 'immutable pack'); END;

CREATE TABLE transfer (
    transfer_id TEXT NOT NULL PRIMARY KEY,
    region_id TEXT NOT NULL,
    version TEXT NOT NULL,
    bytes_received INTEGER NOT NULL CHECK(bytes_received BETWEEN 0 AND expected_bytes),
    expected_bytes INTEGER NOT NULL CHECK(expected_bytes>0),
    validator TEXT,
    state TEXT NOT NULL CHECK(state IN ('queued','running','paused','failed','staged')),
    error_code TEXT,
    created_at_ms INTEGER NOT NULL CHECK(created_at_ms>=0),
    updated_at_ms INTEGER NOT NULL CHECK(updated_at_ms>=created_at_ms),
    CHECK(state<>'staged' OR bytes_received=expected_bytes),
    UNIQUE(region_id, version)
);
CREATE INDEX transfer_resume ON transfer(state, updated_at_ms);

CREATE TABLE privacy_preferences (
    singleton INTEGER NOT NULL PRIMARY KEY CHECK(singleton=1),
    history_enabled INTEGER NOT NULL DEFAULT 0 CHECK(history_enabled IN (0,1)),
    policy_version INTEGER NOT NULL CHECK(policy_version>0),
    generation INTEGER NOT NULL CHECK(generation>=0),
    created_at_ms INTEGER NOT NULL CHECK(created_at_ms>=0),
    updated_at_ms INTEGER NOT NULL CHECK(updated_at_ms>=created_at_ms)
);
INSERT INTO privacy_preferences
SELECT 1,0,1,0,strftime('%s','now')*1000,strftime('%s','now')*1000;
CREATE TRIGGER prevent_consent_replacement BEFORE INSERT ON privacy_preferences
BEGIN SELECT RAISE(ABORT, 'use consent transaction'); END;
CREATE TRIGGER consent_guard BEFORE UPDATE ON privacy_preferences
WHEN NEW.generation<>OLD.generation+1 OR NEW.policy_version<OLD.policy_version
 OR (NEW.policy_version<>OLD.policy_version AND NEW.history_enabled<>0)
BEGIN SELECT RAISE(ABORT, 'invalid consent transition'); END;
CREATE TRIGGER prevent_consent_removal BEFORE DELETE ON privacy_preferences
BEGIN SELECT RAISE(ABORT, 'missing privacy preference'); END;

CREATE TABLE navigation_session (
    session_id TEXT NOT NULL PRIMARY KEY CHECK(length(session_id)>0),
    mode TEXT NOT NULL CHECK(mode='car'),
    start_utc_ms INTEGER NOT NULL CHECK(start_utc_ms>=0),
    elapsed_ms INTEGER NOT NULL CHECK(elapsed_ms>=0),
    tracked_m REAL NOT NULL CHECK(tracked_m>=0),
    estimated_m REAL NOT NULL CHECK(estimated_m BETWEEN 0 AND tracked_m),
    unknown_ms INTEGER NOT NULL CHECK(unknown_ms BETWEEN 0 AND elapsed_ms),
    outage_ms INTEGER NOT NULL CHECK(outage_ms BETWEEN 0 AND elapsed_ms),
    max_bound_m REAL CHECK(max_bound_m IS NULL OR max_bound_m>=0),
    end_reason TEXT NOT NULL CHECK(end_reason IN ('stopped','completed','interrupted')),
    consent_generation INTEGER NOT NULL,
    created_at_ms INTEGER NOT NULL CHECK(created_at_ms>=0),
    updated_at_ms INTEGER NOT NULL CHECK(updated_at_ms=created_at_ms),
    expires_at_ms INTEGER NOT NULL CHECK(expires_at_ms=created_at_ms+2592000000)
);
CREATE INDEX history_expiry ON navigation_session(expires_at_ms);
CREATE TRIGGER allow_current_consent BEFORE INSERT ON navigation_session
WHEN EXISTS (SELECT 1 FROM navigation_session WHERE session_id=NEW.session_id)
 OR NOT EXISTS (SELECT 1 FROM privacy_preferences
    WHERE singleton=1 AND history_enabled=1 AND generation=NEW.consent_generation)
BEGIN SELECT RAISE(ABORT, 'history not authorized'); END;
CREATE TRIGGER invalidate_history AFTER UPDATE ON privacy_preferences
BEGIN DELETE FROM navigation_session; END;
CREATE TRIGGER immutable_summary BEFORE UPDATE ON navigation_session
BEGIN SELECT RAISE(ABORT, 'immutable summary'); END;
PRAGMA user_version=1;
COMMIT;
