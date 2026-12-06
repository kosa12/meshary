-- Lets a client retry model creation safely: the same key returns the model it created before.
-- Keys are private to their owner, and models created without a key are unaffected.
ALTER TABLE models ADD COLUMN import_key TEXT CHECK (import_key IS NULL OR length(import_key) BETWEEN 1 AND 64);

CREATE UNIQUE INDEX models_owner_import_key ON models (owner_id, import_key) WHERE import_key IS NOT NULL;
