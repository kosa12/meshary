CREATE TABLE blobs (
    id TEXT NOT NULL PRIMARY KEY,
    owner_id TEXT NOT NULL REFERENCES accounts (id),
    sha256 TEXT CHECK (length(sha256) = 64),
    size_bytes BIGINT CHECK (size_bytes >= 0),
    staging_id TEXT UNIQUE,
    state TEXT NOT NULL CHECK (state IN ('RECEIVING', 'STAGING', 'READY', 'MISSING', 'BLOCKED')),
    UNIQUE (owner_id, sha256),
    UNIQUE (owner_id, id),
    CHECK ((state = 'RECEIVING' AND sha256 IS NULL AND size_bytes IS NULL)
        OR (state <> 'RECEIVING' AND sha256 IS NOT NULL AND size_bytes IS NOT NULL)),
    CHECK ((state IN ('RECEIVING', 'STAGING', 'BLOCKED')) = (staging_id IS NOT NULL))
);

CREATE INDEX blobs_state ON blobs (state);
