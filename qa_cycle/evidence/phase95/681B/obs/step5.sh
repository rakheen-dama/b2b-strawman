#!/bin/bash
# read-only: pack version and statement templates per tenant
P() { docker exec e2e-postgres psql -U postgres -d app -At -c "SET default_transaction_read_only = on" -c "$1" | grep -v '^SET$'; }
for s in $(P "select schema_name from public.org_schema_mapping"); do echo "== $s"; P "select pack_type,pack_id,pack_version from $s.pack_install where pack_id='legal-za'"; P "select template_pack_status from $s.org_settings"; P "select slug,source,content_hash,md5(content::text),content::text like '%trust.multi_account%' as multi,updated_at from $s.document_templates where slug like '%statement%' order by 1"; done
