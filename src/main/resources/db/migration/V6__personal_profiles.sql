CREATE TABLE user_profiles (
    user_id BIGINT PRIMARY KEY REFERENCES _user(id) ON DELETE CASCADE,
    player_id BIGINT NOT NULL REFERENCES players(id),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_user_profiles_player ON user_profiles(player_id);

CREATE TABLE registration_gate (id INTEGER PRIMARY KEY CHECK (id = 1));
INSERT INTO registration_gate(id) VALUES (1);
