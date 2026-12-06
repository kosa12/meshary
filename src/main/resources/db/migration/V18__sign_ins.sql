-- Long-lived sign-ins: the browser keeps a random token, only its SHA-256 is stored here. A token stops working when
-- it expires, when the account is deleted, or when the account's auth_generation moves on (disable, password change).
CREATE TABLE sign_ins (
    token_hash TEXT NOT NULL PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES accounts (id) ON DELETE CASCADE,
    auth_generation INTEGER NOT NULL,
    expires_at BIGINT NOT NULL
);

CREATE INDEX sign_ins_account ON sign_ins (account_id);
CREATE INDEX sign_ins_expiry ON sign_ins (expires_at);
