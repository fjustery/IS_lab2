ALTER TABLE import_operation
    ADD COLUMN file_name VARCHAR(255),
    ADD COLUMN file_key VARCHAR(512);
