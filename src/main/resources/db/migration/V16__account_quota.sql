-- Storage quota per account in bytes; NULL means no limit.
ALTER TABLE accounts ADD COLUMN quota_bytes BIGINT CHECK (quota_bytes IS NULL OR quota_bytes >= 0);
