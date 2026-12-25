-- ==============================================================================
-- Migration: V6__User_Profile_Activity_Status.sql
-- Description: Track user last_active_at timestamp and app_status
--              (ACTIVE, INACTIVE, UNINSTALLED) on public.users.
-- ==============================================================================

ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS last_active_at TIMESTAMPTZ;

ALTER TABLE public.users
    ADD COLUMN IF NOT EXISTS app_status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_users_app_status'
    ) THEN
        ALTER TABLE public.users
            ADD CONSTRAINT chk_users_app_status
            CHECK (app_status IN ('ACTIVE', 'INACTIVE', 'UNINSTALLED'));
    END IF;
END
$$;

CREATE INDEX IF NOT EXISTS idx_users_app_status
    ON public.users(app_status);

CREATE INDEX IF NOT EXISTS idx_users_last_active_at_desc
    ON public.users(last_active_at DESC)
    WHERE last_active_at IS NOT NULL;
