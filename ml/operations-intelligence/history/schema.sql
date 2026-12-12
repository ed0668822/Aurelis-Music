-- Dedicated operations database only. No user, song or account identifiers.
CREATE TABLE IF NOT EXISTS operations_windows_v1 (
  window_start_ms INTEGER PRIMARY KEY CHECK(window_start_ms >= 0 AND window_start_ms % 300000 = 0),
  observed_at_ms INTEGER NOT NULL CHECK(observed_at_ms >= window_start_ms + 300000 AND observed_at_ms < window_start_ms + 600000),
  schema_version INTEGER NOT NULL CHECK(schema_version = 1),
  feature_count INTEGER NOT NULL CHECK(feature_count BETWEEN 1 AND 40),
  key_id TEXT NOT NULL CHECK(length(key_id) BETWEEN 1 AND 64),
  nonce TEXT NOT NULL CHECK(length(nonce) = 16),
  ciphertext TEXT NOT NULL CHECK(length(ciphertext) BETWEEN 24 AND 16384)
) STRICT;
CREATE TABLE IF NOT EXISTS operations_schema (
  version INTEGER PRIMARY KEY,
  applied_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
) STRICT;
INSERT OR IGNORE INTO operations_schema(version) VALUES(1);
