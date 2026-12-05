CREATE TABLE models (
    id TEXT NOT NULL PRIMARY KEY,
    owner_id TEXT NOT NULL REFERENCES accounts (id),
    title TEXT NOT NULL CHECK (length(trim(title)) BETWEEN 1 AND 120),
    description TEXT,
    author TEXT,
    source_url TEXT,
    license TEXT,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE INDEX models_owner_updated ON models (owner_id, updated_at DESC, id);

CREATE TABLE revisions (
    id TEXT NOT NULL PRIMARY KEY,
    model_id TEXT NOT NULL REFERENCES models (id) ON DELETE CASCADE,
    state TEXT NOT NULL CHECK (state IN ('DRAFT', 'PUBLISHED', 'DISCARDED')),
    created_at BIGINT NOT NULL
);

CREATE INDEX revisions_model ON revisions (model_id);
CREATE UNIQUE INDEX revisions_one_draft_per_model ON revisions (model_id) WHERE state = 'DRAFT';
