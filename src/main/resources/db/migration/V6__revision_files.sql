CREATE UNIQUE INDEX models_owner_identity ON models (owner_id, id);
CREATE UNIQUE INDEX revisions_model_identity ON revisions (model_id, id);

CREATE TABLE revision_files (
    revision_id TEXT NOT NULL,
    id TEXT NOT NULL,
    model_id TEXT NOT NULL,
    owner_id TEXT NOT NULL,
    blob_id TEXT NOT NULL,
    relative_path TEXT NOT NULL,
    kind TEXT NOT NULL CHECK (kind IN ('MESH', 'CAD', 'PROJECT', 'DOCUMENT', 'IMAGE')),
    created_at BIGINT NOT NULL,
    PRIMARY KEY (revision_id, id),
    FOREIGN KEY (owner_id, model_id) REFERENCES models (owner_id, id),
    FOREIGN KEY (model_id, revision_id) REFERENCES revisions (model_id, id) ON DELETE CASCADE,
    FOREIGN KEY (owner_id, blob_id) REFERENCES blobs (owner_id, id)
);

CREATE INDEX revision_files_blob ON revision_files (owner_id, blob_id);
