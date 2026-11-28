CREATE TABLE analysis_jobs (
    id UUID PRIMARY KEY,
    owner_id BIGINT NOT NULL REFERENCES _user(id) ON DELETE CASCADE,
    game_id BIGINT NOT NULL REFERENCES games(id),
    source_id BIGINT NOT NULL REFERENCES game_sources(id),
    player_color VARCHAR(8) NOT NULL CHECK (player_color IN ('WHITE','BLACK')),
    binary_hash VARCHAR(64) NOT NULL,
    settings_hash VARCHAR(64) NOT NULL,
    rule_version VARCHAR(32) NOT NULL,
    engine_name VARCHAR(255),
    move_time_ms INTEGER NOT NULL CHECK (move_time_ms BETWEEN 50 AND 5000),
    threads INTEGER NOT NULL CHECK (threads BETWEEN 1 AND 4),
    hash_mb INTEGER NOT NULL CHECK (hash_mb BETWEEN 16 AND 512),
    timeout_seconds INTEGER NOT NULL CHECK (timeout_seconds BETWEEN 30 AND 3600),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','RUNNING','SUCCEEDED','FAILED','CANCELLED')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 3),
    total_moves INTEGER NOT NULL CHECK (total_moves BETWEEN 1 AND 1024),
    processed_moves INTEGER NOT NULL DEFAULT 0 CHECK (processed_moves BETWEEN 0 AND total_moves),
    weak_moves INTEGER NOT NULL DEFAULT 0 CHECK (weak_moves BETWEEN 0 AND processed_moves),
    last_error VARCHAR(255),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    started_at TIMESTAMP(6) WITH TIME ZONE,
    finished_at TIMESTAMP(6) WITH TIME ZONE,
    lease_token UUID,
    lease_until TIMESTAMP(6) WITH TIME ZONE,
    attempt_deadline TIMESTAMP(6) WITH TIME ZONE,
    CHECK ((status = 'RUNNING' AND lease_token IS NOT NULL AND lease_until IS NOT NULL AND attempt_deadline IS NOT NULL)
        OR (status <> 'RUNNING' AND lease_token IS NULL AND lease_until IS NULL AND attempt_deadline IS NULL))
);
CREATE UNIQUE INDEX idx_analysis_one_active_game ON analysis_jobs(owner_id, game_id) WHERE status IN ('PENDING','RUNNING');
CREATE INDEX idx_analysis_pending ON analysis_jobs(created_at, id) WHERE status = 'PENDING';
CREATE INDEX idx_analysis_owner_history ON analysis_jobs(owner_id, created_at DESC);
CREATE INDEX idx_analysis_cache ON analysis_jobs(owner_id, game_id, source_id, settings_hash) WHERE status = 'SUCCEEDED';

CREATE TABLE analysis_dispatch (id INTEGER PRIMARY KEY CHECK (id = 1));
INSERT INTO analysis_dispatch(id) VALUES (1);

CREATE TABLE analysis_moves (
    job_id UUID NOT NULL REFERENCES analysis_jobs(id) ON DELETE CASCADE,
    ply INTEGER NOT NULL CHECK (ply BETWEEN 1 AND 2048),
    fen VARCHAR(255) NOT NULL,
    played_move VARCHAR(5) NOT NULL,
    best_move VARCHAR(5) NOT NULL,
    best_score_type VARCHAR(8) NOT NULL CHECK (best_score_type IN ('CP','MATE')),
    best_score INTEGER NOT NULL,
    played_score_type VARCHAR(8) NOT NULL CHECK (played_score_type IN ('CP','MATE')),
    played_score INTEGER NOT NULL,
    best_depth INTEGER NOT NULL,
    played_depth INTEGER NOT NULL,
    best_pv TEXT NOT NULL,
    played_pv TEXT NOT NULL,
    loss_cp INTEGER CHECK (loss_cp >= 0),
    quality VARCHAR(16) NOT NULL CHECK (quality IN ('BEST','GOOD','INACCURACY','MISTAKE','BLUNDER','MISSED_MATE','ALLOWS_MATE','UNASSESSED')),
    PRIMARY KEY (job_id, ply),
    CHECK ((best_score_type = 'CP' AND played_score_type = 'CP') = (loss_cp IS NOT NULL))
);
