CREATE TABLE job_analyses (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    job_id UUID NOT NULL,
    import_item_id UUID NOT NULL,
    ai_provider TEXT NOT NULL CHECK (ai_provider IN ('OPENAI','GOOGLE','ANTHROPIC','MUSE','OTHER','UNKNOWN')),
    ai_model TEXT,
    analyzed_at_raw TEXT,
    analyzed_at TIMESTAMPTZ,
    recommended_resume_external_ref TEXT CHECK (recommended_resume_external_ref IS NULL OR
        (btrim(recommended_resume_external_ref) <> '' AND octet_length(convert_to(recommended_resume_external_ref, 'UTF8')) <= 128)),
    recommended_resume_id UUID,
    recommended_resume_version_id UUID,
    recommended_score SMALLINT CHECK (recommended_score BETWEEN 0 AND 100),
    recommend_application BOOLEAN,
    application_priority TEXT CHECK (application_priority IN ('VERY_HIGH','HIGH','MEDIUM','LOW','VERY_LOW')),
    details JSONB NOT NULL CHECK (jsonb_typeof(details) = 'object'),
    CONSTRAINT uk_job_analyses_user_id UNIQUE (user_id, id),
    CONSTRAINT uk_job_analyses_item UNIQUE (user_id, import_item_id),
    CONSTRAINT fk_job_analyses_job FOREIGN KEY (user_id, job_id) REFERENCES jobs(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_job_analyses_item FOREIGN KEY (user_id, import_item_id, job_id)
        REFERENCES import_items(user_id, id, job_id) ON DELETE RESTRICT,
    CONSTRAINT fk_job_analyses_resume FOREIGN KEY (user_id, recommended_resume_id) REFERENCES resumes(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_job_analyses_version FOREIGN KEY (user_id, recommended_resume_version_id)
        REFERENCES resume_versions(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_job_analyses_version_resume FOREIGN KEY (user_id, recommended_resume_version_id, recommended_resume_id)
        REFERENCES resume_versions(user_id, id, resume_id) ON DELETE RESTRICT,
    CONSTRAINT ck_job_analyses_version CHECK (recommended_resume_version_id IS NULL OR recommended_resume_id IS NOT NULL)
);
CREATE INDEX ix_job_analyses_job ON job_analyses (user_id, job_id, created_at, id);
CREATE INDEX ix_job_analyses_priority ON job_analyses (user_id, application_priority, recommended_score);
CREATE INDEX ix_job_analyses_resume ON job_analyses (user_id, recommended_resume_id);
CREATE INDEX ix_job_analyses_version ON job_analyses (user_id, recommended_resume_version_id);
CREATE INDEX ix_job_analyses_details ON job_analyses USING GIN (details jsonb_path_ops);

CREATE FUNCTION reject_snapshot_change() RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Snapshot rows are append-only' USING ERRCODE = '23514';
END;
$$;
CREATE TRIGGER immutable_job_analyses BEFORE UPDATE OR DELETE ON job_analyses
    FOR EACH ROW EXECUTE FUNCTION reject_snapshot_change();
