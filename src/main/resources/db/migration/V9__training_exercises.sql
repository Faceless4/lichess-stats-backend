CREATE TABLE stockfish_slots (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    holder UUID,
    lease_until TIMESTAMP(6) WITH TIME ZONE,
    CHECK ((holder IS NULL) = (lease_until IS NULL))
);
INSERT INTO stockfish_slots(id) VALUES (1);

CREATE TABLE training_exercises (
    id UUID PRIMARY KEY,
    owner_id BIGINT NOT NULL REFERENCES _user(id) ON DELETE CASCADE,
    analysis_job_id UUID NOT NULL,
    ply INTEGER NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (analysis_job_id, ply) REFERENCES analysis_moves(job_id, ply),
    UNIQUE (owner_id, analysis_job_id, ply)
);

CREATE TABLE training_attempts (
    id UUID PRIMARY KEY,
    exercise_id UUID NOT NULL REFERENCES training_exercises(id) ON DELETE CASCADE,
    owner_id BIGINT NOT NULL REFERENCES _user(id) ON DELETE CASCADE,
    move_uci VARCHAR(5) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('CHECKING','SUCCEEDED','FAILED')),
    verdict VARCHAR(16) CHECK (verdict IN ('ACCEPTED','TRY_AGAIN','UNCERTAIN')),
    result_json TEXT,
    last_error VARCHAR(255),
    token UUID,
    lease_until TIMESTAMP(6) WITH TIME ZONE,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at TIMESTAMP(6) WITH TIME ZONE,
    CHECK ((status = 'CHECKING' AND token IS NOT NULL AND lease_until IS NOT NULL)
        OR (status <> 'CHECKING' AND token IS NULL AND lease_until IS NULL)),
    CHECK ((status = 'SUCCEEDED') = (verdict IS NOT NULL AND result_json IS NOT NULL))
);
CREATE UNIQUE INDEX idx_training_one_check ON training_attempts(owner_id) WHERE status = 'CHECKING';
CREATE INDEX idx_training_progress ON training_attempts(exercise_id, created_at DESC);
