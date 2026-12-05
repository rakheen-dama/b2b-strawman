-- RG-b (founder ruling 2026-12-05, P-1 reversed; supersedes P-1 (a) in V41): when every in-scope
-- account's list is locked, the firm-wide Rule 54.15 list is stored even when entries were recorded
-- between the accounts' locks (dated on or before the month end, recorded after an account's list
-- locked). Those late entries are frozen with the list (late_entries, jsonb), and the list shows
-- the position with them counted (derived on read from the stored figures and entries). The
-- locked lists' difference may then be non-zero, so CHECK (difference = 0) becomes
-- CHECK (difference = 0 OR the list has late entries): totals that do not tie with no late entry
-- are still never stored (the hook checks it before the insert; the CHECK is the backstop).
--
-- A list stored before this migration has no late entries ('[]', the default). Nothing else is
-- back-filled: a month that was not stored before stays unstored (P-12).
--
-- Idempotent: ADD COLUMN IF NOT EXISTS; DROP CONSTRAINT IF EXISTS; the new CHECK is guarded on the
-- current schema (V33 / V40 pattern: an unscoped pg_constraint guard would skip every tenant after
-- the first).
ALTER TABLE trust_firm_monthly_lists
    ADD COLUMN IF NOT EXISTS late_entries jsonb NOT NULL DEFAULT '[]'::jsonb;

ALTER TABLE trust_firm_monthly_lists
    DROP CONSTRAINT IF EXISTS chk_trust_firm_monthly_list_balanced;

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace
                  WHERE c.conname = 'chk_trust_firm_monthly_list_balanced_or_late'
                    AND n.nspname = current_schema()) THEN
    ALTER TABLE trust_firm_monthly_lists ADD CONSTRAINT chk_trust_firm_monthly_list_balanced_or_late
      CHECK (difference = 0 OR jsonb_array_length(late_entries) > 0);
  END IF;
END $$;
