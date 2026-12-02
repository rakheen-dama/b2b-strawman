-- Phase 95 / 683B (ADR-408, L-1, FD-1; architecture §20.2.3, §20.3.9.3, §20.7.3): the firm-wide
-- Rule 54.15 list of trust creditors at one month end, frozen. It is written by the per-account
-- lock's completion (TrustMonthlyListService.lock, in the same transaction) when the last in-scope
-- account's list for the month locks (FD-11 scope): one row, built from the locked lists only —
-- the frozen in-scope accounts (accounts, jsonb), the report's firm-wide rows (lines, jsonb), the
-- creditor total, the banking and investment accounts' money sides and the difference.
--
-- P-1 (a): the row is stored only when the totals tie exactly and no in-scope list has an entry
-- recorded after its lock and dated on or before the month end; otherwise nothing is stored for
-- that month, ever, and the completion is never refused (HB-12). Both conditions are checked
-- before the insert, so CHECK (difference = 0) is a backstop that never fires.
--
-- Rows are never updated or deleted, like trust_monthly_lists. Nothing is back-filled: only a lock
-- that happens after this migration writes a row (P-12).
--
-- Idempotent: CREATE TABLE IF NOT EXISTS (the inline constraints are created with the table only,
-- so they need no catalog guard). No ON DELETE CASCADE. UNIQUE (period_end) is the only index
-- needed (lookup by period, list newest first).
CREATE TABLE IF NOT EXISTS trust_firm_monthly_lists (
    id                        uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    period_end                date          NOT NULL,
    accounts                  jsonb         NOT NULL,
    lines                     jsonb         NOT NULL,
    creditor_total            numeric(15,2) NOT NULL,
    bank_total                numeric(15,2) NOT NULL,
    investment_account_total  numeric(15,2) NOT NULL,
    difference                numeric(15,2) NOT NULL,
    locked_by                 uuid          NOT NULL REFERENCES members (id),
    locked_at                 timestamptz   NOT NULL,
    created_at                timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_trust_firm_monthly_list_period UNIQUE (period_end),
    CONSTRAINT chk_trust_firm_monthly_list_month_end
        CHECK (period_end = (date_trunc('month', period_end) + interval '1 month - 1 day')::date),
    CONSTRAINT chk_trust_firm_monthly_list_balanced CHECK (difference = 0)
);
