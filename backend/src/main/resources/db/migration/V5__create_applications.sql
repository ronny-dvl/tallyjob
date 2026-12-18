CREATE TABLE applications (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    job_id UUID NOT NULL,
    status TEXT NOT NULL DEFAULT 'APPLIED',
    application_platform TEXT NOT NULL DEFAULT 'UNKNOWN',
    external_application_id TEXT,
    application_url TEXT,
    assisted_ai_provider TEXT NOT NULL DEFAULT 'UNKNOWN',
    application_actor TEXT,
    used_resume_external_ref TEXT,
    used_resume_id UUID,
    used_resume_version_id UUID,
    applied_on DATE,
    confirmed_by_user BOOLEAN NOT NULL,
    simulated BOOLEAN NOT NULL,
    confirmation_evidence TEXT,
    salary_expectation BIGINT CHECK (salary_expectation >= 0),
    currency TEXT,
    field_sources JSONB NOT NULL DEFAULT '{}',
    CONSTRAINT uk_applications_user_id UNIQUE (user_id, id),
    CONSTRAINT uk_applications_user_job UNIQUE (user_id, job_id),
    CONSTRAINT uk_applications_job_reference UNIQUE (user_id, id, job_id),
    CONSTRAINT fk_applications_job FOREIGN KEY (user_id, job_id)
        REFERENCES jobs(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_applications_resume FOREIGN KEY (user_id, used_resume_id)
        REFERENCES resumes(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_applications_version FOREIGN KEY (user_id, used_resume_version_id)
        REFERENCES resume_versions(user_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_applications_version_resume FOREIGN KEY (user_id, used_resume_version_id, used_resume_id)
        REFERENCES resume_versions(user_id, id, resume_id) ON DELETE RESTRICT,
    CONSTRAINT ck_applications_version_parent CHECK (used_resume_version_id IS NULL OR used_resume_id IS NOT NULL),
    CONSTRAINT ck_applications_status CHECK (status IN
        ('APPLIED','SCREENING','ASSESSMENT','INTERVIEW','OFFER','HIRED','REJECTED','WITHDRAWN')),
    CONSTRAINT ck_applications_platform CHECK (application_platform IN
        ('LINKEDIN','INDEED','CATHO','GUPY','GLASSDOOR','VAGAS_COM','COMPANY_WEBSITE','REFERRAL','OTHER','UNKNOWN')),
    CONSTRAINT ck_applications_ai CHECK (assisted_ai_provider IN ('OPENAI','GOOGLE','ANTHROPIC','MUSE','OTHER','UNKNOWN')),
    CONSTRAINT ck_applications_actor CHECK (application_actor IN ('USER','MUSE')),
    CONSTRAINT ck_applications_confirmed CHECK (confirmed_by_user = TRUE),
    CONSTRAINT ck_applications_real CHECK (simulated = FALSE),
    CONSTRAINT ck_applications_resume_ref CHECK (used_resume_external_ref IS NULL OR
        (btrim(used_resume_external_ref) <> '' AND octet_length(convert_to(used_resume_external_ref, 'UTF8')) <= 128)),
    CONSTRAINT ck_applications_field_sources CHECK (jsonb_typeof(field_sources) = 'object')
);
CREATE INDEX ix_applications_status ON applications (user_id, status, applied_on);
CREATE INDEX ix_applications_platform ON applications (user_id, application_platform, applied_on);
CREATE INDEX ix_applications_resume ON applications (user_id, used_resume_id, applied_on);
CREATE INDEX ix_applications_version ON applications (user_id, used_resume_version_id);
