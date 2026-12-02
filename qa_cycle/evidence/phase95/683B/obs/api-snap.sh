#!/bin/bash
# 683B OBS: GET-only API snapshot with the browser session's mock-auth token (cookie mock-auth-token). Usage: api-snap.sh <label> <tokenfile>
O=$(dirname "$0"); L=$1; T=$(cat ${2:-/tmp/683B-alice.tok}); B=http://localhost:8081
g(){ echo "### GET $1"; curl -s -w '\n[HTTP %{http_code}]\n' -H "Authorization: Bearer $T" "$B$1"; echo; }
{
g /api/trust-firm-monthly-lists
for id in $(curl -s -H "Authorization: Bearer $T" $B/api/trust-firm-monthly-lists | python3 -c 'import sys,json; d=json.load(sys.stdin); print(" ".join(x["id"] for x in d) if isinstance(d,list) else "")'); do g /api/trust-firm-monthly-lists/$id; g "/api/trust-firm-monthly-lists/$id?page=0&size=2"; g "/api/trust-firm-monthly-lists/$id?page=1&size=2"; done
g /api/trust-firm-monthly-lists/00000000-0000-0000-0000-000000000000
g "/api/trust-creditors/all-accounts?periodEnd=2026-10-31"
g "/api/trust-creditors/all-accounts?periodEnd=2026-11-30"
echo "### GET /api/trust-firm-monthly-lists (no session)"; curl -s -w '\n[HTTP %{http_code}]\n' $B/api/trust-firm-monthly-lists
} > $O/$L-api.txt
echo "full-number grep (0123456789|6200004321|6200008888) in $L-api.txt:"; grep -cE '0123456789|6200004321|6200008888' $O/$L-api.txt
grep -E '^\[HTTP|^### ' $O/$L-api.txt
