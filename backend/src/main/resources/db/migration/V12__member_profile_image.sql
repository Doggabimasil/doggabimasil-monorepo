ALTER TABLE users ADD COLUMN profile_image BLOB
    CHECK (profile_image IS NULL OR length(profile_image) BETWEEN 1 AND 262144);
