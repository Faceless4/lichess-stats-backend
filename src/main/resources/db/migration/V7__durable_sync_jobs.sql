CREATE TABLE sync_jobs (
    id UUID PRIMARY KEY,
    owner_id BIGINT NOT NULL REFERENCES _user(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id),
    username VARCHAR(30) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','RUNNING','RETRY_WAIT','SUCCEEDED','FAILED','CANCELLED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 3),
    fetched_games INTEGER NOT NULL DEFAULT 0,
    imported_games INTEGER NOT NULL DEFAULT 0,
    total_stored_games BIGINT NOT NULL DEFAULT 0,
    last_error VARCHAR(255),
    next_attempt_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMP(6) WITH TIME ZONE,
    finished_at TIMESTAMP(6) WITH TIME ZONE,
    lease_token UUID,
    lease_until TIMESTAMP(6) WITH TIME ZONE,
    CHECK ((status = 'RUNNING' AND lease_token IS NOT NULL AND lease_until IS NOT NULL)
        OR (status <> 'RUNNING' AND lease_token IS NULL AND lease_until IS NULL))
);
CREATE UNIQUE INDEX idx_sync_jobs_one_active_profile ON sync_jobs(owner_id)
    WHERE status IN ('PENDING','RUNNING','RETRY_WAIT');
CREATE INDEX idx_sync_jobs_claim ON sync_jobs(next_attempt_at, created_at)
    WHERE status IN ('PENDING','RETRY_WAIT');
CREATE INDEX idx_sync_jobs_owner_history ON sync_jobs(owner_id, created_at DESC);

-- Dispatch and Lichess rate-limit coordination across application instances.
CREATE TABLE sync_dispatch (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    next_request_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO sync_dispatch(id) VALUES (1);
