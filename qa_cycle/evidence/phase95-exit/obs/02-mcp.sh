#!/bin/bash
# 684A OBS (684.4) — MCP over the real transport (682B method, script saved this time).
# POST http://localhost:8081/mcp with a mock-IDP bearer token (Alice, owner). Precondition (a state
# change through a public API, named in the README): POST /api/integrations/mcp/enable
# {"consentVersion":"popia-egress-v1"}. Request and response bodies are saved under mcp/.
# Usage: bash 02-mcp.sh <clientId> <A last4> <B full no> <I full no>
set -u
CLIENT=$1
D=$(cd "$(dirname "$0")" && pwd)/mcp; mkdir -p "$D"; cd "$D" || exit 1
TOK=$(curl -s -X POST localhost:8090/token -H 'Content-Type: application/json' \
  -d '{"userId":"user_e2e_alice","orgId":"e2e-test-org","orgSlug":"e2e-test-org","orgRole":"owner"}' | jq -r .access_token)
echo "== precondition: enable the MCP connector (Alice)"
curl -s -o /dev/null -w '%{http_code}\n' -X POST http://localhost:8081/api/integrations/mcp/enable \
  -H "Authorization: Bearer $TOK" -H 'Content-Type: application/json' -H "Idempotency-Key: $(uuidgen)" \
  -d '{"consentVersion":"popia-egress-v1"}' | tee 00-enable.status
rpc() { # $1 request file, $2 session id (optional), $3 output stem
  curl -s -D "$3.headers" -o "$3.response" -X POST http://localhost:8081/mcp \
    -H "Authorization: Bearer $TOK" -H 'Content-Type: application/json' \
    -H 'Accept: application/json, text/event-stream' ${2:+-H "Mcp-Session-Id: $2"} --data @"$1"
  echo "$3: $(head -1 "$3.headers" | tr -d '\r') $(grep -i '^content-type' "$3.headers" | tr -d '\r')"
}
cat > 01-initialize.request.json <<'J'
{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"kazi-obs","version":"1.0.0"}}}
J
rpc 01-initialize.request.json "" 01-initialize
SID=$(grep -i '^mcp-session-id' 01-initialize.headers | awk '{print $2}' | tr -d '\r')
echo "session id: ${SID:0:8}…"
echo '{"jsonrpc":"2.0","method":"notifications/initialized"}' > 02-initialized.request.json
rpc 02-initialized.request.json "$SID" 02-initialized
echo '{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"list_trust_accounts","arguments":{}}}' > 03-list_trust_accounts.request.json
rpc 03-list_trust_accounts.request.json "$SID" 03-list_trust_accounts
echo "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/call\",\"params\":{\"name\":\"get_trust_balance\",\"arguments\":{\"customerId\":\"$CLIENT\"}}}" > 04-get_trust_balance.request.json
rpc 04-get_trust_balance.request.json "$SID" 04-get_trust_balance
echo '{"jsonrpc":"2.0","id":9,"method":"tools/call","params":{"name":"list_trust_transactions","arguments":{}}}' > 05-list_trust_transactions.request.json
rpc 05-list_trust_transactions.request.json "$SID" 05-list_trust_transactions
# customerId is required (682B obs #3: the refusal above is the known LOW framework wording); the
# default account's history for the client, no trustAccountId:
echo "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":{\"name\":\"list_trust_transactions\",\"arguments\":{\"customerId\":\"$CLIENT\"}}}" > 06-list_trust_transactions-default.request.json
rpc 06-list_trust_transactions-default.request.json "$SID" 06-list_trust_transactions-default
# The session id is a bearer-like secret: drop it from the saved headers
sed -i '' -E 's/^([Mm]cp-[Ss]ession-[Ii]d:).*/\1 <redacted>/' ./*.headers
sed -i "" -E "s/^id:.*/id:<redacted session id>/" ./*.response
# HB-10: no full account number in any saved body (expect grep exit 1)
shift
echo "== full-number grep over the saved bodies (expect exit 1): $*"
grep -l -E "$(echo "$@" | tr ' ' '|')" ./*.response; echo "grep exit $?"
