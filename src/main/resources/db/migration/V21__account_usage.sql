ALTER TABLE accounts ADD COLUMN used_bytes BIGINT NOT NULL DEFAULT 0 CHECK (used_bytes >= 0);
ALTER TABLE accounts ADD COLUMN logical_bytes BIGINT NOT NULL DEFAULT 0 CHECK (logical_bytes >= 0);

UPDATE accounts SET
    used_bytes = (SELECT coalesce(sum(b.size_bytes), 0) FROM blobs b
                  WHERE b.owner_id = accounts.id AND EXISTS (
                      SELECT 1 FROM revision_files f WHERE f.owner_id = b.owner_id AND f.blob_id = b.id)),
    logical_bytes = (SELECT coalesce(sum(b.size_bytes), 0) FROM revision_files f
                     JOIN blobs b ON b.owner_id = f.owner_id AND b.id = f.blob_id WHERE f.owner_id = accounts.id);

-- Files are immutable. Count every logical file, but charge quota only on the first reference.
CREATE TRIGGER account_usage_insert AFTER INSERT ON revision_files
BEGIN
    UPDATE accounts SET
        logical_bytes = logical_bytes + (SELECT size_bytes FROM blobs WHERE id = NEW.blob_id),
        used_bytes = used_bytes + CASE WHEN EXISTS (
            SELECT 1 FROM revision_files WHERE owner_id = NEW.owner_id AND blob_id = NEW.blob_id LIMIT 1 OFFSET 1
        ) THEN 0 ELSE (SELECT size_bytes FROM blobs WHERE id = NEW.blob_id) END
    WHERE id = NEW.owner_id;
END;

CREATE TRIGGER account_usage_delete AFTER DELETE ON revision_files
BEGIN
    UPDATE accounts SET
        logical_bytes = logical_bytes - (SELECT size_bytes FROM blobs WHERE id = OLD.blob_id),
        used_bytes = used_bytes - CASE WHEN EXISTS (
            SELECT 1 FROM revision_files WHERE owner_id = OLD.owner_id AND blob_id = OLD.blob_id
        ) THEN 0 ELSE (SELECT size_bytes FROM blobs WHERE id = OLD.blob_id) END
    WHERE id = OLD.owner_id;
END;

-- The admin overview sums all ready originals, including unreferenced blobs awaiting cleanup.
DROP INDEX blobs_state;
CREATE INDEX blobs_state ON blobs (state, size_bytes);
