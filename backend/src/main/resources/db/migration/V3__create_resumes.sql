CREATE TABLE resumes (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    external_ref TEXT,
    label TEXT NOT NULL,
    resume_type TEXT,
    archived_at TIMESTAMPTZ,
    CONSTRAINT uk_resumes_user_id UNIQUE (user_id, id),
    CONSTRAINT ck_resumes_type CHECK (resume_type IN ('JAVA_BACKEND','ARTIFICIAL_INTELLIGENCE','OTHER')),
    CONSTRAINT ck_resumes_external_ref CHECK (external_ref IS NULL OR
        (btrim(external_ref) <> '' AND octet_length(convert_to(external_ref, 'UTF8')) <= 128))
);
CREATE UNIQUE INDEX uk_resumes_external_ref ON resumes (user_id, external_ref) WHERE external_ref IS NOT NULL;
