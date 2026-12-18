CREATE TABLE import_items (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    batch_id UUID NOT NULL,
    item_number INTEGER NOT NULL CHECK (item_number > 0),
    payload JSONB NOT NULL,
    normalized_payload JSONB,
    effect_key TEXT NOT NULL CHECK (effect_key ~ '^[0-9a-f]{64}$'),
    simulated BOOLEAN,
    declared_status TEXT,
    status TEXT NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','INVALID','REVIEW','IMPORTED','DUPLICATE','SIMULATED','FAILED')),
    validation_errors JSONB NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(validation_errors) = 'array'),
    review_reasons JSONB NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(review_reasons) = 'array'),
    resolution JSONB,
    job_id UUID,
    application_id UUID,
    duplicate_of_item_id UUID,
    processed_at TIMESTAMPTZ,
    CONSTRAINT uk_import_items_user_id UNIQUE (user_id, id),
    CONSTRAINT uk_import_items_number UNIQUE (user_id, batch_id, item_number),
    CONSTRAINT uk_import_items_job UNIQUE (user_id, id, job_id),
    CONSTRAINT uk_import_items_application UNIQUE (user_id, id, application_id),
    CONSTRAINT uk_import_items_effect_reference UNIQUE (user_id, id, effect_key),
    CONSTRAINT fk_import_items_batch FOREIGN KEY (user_id, batch_id) REFERENCES import_batches(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_import_items_job FOREIGN KEY (user_id, job_id) REFERENCES jobs(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_import_items_application FOREIGN KEY (user_id, application_id, job_id)
        REFERENCES applications(user_id, id, job_id) ON DELETE RESTRICT,
    CONSTRAINT fk_import_items_duplicate FOREIGN KEY (user_id, duplicate_of_item_id, effect_key)
        REFERENCES import_items(user_id, id, effect_key) ON DELETE RESTRICT,
    CONSTRAINT ck_import_items_application CHECK (application_id IS NULL OR job_id IS NOT NULL),
    CONSTRAINT ck_import_items_duplicate CHECK ((status = 'DUPLICATE') = (duplicate_of_item_id IS NOT NULL)
        AND (duplicate_of_item_id IS NULL OR duplicate_of_item_id <> id)),
    CONSTRAINT ck_import_items_imported CHECK (status <> 'IMPORTED' OR (simulated IS FALSE AND job_id IS NOT NULL)),
    CONSTRAINT ck_import_items_simulated CHECK ((status <> 'SIMULATED' OR simulated IS TRUE)
        AND (simulated IS NOT TRUE OR (job_id IS NULL AND application_id IS NULL AND status <> 'IMPORTED')))
);
CREATE UNIQUE INDEX uk_import_items_applied_effect ON import_items (user_id, effect_key) WHERE status = 'IMPORTED';
CREATE INDEX ix_import_items_batch_status ON import_items (user_id, batch_id, status);
CREATE INDEX ix_import_items_effect ON import_items (user_id, effect_key);
CREATE INDEX ix_import_items_job ON import_items (user_id, job_id);
CREATE INDEX ix_import_items_application ON import_items (user_id, application_id);
CREATE INDEX ix_import_items_duplicate ON import_items (user_id, duplicate_of_item_id);

CREATE FUNCTION protect_import_item() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE parent_format TEXT; parent_valid BOOLEAN; target_status TEXT;
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.status = 'IMPORTED' THEN
            RAISE EXCEPTION 'Imported item is terminal' USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;
    IF TG_OP = 'UPDATE' THEN
        IF OLD.status = 'IMPORTED' AND NEW IS DISTINCT FROM OLD THEN
            RAISE EXCEPTION 'Imported item is terminal' USING ERRCODE = '23514';
        END IF;
        IF ROW(NEW.id, NEW.user_id, NEW.created_at, NEW.batch_id, NEW.item_number,
            NEW.payload, NEW.effect_key, NEW.simulated, NEW.declared_status)
            IS DISTINCT FROM ROW(OLD.id, OLD.user_id, OLD.created_at, OLD.batch_id, OLD.item_number,
            OLD.payload, OLD.effect_key, OLD.simulated, OLD.declared_status) THEN
            RAISE EXCEPTION 'Original item source is immutable' USING ERRCODE = '23514';
        END IF;
    END IF;
    IF NEW.status = 'IMPORTED' THEN
        SELECT contract_type, envelope_valid INTO parent_format, parent_valid
            FROM import_batches WHERE user_id = NEW.user_id AND id = NEW.batch_id FOR SHARE;
        IF parent_format = 'UNKNOWN' OR parent_valid IS NOT TRUE THEN
            RAISE EXCEPTION 'Imported item requires an identified valid envelope' USING ERRCODE = '23514';
        END IF;
    END IF;
    IF NEW.status = 'DUPLICATE' THEN
        SELECT status INTO target_status FROM import_items
            WHERE user_id = NEW.user_id AND id = NEW.duplicate_of_item_id;
        IF target_status IS DISTINCT FROM 'IMPORTED' THEN
            RAISE EXCEPTION 'Duplicate target must already be imported' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER protect_import_item BEFORE INSERT OR UPDATE OR DELETE ON import_items
    FOR EACH ROW EXECUTE FUNCTION protect_import_item();
