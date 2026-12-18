CREATE TABLE import_batches (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    contract_type TEXT NOT NULL CHECK (contract_type IN ('CHATGPT_INDIVIDUAL','MUSE_OPERATIONAL','LEGACY','UNKNOWN')),
    schema_version TEXT,
    external_batch_id TEXT,
    file_sha256 TEXT NOT NULL CHECK (file_sha256 ~ '^[0-9a-f]{64}$'),
    source_filename TEXT,
    exported_at TIMESTAMPTZ,
    envelope JSONB,
    raw_storage_key TEXT,
    envelope_valid BOOLEAN,
    status TEXT NOT NULL DEFAULT 'RECEIVED' CHECK (status IN ('RECEIVED','INVALID','REVIEW','PROCESSING','COMPLETED','PARTIAL')),
    validation_errors JSONB NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(validation_errors) = 'array'),
    processed_at TIMESTAMPTZ,
    CONSTRAINT uk_import_batches_user_id UNIQUE (user_id, id),
    CONSTRAINT uk_import_batches_file UNIQUE (user_id, file_sha256),
    CONSTRAINT ck_import_batches_processing CHECK (status NOT IN ('PROCESSING','COMPLETED','PARTIAL')
        OR (contract_type <> 'UNKNOWN' AND envelope_valid IS TRUE))
);
CREATE INDEX ix_import_batches_external ON import_batches (user_id, contract_type, external_batch_id);
CREATE INDEX ix_import_batches_status ON import_batches (user_id, status, created_at);

CREATE FUNCTION protect_import_batch_source() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    IF ROW(NEW.id, NEW.user_id, NEW.created_at, NEW.file_sha256, NEW.external_batch_id,
        NEW.source_filename, NEW.exported_at, NEW.envelope, NEW.raw_storage_key)
        IS DISTINCT FROM ROW(OLD.id, OLD.user_id, OLD.created_at, OLD.file_sha256, OLD.external_batch_id,
        OLD.source_filename, OLD.exported_at, OLD.envelope, OLD.raw_storage_key) THEN
        RAISE EXCEPTION 'Original batch source is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER protect_import_batch_source BEFORE UPDATE ON import_batches
    FOR EACH ROW EXECUTE FUNCTION protect_import_batch_source();
