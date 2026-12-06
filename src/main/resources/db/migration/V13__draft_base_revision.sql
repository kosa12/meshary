-- A draft started from a published revision remembers which one it was copied from.
ALTER TABLE revisions ADD COLUMN base_revision_id TEXT REFERENCES revisions (id);
