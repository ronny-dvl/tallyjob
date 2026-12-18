CREATE TABLE resume_versions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    resume_id UUID NOT NULL,
    version_number INTEGER NOT NULL CHECK (version_number > 0),
    content_hash TEXT CHECK (content_hash ~ '^[0-9A-Fa-f]{64}$'),
    storage_key TEXT,
    description TEXT,
    CONSTRAINT uk_resume_versions_user_id UNIQUE (user_id, id),
    CONSTRAINT uk_resume_versions_number UNIQUE (user_id, resume_id, version_number),
    CONSTRAINT uk_resume_versions_parent UNIQUE (user_id, id, resume_id),
    CONSTRAINT fk_resume_versions_resume FOREIGN KEY (user_id, resume_id)
        REFERENCES resumes(user_id, id) ON DELETE RESTRICT
);
CREATE INDEX ix_resume_versions_content ON resume_versions (user_id, resume_id, content_hash);
