-- When a stored file was last received or reused by an upload. Cleanup leaves recently touched files alone,
-- so a file that was just uploaded cannot be removed before it is attached to a draft.
ALTER TABLE blobs ADD COLUMN touched_at BIGINT;

UPDATE blobs SET touched_at = CAST(strftime('%s', 'now') AS INTEGER) * 1000;
