-- Model registry only; no changes to existing history records.
CREATE TABLE IF NOT EXISTS operations_model_artifacts (
 sha256 TEXT PRIMARY KEY CHECK(length(sha256)=64),
 manifest TEXT NOT NULL CHECK(length(manifest) BETWEEN 1 AND 2000000),
 signature TEXT NOT NULL CHECK(length(signature)=86),
 created_at_ms INTEGER NOT NULL
) STRICT;
CREATE TABLE IF NOT EXISTS operations_model_active (
 id INTEGER PRIMARY KEY CHECK(id=1),
 sha256 TEXT REFERENCES operations_model_artifacts(sha256),
 previous_sha256 TEXT REFERENCES operations_model_artifacts(sha256),
 review_id TEXT,
 activated_at_ms INTEGER
) STRICT;
INSERT OR IGNORE INTO operations_model_active(id) VALUES(1);
INSERT OR IGNORE INTO operations_schema(version) VALUES(2);
