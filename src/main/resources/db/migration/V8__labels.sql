-- Collections and tags share one table: a label is unique per owner, kind and normalized name.
CREATE TABLE labels (
    id TEXT NOT NULL PRIMARY KEY,
    owner_id TEXT NOT NULL REFERENCES accounts (id),
    kind TEXT NOT NULL CHECK (kind IN ('COLLECTION', 'TAG')),
    name TEXT NOT NULL,
    normalized_name TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    UNIQUE (owner_id, kind, normalized_name),
    UNIQUE (owner_id, id)
);

CREATE TABLE model_labels (
    model_id TEXT NOT NULL,
    label_id TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    PRIMARY KEY (model_id, label_id),
    FOREIGN KEY (owner_id, model_id) REFERENCES models (owner_id, id) ON DELETE CASCADE,
    FOREIGN KEY (owner_id, label_id) REFERENCES labels (owner_id, id) ON DELETE CASCADE
);

CREATE INDEX model_labels_label ON model_labels (owner_id, label_id);
