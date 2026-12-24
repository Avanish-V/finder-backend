-- ==============================================================================
-- Migration: V2__Voice_Rooms_Schema.sql
-- Description: V1 group voice rooms schema (control-plane state & webhook idempotency)
-- ==============================================================================

CREATE TABLE voice_rooms (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    title VARCHAR(120) NOT NULL,
    description TEXT,
    created_by VARCHAR(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    livekit_room_name VARCHAR(128) NOT NULL,
    visibility VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'CREATING',
    capacity INTEGER NOT NULL DEFAULT 10,
    host_disconnected_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ended_at TIMESTAMPTZ,
    CONSTRAINT uk_voice_rooms_livekit_room_name UNIQUE (livekit_room_name),
    CONSTRAINT chk_voice_rooms_visibility CHECK (visibility IN ('PUBLIC', 'PRIVATE')),
    CONSTRAINT chk_voice_rooms_status CHECK (status IN ('CREATING', 'ACTIVE', 'ENDED', 'FAILED')),
    CONSTRAINT chk_voice_rooms_capacity CHECK (capacity BETWEEN 2 AND 10)
);

CREATE INDEX idx_voice_rooms_discovery
    ON voice_rooms(visibility, status, created_at DESC);

CREATE INDEX idx_voice_rooms_created_by
    ON voice_rooms(created_by, status);

CREATE INDEX idx_voice_rooms_host_disconnect
    ON voice_rooms(status, host_disconnected_at)
    WHERE status = 'ACTIVE' AND host_disconnected_at IS NOT NULL;


CREATE TABLE voice_room_participants (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL REFERENCES voice_rooms(id) ON DELETE CASCADE,
    user_id VARCHAR(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    livekit_identity VARCHAR(255) NOT NULL,
    joined_at TIMESTAMPTZ,
    left_at TIMESTAMPTZ,
    reservation_expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_voice_participants_role CHECK (role IN ('HOST', 'PARTICIPANT')),
    CONSTRAINT chk_voice_participants_status CHECK (
        status IN ('JOINING', 'CONNECTED', 'LEFT', 'KICKED', 'BANNED', 'FAILED')
    )
);

-- Prevent duplicate active reservations/memberships for the same user in a room
CREATE UNIQUE INDEX uk_voice_room_participants_active
    ON voice_room_participants(room_id, user_id)
    WHERE status IN ('JOINING', 'CONNECTED');

-- Prevent duplicate active LiveKit identities in a room
CREATE UNIQUE INDEX uk_voice_room_participants_livekit_identity_active
    ON voice_room_participants(room_id, livekit_identity)
    WHERE status IN ('JOINING', 'CONNECTED');

CREATE INDEX idx_voice_participants_room_status
    ON voice_room_participants(room_id, status);

CREATE INDEX idx_voice_participants_user_active
    ON voice_room_participants(user_id, status)
    WHERE status IN ('JOINING', 'CONNECTED');

CREATE INDEX idx_voice_participants_expired_reservations
    ON voice_room_participants(status, reservation_expires_at)
    WHERE status = 'JOINING';


CREATE TABLE voice_room_bans (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL REFERENCES voice_rooms(id) ON DELETE CASCADE,
    banned_user_id VARCHAR(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    moderator_id VARCHAR(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    reason TEXT,
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_voice_room_bans_room_user UNIQUE (room_id, banned_user_id)
);

CREATE INDEX idx_voice_room_bans_room_user_expiry
    ON voice_room_bans(room_id, banned_user_id, expires_at);


CREATE TABLE voice_room_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    room_id UUID NOT NULL REFERENCES voice_rooms(id) ON DELETE CASCADE,
    actor_id VARCHAR(255) REFERENCES users(id) ON DELETE SET NULL,
    target_id VARCHAR(255) REFERENCES users(id) ON DELETE SET NULL,
    event_type VARCHAR(64) NOT NULL,
    metadata JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_voice_room_events_room_created
    ON voice_room_events(room_id, created_at DESC);


CREATE TABLE processed_livekit_webhooks (
    event_id VARCHAR(255) PRIMARY KEY,
    event_type VARCHAR(64) NOT NULL,
    processed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
