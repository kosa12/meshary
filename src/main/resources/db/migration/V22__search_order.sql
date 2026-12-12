-- Keep relevance tie-breakers with the FTS rowid to avoid fetching every matching model.
ALTER TABLE model_search_docs ADD COLUMN owner_id TEXT;
ALTER TABLE model_search_docs ADD COLUMN updated_at BIGINT;

UPDATE model_search_docs SET (owner_id, updated_at) =
    (SELECT owner_id, updated_at FROM models WHERE id = model_search_docs.model_id);

CREATE TRIGGER search_order_insert AFTER INSERT ON model_search_docs
BEGIN
    UPDATE model_search_docs SET (owner_id, updated_at) =
        (SELECT owner_id, updated_at FROM models WHERE id = NEW.model_id)
    WHERE doc_id = NEW.doc_id;
END;

CREATE TRIGGER search_order_update AFTER UPDATE OF owner_id, updated_at ON models
BEGIN
    UPDATE model_search_docs SET owner_id = NEW.owner_id, updated_at = NEW.updated_at WHERE model_id = NEW.id;
END;
