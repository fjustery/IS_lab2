ALTER TABLE import_operation
    ADD COLUMN staging_key VARCHAR(512),
    ADD COLUMN created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

ALTER TABLE import_operation
    DROP CONSTRAINT chk_import_status,
    DROP CONSTRAINT chk_import_added_count;

ALTER TABLE import_operation
    ADD CONSTRAINT chk_import_status CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED')),
    ADD CONSTRAINT chk_import_added_count CHECK (
        (status IN ('PENDING', 'SUCCESS') AND added_count IS NOT NULL AND added_count >= 0)
        OR
        (status = 'FAILED' AND added_count IS NULL)
    );

CREATE TABLE s3_cleanup_task (
    id BIGSERIAL PRIMARY KEY,
    object_key VARCHAR(512) NOT NULL UNIQUE,
    attempts INT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
