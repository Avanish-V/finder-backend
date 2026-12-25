-- ==============================================================================
-- Migration: V5__Admin_Panel_Foundation.sql
-- Description: Private schema for admin identity allowlist, admin audit logs,
--              and structured user activity events, plus nullable users.created_at.
-- ==============================================================================

CREATE SCHEMA IF NOT EXISTS private;

DO $$
BEGIN
    REVOKE ALL ON SCHEMA private FROM PUBLIC;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'anon') THEN
        REVOKE ALL ON SCHEMA private FROM anon;
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'authenticated') THEN
        REVOKE ALL ON SCHEMA private FROM authenticated;
    END IF;
END
$$;

-- 1. Admin Identity & Authorization Allowlist
CREATE TABLE IF NOT EXISTS private.admin_users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    supabase_user_id UUID NOT NULL,
    email VARCHAR(320) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'SUPER_ADMIN',
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_admin_users_supabase_user_id UNIQUE (supabase_user_id),
    CONSTRAINT uk_admin_users_email UNIQUE (email),
    CONSTRAINT chk_admin_users_role CHECK (role IN ('SUPER_ADMIN', 'ADMIN', 'ANALYST')),
    CONSTRAINT chk_admin_users_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);

CREATE INDEX IF NOT EXISTS idx_admin_users_status
    ON private.admin_users(status);

-- 2. Append-Only Administrator Audit Logs
CREATE TABLE IF NOT EXISTS private.admin_audit_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    admin_user_id UUID NOT NULL REFERENCES private.admin_users(id) ON DELETE RESTRICT,
    action VARCHAR(100) NOT NULL,
    resource_type VARCHAR(64) NOT NULL,
    resource_id VARCHAR(255),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    correlation_id VARCHAR(100),
    ip_address VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_admin_created
    ON private.admin_audit_logs(admin_user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_action_created
    ON private.admin_audit_logs(action, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_admin_audit_logs_created_desc
    ON private.admin_audit_logs(created_at DESC);

-- 3. Structured User Activity Events
-- Note: users.id is VARCHAR(255) (Firebase UID) in V1__Initial_Schema.sql.
CREATE TABLE IF NOT EXISTS private.user_activity_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id VARCHAR(255) NOT NULL REFERENCES public.users(id) ON DELETE CASCADE,
    event_type VARCHAR(64) NOT NULL,
    entity_type VARCHAR(64),
    entity_id VARCHAR(255),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_user_activity_events_user_created
    ON private.user_activity_events(user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_user_activity_events_type_created
    ON private.user_activity_events(event_type, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_user_activity_events_created_desc
    ON private.user_activity_events(created_at DESC);

-- 4. Additive nullable created_at on public.users for accurate new-user cohort tracking
ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS created_at TIMESTAMPTZ;

CREATE INDEX IF NOT EXISTS idx_users_created_at_desc
    ON public.users(created_at DESC)
    WHERE created_at IS NOT NULL;
