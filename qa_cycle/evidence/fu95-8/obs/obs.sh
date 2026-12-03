#!/usr/bin/env bash
# FU95-8 OBS — MCP_ACCESS front door over the real MCP transport (fresh E2E mock-auth stack).
# Carol (plain Member: VIEW_TRUST, no MCP_ACCESS) -> forbidden on a trust tool, a non-trust tool,
# kazi_ping and a resource, each with an mcp.access.denied (deniedGate MCP_ACCESS) row. Then Alice
# grants Carol +MCP_ACCESS through the API (PUT /api/members/{id}/role) and the same calls work.
# Carol's role/overrides are restored in a trap whatever happens. Reads only via psql.
# Usage: bash obs.sh   (writes into ./out next to this script)
set -euo pipefail
cd "$(dirname "$0")"
OUT=out; rm -rf "$OUT"; mkdir -p "$OUT"
BE=http://localhost:8081; IDP=http://localhost:8090; ORG=e2e-test-org
START=$(date -u +%FT%TZ); echo "start $START" > "$OUT/00-run.txt"

token() { curl -sf -X POST "$IDP/token" -H 'Content-Type: application/json' \
  -d "{\"userId\":\"$1\",\"orgSlug\":\"$ORG\"}" | python3 -c 'import sys,json;print(json.load(sys.stdin)["access_token"])'; }
ALICE=$(token user_e2e_alice); CAROL=$(token user_e2e_carol)

# api NAME TOKEN METHOD PATH [BODY] -> body to out/NAME.json, status to out/NAME.status
api() {
  local name=$1 tok=$2 method=$3 path=$4 body=${5:-}
  local args=(-s -o "$OUT/$name.json" -w '%{http_code}' -X "$method" "$BE$path" -H "Authorization: Bearer $tok")
  if [ -n "$body" ]; then args+=(-H 'Content-Type: application/json' -d "$body"); fi
  curl "${args[@]}" > "$OUT/$name.status"; echo "$name $(cat "$OUT/$name.status")"
}

