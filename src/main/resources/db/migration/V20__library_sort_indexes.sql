CREATE INDEX models_owner_created ON models (owner_id, created_at DESC, id);
CREATE INDEX models_owner_title ON models (owner_id, title COLLATE NOCASE, id);
