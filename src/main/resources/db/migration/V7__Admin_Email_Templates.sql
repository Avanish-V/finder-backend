-- ==============================================================================
-- Migration: V7__Admin_Email_Templates.sql
-- Description: Reusable admin email drafts / templates for bulk campaigns.
-- ==============================================================================

CREATE TABLE IF NOT EXISTS private.admin_email_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(120) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_admin_email_templates_updated_desc
    ON private.admin_email_templates(updated_at DESC);

INSERT INTO private.admin_email_templates (name, subject, body)
SELECT
    'Complete your profile',
    'Complete your Collabbit profile to unlock better matches',
    E'Your Collabbit profile is almost ready.\n\nAdd your skills, education, and what you are looking for so teammates and project founders can discover you.'
WHERE NOT EXISTS (
    SELECT 1 FROM private.admin_email_templates WHERE name = 'Complete your profile'
);

INSERT INTO private.admin_email_templates (name, subject, body)
SELECT
    'New projects looking for teammates',
    'Students on Collabbit are looking for teammates',
    E'New collab projects were just posted on Collabbit.\n\nOpen the app to explore open roles and apply to build something great together.'
WHERE NOT EXISTS (
    SELECT 1 FROM private.admin_email_templates WHERE name = 'New projects looking for teammates'
);
