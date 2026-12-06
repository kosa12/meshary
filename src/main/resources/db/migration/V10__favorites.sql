-- Favorites belong to the owner, not to a revision, so publishing or cloning later never touches them.
CREATE TABLE model_favorites (
    model_id TEXT NOT NULL PRIMARY KEY,
    owner_id TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    FOREIGN KEY (owner_id, model_id) REFERENCES models (owner_id, id) ON DELETE CASCADE
);

CREATE INDEX model_favorites_owner ON model_favorites (owner_id);
