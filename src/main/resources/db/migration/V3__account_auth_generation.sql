ALTER TABLE accounts ADD COLUMN auth_generation INTEGER NOT NULL DEFAULT 0 CHECK (auth_generation >= 0);
