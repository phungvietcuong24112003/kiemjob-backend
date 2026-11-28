-- =====================================================================
-- Migration V14: Create calls table for 1-1 video calling
-- =====================================================================

CREATE TABLE IF NOT EXISTS calls (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    conversation_id BIGINT NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
    caller_id       BIGINT NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    receiver_id     BIGINT NOT NULL REFERENCES account(id) ON DELETE CASCADE,
    room_name       VARCHAR(100) NOT NULL UNIQUE,
    status          VARCHAR(20) NOT NULL DEFAULT 'RINGING',
    created_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ended_at        TIMESTAMP,
    CONSTRAINT ck_calls_status CHECK (status IN ('RINGING', 'ACCEPTED', 'REJECTED', 'CANCELLED', 'MISSED', 'ENDED'))
);

CREATE INDEX IF NOT EXISTS idx_calls_conversation_id ON calls (conversation_id);
CREATE INDEX IF NOT EXISTS idx_calls_caller_id ON calls (caller_id);
CREATE INDEX IF NOT EXISTS idx_calls_receiver_id ON calls (receiver_id);
CREATE INDEX IF NOT EXISTS idx_calls_status ON calls (status);
