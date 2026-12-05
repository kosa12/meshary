-- Advisory geometry details reported by the owner's browser. Validated on write; never used for authorization.
CREATE TABLE file_metadata (
    owner_id TEXT NOT NULL,
    blob_id TEXT NOT NULL,
    parser TEXT NOT NULL CHECK (parser IN ('stl', 'obj', '3mf', 'step')),
    parser_version INTEGER NOT NULL CHECK (parser_version BETWEEN 1 AND 1000),
    status TEXT NOT NULL CHECK (status IN ('SUCCEEDED', 'FAILED')),
    error TEXT,
    dimension_x DOUBLE,
    dimension_y DOUBLE,
    dimension_z DOUBLE,
    unit TEXT,
    triangles INTEGER,
    object_count INTEGER,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (owner_id, blob_id, parser),
    FOREIGN KEY (owner_id, blob_id) REFERENCES blobs (owner_id, id) ON DELETE CASCADE
);
