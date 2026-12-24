-- ==============================================================================
-- Migration: V3__Voice_Rooms_Stage_SoftDelete_Reports.sql
-- Description: Add waiting/on-stage orthogonal states, room soft deletion,
--              capacity limit 20, ENDING lifecycle, and voice_room_reports.
-- ==============================================================================

-- 1. voice_rooms: soft-delete metadata, ENDING status, and capacity 2..20
ALTER TABLE voice_rooms
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS deleted_by VARCHAR(255) REFERENCES users(id);

ALTER TABLE voice_rooms
    ALTER COLUMN capacity SET DEFAULT 20;

ALTER TABLE voice_rooms
    DROP CONSTRAINT IF EXISTS chk_voice_rooms_capacity,
    ADD CONSTRAINT chk_voice_rooms_capacity CHECK (capacity BETWEEN 2 AND 20);

ALTER TABLE voice_rooms
    DROP CONSTRAINT IF EXISTS chk_voice_rooms_status,
    ADD CONSTRAINT chk_voice_rooms_status CHECK (
        status IN ('CREATING', 'ACTIVE', 'ENDING', 'ENDED', 'FAILED')
    );

CREATE INDEX IF NOT EXISTS idx_voice_rooms_active_public_discovery
    ON voice_rooms(is_deleted, visibility, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_voice_rooms_creator_active
    ON voice_rooms(created_by, is_deleted, created_at DESC);


-- 2. voice_room_participants: orthogonal stage, transport, mute, and hand states
ALTER TABLE voice_room_participants
    ADD COLUMN IF NOT EXISTS stage_status VARCHAR(16) NOT NULL DEFAULT 'WAITING',
    ADD COLUMN IF NOT EXISTS transport_status VARCHAR(16) NOT NULL DEFAULT 'CONNECTING',
    ADD COLUMN IF NOT EXISTS is_muted BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS hand_raised BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS hand_raised_at TIMESTAMPTZ;

ALTER TABLE voice_room_participants
    DROP CONSTRAINT IF EXISTS chk_voice_participants_stage_status,
    ADD CONSTRAINT chk_voice_participants_stage_status CHECK (
        stage_status IN ('WAITING', 'ON_STAGE')
    );

ALTER TABLE voice_room_participants
    DROP CONSTRAINT IF EXISTS chk_voice_participants_transport_status,
    ADD CONSTRAINT chk_voice_participants_transport_status CHECK (
        transport_status IN ('CONNECTING', 'CONNECTED', 'RECONNECTING', 'DISCONNECTED')
    );

CREATE INDEX IF NOT EXISTS idx_voice_participants_joined_rooms
    ON voice_room_participants(user_id, status, room_id);

UPDATE voice_room_participants
SET stage_status = 'ON_STAGE'
WHERE role = 'HOST' AND stage_status <> 'ON_STAGE';


-- 3. voice_room_reports: backend-backed participant reporting (reporter kept private)
CREATE TABLE IF NOT EXISTS voice_room_reports (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL REFERENCES voice_rooms(id),
    reporter_id VARCHAR(255) NOT NULL REFERENCES users(id),
    reported_user_id VARCHAR(255) NOT NULL REFERENCES users(id),
    category VARCHAR(64) NOT NULL,
    description TEXT,
    status VARCHAR(32) NOT NULL DEFAULT 'OPEN',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_voice_room_reports_status CHECK (
        status IN ('OPEN', 'UNDER_REVIEW', 'RESOLVED', 'DISMISSED')
    )
);

CREATE INDEX IF NOT EXISTS idx_voice_room_reports_status_created
    ON voice_room_reports(status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_voice_room_reports_reported_user
    ON voice_room_reports(reported_user_id, created_at DESC);
