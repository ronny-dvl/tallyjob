CREATE TABLE application_history (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    application_id UUID NOT NULL,
    event_type TEXT NOT NULL CHECK (event_type IN ('CREATED','STATUS_CHANGED','DATA_UPDATED','CORRECTED')),
    from_status TEXT CHECK (from_status IN ('APPLIED','SCREENING','ASSESSMENT','INTERVIEW','OFFER','HIRED','REJECTED','WITHDRAWN')),
    to_status TEXT NOT NULL CHECK (to_status IN ('APPLIED','SCREENING','ASSESSMENT','INTERVIEW','OFFER','HIRED','REJECTED','WITHDRAWN')),
    effective_on DATE,
    recorded_by TEXT NOT NULL CHECK (recorded_by IN ('USER','IMPORT')),
    import_item_id UUID,
    changes JSONB NOT NULL CHECK (jsonb_typeof(changes) = 'object'),
    CONSTRAINT uk_application_history_user_id UNIQUE (user_id, id),
    CONSTRAINT fk_application_history_application FOREIGN KEY (user_id, application_id)
        REFERENCES applications(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_application_history_item FOREIGN KEY (user_id, import_item_id, application_id)
        REFERENCES import_items(user_id, id, application_id) ON DELETE RESTRICT,
    CONSTRAINT ck_application_history_initial CHECK ((event_type = 'CREATED') = (from_status IS NULL)),
    CONSTRAINT ck_application_history_source CHECK (recorded_by <> 'IMPORT' OR import_item_id IS NOT NULL)
);
CREATE INDEX ix_application_history_timeline ON application_history (user_id, application_id, created_at, id);
CREATE INDEX ix_application_history_item ON application_history (user_id, import_item_id);
CREATE UNIQUE INDEX uk_application_history_effect ON application_history (user_id, application_id, import_item_id)
    WHERE import_item_id IS NOT NULL;
CREATE TRIGGER immutable_application_history BEFORE UPDATE OR DELETE ON application_history
    FOR EACH ROW EXECUTE FUNCTION reject_snapshot_change();
