-- Search follows the model's current revision (or its draft while nothing is published); older revisions are not indexed.
DROP VIEW model_search_source;
CREATE VIEW model_search_source AS
SELECT m.id AS model_id,
       m.title AS title,
       coalesce(m.description, '') AS description,
       coalesce((SELECT group_concat(l.name, ' ') FROM model_labels ml
                 JOIN labels l ON l.id = ml.label_id AND l.owner_id = ml.owner_id
                 WHERE ml.model_id = m.id AND l.kind = 'TAG'), '') AS tags,
       coalesce((SELECT group_concat(rf.relative_path, ' ') FROM revision_files rf
                 WHERE rf.revision_id = coalesce(m.current_revision_id,
                       (SELECT r.id FROM revisions r WHERE r.model_id = m.id AND r.state = 'DRAFT'))), '') AS filenames
FROM models m;

CREATE TRIGGER model_search_current_revision AFTER UPDATE OF current_revision_id ON models
BEGIN
    DELETE FROM model_search WHERE rowid IN (SELECT doc_id FROM model_search_docs WHERE model_id = NEW.id);
    INSERT INTO model_search (rowid, title, description, tags, filenames)
    SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
    FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id WHERE s.model_id = NEW.id;
END;

DELETE FROM model_search;
INSERT INTO model_search (rowid, title, description, tags, filenames)
SELECT d.doc_id, s.title, s.description, s.tags, s.filenames
FROM model_search_source s JOIN model_search_docs d ON d.model_id = s.model_id;
