-- ==============================================================================
-- Migration: V4__Notifications_Outbox_And_Email.sql
-- Description: Transactional push outbox, push delivery idempotency, user
--              notification preferences, and independent SES email dispatch/audit.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS push_outbox_events (
    id UUID PRIMARY KEY,
    event_type VARCHAR(100) NOT NULL,
    schema_version INTEGER NOT NULL DEFAULT 1,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id VARCHAR(255) NOT NULL,
    recipient_user_id VARCHAR(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    actor_user_id VARCHAR(255),
    payload JSONB NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    locked_at TIMESTAMPTZ,
    published_at TIMESTAMPTZ,
    last_error VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_push_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'PUBLISHED', 'FAILED'))
);

CREATE INDEX IF NOT EXISTS idx_push_outbox_pending
    ON push_outbox_events(status, next_attempt_at, created_at);

CREATE INDEX IF NOT EXISTS idx_push_outbox_locked_at
    ON push_outbox_events(status, locked_at);

CREATE TABLE IF NOT EXISTS push_deliveries (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    recipient_user_id VARCHAR(255) NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    channel VARCHAR(32) NOT NULL DEFAULT 'FCM',
    status VARCHAR(32) NOT NULL,
    provider_message_id VARCHAR(255),
    attempt_count INTEGER NOT NULL DEFAULT 1,
    last_error VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_push_deliveries_event_recipient_channel UNIQUE (event_id, recipient_user_id, channel),
    CONSTRAINT chk_push_delivery_status CHECK (
        status IN ('PROCESSING', 'SENT', 'RETRYABLE_FAILURE', 'PERMANENT_FAILURE', 'SUPPRESSED')
    )
);

CREATE INDEX IF NOT EXISTS idx_push_deliveries_status_updated
    ON push_deliveries(status, updated_at);

CREATE TABLE IF NOT EXISTS notification_preferences (
    user_id VARCHAR(255) PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    push_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    chat_push_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    match_push_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    collab_push_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    feed_push_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    swipe_note_email_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS email_dispatches (
    id UUID PRIMARY KEY,
    idempotency_key VARCHAR(255) NOT NULL,
    email_type VARCHAR(64) NOT NULL,
    recipient_user_id VARCHAR(255) REFERENCES users(id) ON DELETE SET NULL,
    recipient_email VARCHAR(320) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    template_name VARCHAR(100) NOT NULL,
    template_version INTEGER NOT NULL DEFAULT 1,
    template_data JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    locked_at TIMESTAMPTZ,
    provider_message_id VARCHAR(255),
    last_error VARCHAR(500),
    admin_audit_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_email_dispatches_idempotency UNIQUE (idempotency_key),
    CONSTRAINT chk_email_dispatch_type CHECK (email_type IN ('SWIPE_MATCH_NOTE', 'ADMIN_TARGETED')),
    CONSTRAINT chk_email_dispatch_status CHECK (
        status IN ('PENDING', 'PROCESSING', 'SENT', 'RETRYABLE_FAILURE', 'PERMANENT_FAILURE', 'SUPPRESSED')
    )
);

CREATE INDEX IF NOT EXISTS idx_email_dispatches_pending
    ON email_dispatches(status, next_attempt_at, created_at);

CREATE TABLE IF NOT EXISTS admin_email_audits (
    id UUID PRIMARY KEY,
    admin_user_id VARCHAR(255) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    template_name VARCHAR(100) NOT NULL,
    recipient_count INTEGER NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'SUBMITTED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_admin_email_audits_admin_created
    ON admin_email_audits(admin_user_id, created_at DESC);
