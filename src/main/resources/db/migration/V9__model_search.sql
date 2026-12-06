-- Full-text index over each model's title, description, tag names and filenames. Triggers keep it current inside
-- the transaction that changes the source rows. model_search_docs maps models to stable FTS rowids because
-- SQLite may renumber implicit rowids when a database is vacuumed.
CREATE TABLE model_search_docs (
    doc_id INTEGER PRIMARY KEY,
    model_id TEXT NOT NULL UNIQUE REFERENCES models (id) ON DELETE CASCADE
);

CREATE VIRTUAL TABLE model_search USING fts5(
    title, description, tags, filenames, tokenize = 'unicode61 remove_diacritics 2'
);

-- Filenames come from every revision that is not discarded; E01 narrows this to the current revision.
CREATE VIEW model_search_source AS
SELECT m.id AS model_id,
       m.title AS title,
       coalesce(m.description, '') AS description,
       coalesce((SELECT group_concat(l.name, ' ') FROM model_labels ml
                 JOIN labels l ON l.id = ml.label_id AND l.owner_id = ml.owner_id
                 WHERE ml.model_id = m.id AND l.kind = 'TAG'), '') AS tags,
       coalesce((SELECT group_concat(rf.relative_path, ' ') FROM revision_files rf
                 JOIN revisions r ON r.id = rf.revision_id
                 WHERE rf.model_id = m.id AND r.state <> 'DISCARDED'), '') AS filenames
FROM models m;

INSERT INTO model_search_docs (model_id) SELECT id FROM models;
INSERT INTO model_search (rowid, title, description, tags, filenames)
SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id;

CREATE TRIGGER model_search_models_insert AFTER INSERT ON models
BEGIN
    INSERT OR IGNORE INTO model_search_docs (model_id) VALUES (NEW.id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = NEW.id;
END;

CREATE TRIGGER model_search_models_update AFTER UPDATE OF title, description ON models
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = NEW.id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = NEW.id;
END;

CREATE TRIGGER model_search_models_delete BEFORE DELETE ON models
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = OLD.id);
END;

CREATE TRIGGER model_search_labels_insert AFTER INSERT ON model_labels
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = NEW.model_id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = NEW.model_id;
END;

CREATE TRIGGER model_search_labels_delete AFTER DELETE ON model_labels
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = OLD.model_id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = OLD.model_id;
END;

CREATE TRIGGER model_search_label_rename AFTER UPDATE OF name ON labels
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs
        WHERE model_id IN (SELECT model_id FROM model_labels WHERE label_id = NEW.id));
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id
    WHERE s.model_id IN (SELECT model_id FROM model_labels WHERE label_id = NEW.id);
END;

CREATE TRIGGER model_search_files_insert AFTER INSERT ON revision_files
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = NEW.model_id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = NEW.model_id;
END;

CREATE TRIGGER model_search_files_delete AFTER DELETE ON revision_files
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = OLD.model_id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = OLD.model_id;
END;

CREATE TRIGGER model_search_revision_state AFTER UPDATE OF state ON revisions
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = NEW.model_id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = NEW.model_id;
END;
