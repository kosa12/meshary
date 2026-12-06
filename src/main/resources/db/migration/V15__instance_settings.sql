-- Administrator-editable instance settings. A missing row means "use the deployment default".
CREATE TABLE instance_settings (
    setting_key TEXT NOT NULL PRIMARY KEY CHECK (length(setting_key) BETWEEN 1 AND 64),
    setting_value TEXT NOT NULL CHECK (length(setting_value) <= 1024)
);
