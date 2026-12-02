#!/usr/bin/env bash
# Phase 95 exit (684A) — the read-only database check of the two-accounts run (`psql-readonly.txt`).
#
#   bash qa_cycle/evidence/phase95-exit/two-accounts-run/psql-check.sh [> psql-readonly.txt]
#
# Run by hand right after `pnpm test:e2e:two-accounts` on the same stack. SELECT only, in one psql
# session whose first command is `SET default_transaction_read_only = on` (QA never writes SQL; the
# phase93-exit/psql-check.sh pattern). Prints psql's aligned tables, the shape of psql-readonly.txt:
#   1. the trust accounts (A closed, B primary, I the s86(4) investment account)
#   2. the stored firm-wide monthly trust creditors list (683B)
#   3. every trust transaction with its account
set -euo pipefail

CONTAINER="${E2E_POSTGRES_CONTAINER:-e2e-postgres}"

S="$(docker exec "$CONTAINER" psql -U postgres -d app -X -A -t -c \
  "select schema_name from public.org_schema_mapping where external_org_id = 'e2e-test-org';")"
[[ "$S" =~ ^tenant_[a-z0-9_]+$ ]] || { echo "unexpected tenant schema: '$S'" >&2; exit 3; }

echo "# Read-only psql on the two-accounts stack ($(date -u +%FT%TZ)), SET default_transaction_read_only = on"
docker exec "$CONTAINER" psql -U postgres -d app -X -v ON_ERROR_STOP=1 \
  -c "SET default_transaction_read_only = on" \
  -c "select account_name, account_type, is_primary, status, opened_date, closed_date
        from ${S}.trust_accounts
       order by account_type, created_at" \
  -c "select period_end, creditor_total, bank_total, investment_account_total, difference, locked_at
        from ${S}.trust_firm_monthly_lists
       order by period_end" \
  -c "select a.account_name, t.reference, t.transaction_type, t.amount, t.status, t.transaction_date
        from ${S}.trust_transactions t
        join ${S}.trust_accounts a on a.id = t.trust_account_id
       order by t.transaction_date, t.created_at, t.transaction_type"
