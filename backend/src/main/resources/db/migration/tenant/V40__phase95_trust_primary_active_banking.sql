-- Phase 95 (678A, ADR-404): one primary per firm among ACTIVE banking accounts.

-- 1. A closed account is never primary (today closing leaves is_primary = true).
UPDATE trust_accounts SET is_primary = false
 WHERE is_primary AND status = 'CLOSED';

-- 2. An investment account is never primary (the create default ticked it for every type, Phase 92 F-3).
UPDATE trust_accounts SET is_primary = false
 WHERE is_primary AND account_type = 'INVESTMENT';

-- 3. At most one ACTIVE banking primary: the old index allowed a primary GENERAL and a primary
--    SECTION_86 side by side. Keep the earliest opened (opened_date, id — the default rule's order).
WITH ranked AS (
  SELECT id, row_number() OVER (ORDER BY opened_date, id) AS rn
    FROM trust_accounts
   WHERE is_primary AND status = 'ACTIVE' AND account_type IN ('GENERAL', 'SECTION_86'))
UPDATE trust_accounts t SET is_primary = false
  FROM ranked r
 WHERE t.id = r.id AND r.rn > 1;

-- 4. The service decides the flag; a row inserted without it must not claim the slot.
ALTER TABLE trust_accounts ALTER COLUMN is_primary SET DEFAULT false;

-- 5. Only an ACTIVE banking account can be primary. Guarded on the current schema (V33 pattern):
--    an unscoped pg_constraint guard would skip every tenant after the first.
DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint c JOIN pg_namespace n ON n.oid = c.connamespace
                  WHERE c.conname = 'chk_trust_account_primary_banking' AND n.nspname = current_schema()) THEN
    ALTER TABLE trust_accounts ADD CONSTRAINT chk_trust_account_primary_banking
      CHECK (NOT is_primary OR (status = 'ACTIVE' AND account_type IN ('GENERAL', 'SECTION_86')));
  END IF;
END $$;

-- 6. Replace the GENERAL-only, status-blind index with "at most one primary" (with step 5: at most
--    one ACTIVE banking primary).
DROP INDEX IF EXISTS idx_trust_accounts_primary_general;
CREATE UNIQUE INDEX IF NOT EXISTS uq_trust_accounts_one_primary
    ON trust_accounts (is_primary)
 WHERE is_primary;
