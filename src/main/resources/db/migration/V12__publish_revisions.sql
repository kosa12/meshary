-- A draft becomes an immutable published revision with a per-model sequence number and an optional changelog.
-- models.current_revision_id points at the revision the library shows; it is set only when a revision is published.
ALTER TABLE revisions ADD COLUMN sequence INTEGER CHECK (sequence IS NULL OR sequence >= 1);
ALTER TABLE revisions ADD COLUMN changelog TEXT CHECK (changelog IS NULL OR length(changelog) <= 1000);
ALTER TABLE revisions ADD COLUMN published_at BIGINT;
ALTER TABLE models ADD COLUMN current_revision_id TEXT REFERENCES revisions (id);

CREATE UNIQUE INDEX revisions_model_sequence ON revisions (model_id, sequence) WHERE sequence IS NOT NULL;

-- Published and discarded revisions never gain or change files. (Deleting a whole model still cascades.)
CREATE TRIGGER revision_files_only_drafts_insert BEFORE INSERT ON revision_files
WHEN (SELECT state FROM revisions WHERE id = NEW.revision_id) <> 'DRAFT'
BEGIN
    SELECT RAISE(ABORT, 'only draft revisions can receive files');
END;

CREATE TRIGGER revision_files_never_updated BEFORE UPDATE ON revision_files
BEGIN
    SELECT RAISE(ABORT, 'revision files are never modified');
END;
