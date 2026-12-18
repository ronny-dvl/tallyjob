CREATE TABLE jobs (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    lock_version BIGINT NOT NULL DEFAULT 0,
    company TEXT,
    title TEXT,
    location TEXT,
    source_platform TEXT NOT NULL DEFAULT 'UNKNOWN',
    external_id TEXT,
    job_url TEXT,
    canonical_url TEXT,
    work_model TEXT NOT NULL DEFAULT 'UNKNOWN',
    seniority TEXT NOT NULL DEFAULT 'UNKNOWN',
    employment_type TEXT,
    work_schedule TEXT,
    posted_on DATE,
    posted_at_relative TEXT,
    description TEXT,
    salary JSONB,
    responsibilities JSONB NOT NULL DEFAULT '[]',
    required_qualifications JSONB NOT NULL DEFAULT '[]',
    preferred_qualifications JSONB NOT NULL DEFAULT '[]',
    benefits JSONB NOT NULL DEFAULT '[]',
    disposition TEXT,
    field_sources JSONB NOT NULL DEFAULT '{}',
    CONSTRAINT uk_jobs_user_id UNIQUE (user_id, id),
    CONSTRAINT ck_jobs_source CHECK (source_platform IN
        ('LINKEDIN','INDEED','CATHO','GUPY','GLASSDOOR','VAGAS_COM','COMPANY_WEBSITE','REFERRAL','OTHER','UNKNOWN')),
    CONSTRAINT ck_jobs_work_model CHECK (work_model IN ('REMOTE','HYBRID','ON_SITE','UNKNOWN')),
    CONSTRAINT ck_jobs_seniority CHECK (seniority IN ('INTERNSHIP','TRAINEE','JUNIOR','MID_LEVEL','SENIOR','UNKNOWN')),
    CONSTRAINT ck_jobs_disposition CHECK (disposition IN ('SAVED','SKIPPED')),
    CONSTRAINT ck_jobs_external_id CHECK (external_id IS NULL OR
        (btrim(external_id) <> '' AND octet_length(convert_to(external_id, 'UTF8')) <= 255)),
    CONSTRAINT ck_jobs_canonical_url CHECK (canonical_url IS NULL OR
        (btrim(canonical_url) <> '' AND octet_length(convert_to(canonical_url, 'UTF8')) <= 2048)),
    CONSTRAINT ck_jobs_json CHECK (
        jsonb_typeof(responsibilities) = 'array' AND jsonb_typeof(required_qualifications) = 'array'
        AND jsonb_typeof(preferred_qualifications) = 'array' AND jsonb_typeof(benefits) = 'array'
        AND jsonb_typeof(field_sources) = 'object')
);

CREATE UNIQUE INDEX uk_jobs_external_identity ON jobs (user_id, source_platform, external_id)
    WHERE source_platform <> 'UNKNOWN' AND external_id IS NOT NULL;
CREATE UNIQUE INDEX uk_jobs_canonical_identity ON jobs (user_id, source_platform, canonical_url)
    WHERE source_platform <> 'UNKNOWN' AND canonical_url IS NOT NULL;
CREATE INDEX ix_jobs_user_created ON jobs (user_id, created_at, id);
CREATE INDEX ix_jobs_user_work_seniority ON jobs (user_id, work_model, seniority);