SESSION=""
# rpc NAME TOKEN METHOD PARAMS -> JSON-RPC result line (SSE data: stripped) to out/NAME.json
rpc() {
  local name=$1 tok=$2 method=$3 params=$4
  local hdr=(-H "Authorization: Bearer $tok" -H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream')
  if [ -n "$SESSION" ]; then hdr+=(-H "Mcp-Session-Id: $SESSION"); fi
  local body
  if [ "$method" = "notifications/initialized" ]; then body='{"jsonrpc":"2.0","method":"notifications/initialized"}'
  else body="{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"$method\",\"params\":$params}"; fi
  echo "$body" > "$OUT/$name.request.json"
  curl -s -D "$OUT/$name.headers" "${hdr[@]}" -X POST "$BE/mcp" -d "$body" \
    | sed -n -e 's/^data://' -e '/^{/p' > "$OUT/$name.json"
  if [ "$method" = "initialize" ]; then
    SESSION=$(grep -i '^mcp-session-id:' "$OUT/$name.headers" | awk '{print $2}' | tr -d '\r')
  fi
  echo "$name $(head -c 300 "$OUT/$name.json")"
}

session() { SESSION=""; rpc "$1-init" "$2" initialize \
  '{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"fu95-8-obs","version":"1"}}'
  rpc "$1-initialized" "$2" notifications/initialized '{}'; }

# --- setup (APIs, as Alice) ---
api 01-mcp-enable "$ALICE" POST /api/integrations/mcp/enable '{"consentVersion":"popia-egress-v1"}'
api 02-members "$ALICE" GET /api/members
CAROL_ID=$(python3 -c 'import json;print(next(m["id"] for m in json.load(open("out/02-members.json")) if m["email"].startswith("carol")))')
api 03-carol-capabilities-before "$ALICE" GET "/api/members/$CAROL_ID/capabilities"
api 04-org-roles "$ALICE" GET /api/org-roles
MEMBER_ROLE=$(python3 -c 'import json;print(next(r["id"] for r in json.load(open("out/04-org-roles.json")) if r["slug"]=="member"))')
read -r ORIG_ROLE_NAME ORIG_OVERRIDES < <(python3 -c 'import json;d=json.load(open("out/03-carol-capabilities-before.json"));print(d["roleName"], json.dumps(sorted(d["overrides"])))')
[ "$ORIG_ROLE_NAME" = "Member" ] || { echo "Carol is not on the Member role ($ORIG_ROLE_NAME); refusing to mutate"; exit 1; }

restore() {
  api 90-restore-carol "$ALICE" PUT "/api/members/$CAROL_ID/role" \
    "{\"orgRoleId\":\"$MEMBER_ROLE\",\"capabilityOverrides\":$ORIG_OVERRIDES}"
  api 91-carol-capabilities-after "$ALICE" GET "/api/members/$CAROL_ID/capabilities"
}

# --- Carol without MCP_ACCESS ---
session 10-carol "$CAROL"
rpc 12-carol-tools-list "$CAROL" tools/list '{}'
rpc 13-carol-list-trust-accounts "$CAROL" tools/call '{"name":"list_trust_accounts","arguments":{}}'
rpc 14-carol-get-trust-balance "$CAROL" tools/call '{"name":"get_trust_balance","arguments":{}}'
rpc 15-carol-list-matters "$CAROL" tools/call '{"name":"list_matters","arguments":{}}'
rpc 16-carol-list-clients "$CAROL" tools/call '{"name":"list_clients","arguments":{}}'
rpc 17-carol-kazi-ping "$CAROL" tools/call '{"name":"kazi_ping","arguments":{}}'
rpc 18-carol-read-client-resource "$CAROL" resources/read "{\"uri\":\"kazi://client/$(uuidgen | tr A-Z a-z)\"}"

# --- grant +MCP_ACCESS via the API, then the same calls ---
trap restore EXIT
api 20-grant-carol-mcp-access "$ALICE" PUT "/api/members/$CAROL_ID/role" \
  "{\"orgRoleId\":\"$MEMBER_ROLE\",\"capabilityOverrides\":$(python3 -c "import json;print(json.dumps(sorted(set(json.loads('$ORIG_OVERRIDES'))|{'+MCP_ACCESS'})))")}"
session 21-carol-granted "$CAROL"
rpc 23-granted-list-trust-accounts "$CAROL" tools/call '{"name":"list_trust_accounts","arguments":{}}'
rpc 24-granted-get-trust-balance "$CAROL" tools/call '{"name":"get_trust_balance","arguments":{}}'
rpc 25-granted-list-matters "$CAROL" tools/call '{"name":"list_matters","arguments":{}}'
rpc 26-granted-list-clients "$CAROL" tools/call '{"name":"list_clients","arguments":{}}'
rpc 27-granted-kazi-ping "$CAROL" tools/call '{"name":"kazi_ping","arguments":{}}'
restore; trap - EXIT

# --- audit rows (read-only psql) ---
SCHEMA=$(docker exec e2e-postgres psql -U postgres -d app -At -c \
  "select schema_name from public.org_schema_mapping where external_org_id = '$ORG'")
docker exec e2e-postgres psql -U postgres -d app -c "
  select e.event_type, m.name as actor, e.details->>'tool' as tool,
         e.details->>'deniedGate' as denied_gate, e.occurred_at
  from \"$SCHEMA\".audit_events e join \"$SCHEMA\".members m on m.id = e.actor_id
  where e.event_type like 'mcp.%' and e.occurred_at >= '$START'
  order by e.occurred_at" > "$OUT/92-audit-events-mcp.txt"
cat "$OUT/92-audit-events-mcp.txt"
echo "end $(date -u +%FT%TZ)" >> "$OUT/00-run.txt"
