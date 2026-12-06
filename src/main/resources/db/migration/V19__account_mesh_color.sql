-- The colour an account's 3D previews start with: six lower-case hex digits (the API adds the leading hash sign).
-- The default is the app's white. The hex format is validated by the service.
ALTER TABLE accounts ADD COLUMN mesh_color TEXT NOT NULL DEFAULT 'fbfcfb' CHECK (length(mesh_color) = 6);
