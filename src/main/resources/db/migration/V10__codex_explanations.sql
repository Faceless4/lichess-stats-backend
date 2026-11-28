CREATE TABLE coach_explanations (
    id UUID PRIMARY KEY,
    owner_id BIGINT NOT NULL REFERENCES _user(id) ON DELETE CASCADE,
    attempt_id UUID NOT NULL REFERENCES training_attempts(id) ON DELETE CASCADE,
    cache_key VARCHAR(64) NOT NULL,
    facts_json TEXT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 3),
    result_json TEXT,
    model VARCHAR(128),
    input_tokens BIGINT,
    output_tokens BIGINT,
    last_error VARCHAR(255),
    token UUID,
    lease_until TIMESTAMP(6) WITH TIME ZONE,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP(6) WITH TIME ZONE,
    UNIQUE(owner_id, attempt_id),
    CHECK ((status = 'RUNNING' AND token IS NOT NULL AND lease_until IS NOT NULL)
        OR (status <> 'RUNNING' AND token IS NULL AND lease_until IS NULL)),
    CHECK ((status = 'SUCCEEDED') = (result_json IS NOT NULL))
);
CREATE INDEX idx_coach_cache ON coach_explanations(owner_id, cache_key) WHERE status = 'SUCCEEDED';
CREATE TABLE coach_dispatch (id INTEGER PRIMARY KEY CHECK (id = 1));
INSERT INTO coach_dispatch(id) VALUES (1);
CREATE TABLE coach_daily_usage (day DATE PRIMARY KEY, launches INTEGER NOT NULL CHECK (launches >= 0));
