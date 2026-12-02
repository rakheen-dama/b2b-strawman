# 682B OBS — MCP trust tools across multiple trust accounts (PR #1921)

**Verdict: PASS.** Every check in the brief's OBS notes was observed over the real MCP transport. No defects found in the slice.

## Environment

- Worktree `worktree-epic-682B`, branch `epic-682B/mcp-across-accounts`, head `9dc68ebe029ee5aedfb7f7e814cdb4066b812592`.
- Fresh E2E mock-auth stack, started from the worktree on 2026-12-02 with `e2e-down.sh && e2e-up.sh`. The backend image `docteams-e2e-backend` was built at 03:54:55Z from the worktree source. Health: `{"status":"UP"}` on :8081.
- To confirm the PR code was running: `tools/list` returned 22 tools, `list_trust_accounts` among them (`mcp/03-carol-tools-list.json`).
- Transport: `POST http://localhost:8081/mcp` (Spring AI streamable HTTP) with a bearer JWT from the mock IDP (`POST :8090/token`). `initialize` returned `Content-Type: application/json` and an `Mcp-Session-Id` header. Each `tools/call` / `tools/list` returned `Content-Type: text/event-stream` with a single `data:` event. The brief says "synchronous application/json"; that holds only for `initialize`. This is a note, not a defect.
- Tenant schema `tenant_7d218705360b`. Seeded objects: client Acme Corp `4c916015-…e253`, matter Website Redesign `e1cbca68-…ec3c`.

## Preconditions (public REST APIs with bearer tokens; no SQL writes)

All setup requests and responses are in `setup/`. These files contain the full account numbers I created, so they are kept out of `mcp/` on purpose.

| # | Action | Call | Result |
|---|--------|------|--------|
| 1 | Enable the MCP connector as Alice | `POST /api/integrations/mcp/enable {"consentVersion":"popia-egress-v1"}` | 204 (`setup/03`) |
| 2 | Open banking account B, not primary | `POST /api/trust-accounts` GENERAL, `isPrimary:false`, number 1122334455 | 201, id `64781251-d49d-4f4a-a1cd-8e73af69b594` (`setup/04`) |
| 3 | Open an investment account | `POST /api/trust-accounts` INVESTMENT, CLIENT_INSTRUCTION, number 5566778899 | 201, id `3f5e4281-…7711` (`setup/05`) |
| 4 | Create a GENERAL account, then close it while empty | create (number 9988776655), `close-check` returned `canClose:true`, `POST …/close` | CLOSED, id `22dd33f5-…a20a` (`setup/06–08`) |
| 5 | Deposit for Acme Corp on A | `POST /api/trust-accounts/A/transactions/deposit` R 12 500.00, ref OBS-DEP-A | 201, RECORDED (`setup/09`) |
| 6 | Deposit for Acme Corp on B | `POST /api/trust-accounts/B/transactions/deposit` R 7 350.25, ref OBS-DEP-B | 201, RECORDED (`setup/10`) |
| 7 | Client ledger cards (the source the UI uses) | `GET …/client-ledgers/{Acme}` on A and B | A balance 12500.00, B balance 7350.25 (`setup/11-*`) |
| 8 | Member without VIEW_TRUST | `POST /api/org-roles` "OBS MCP without trust" `[MCP_ACCESS, VIEW_LEGAL, AI_EXECUTE]`, then `PUT /api/members/{carol}/role`, then a fresh token | Carol's effective capabilities: `[MCP_ACCESS, AI_EXECUTE, VIEW_LEGAL]` (`setup/17–18`) |
| 9 | Restore Carol | `PUT /api/members/{carol}/role` back to Member (`ba16a433-…`) | effective capabilities `[AI_EXECUTE, GENERATE_STATEMENT_OF_ACCOUNT, VIEW_LEGAL, MANAGE_DISBURSEMENTS, VIEW_TRUST]`, identical to the state before (`setup/16`, `setup/19–20`) |

A = seeded "Mathebula & Partners Trust Account" `5eadca60-e1d9-4f43-9618-224f532f63c0` (primary, number 0123456789).

## Checks

Each `mcp/NN-*.json` file has its raw request (`.request.json`) and its response headers (`.headers`) beside it.

| # | Check | Expected | Observed | Result |
|---|-------|----------|----------|--------|
| 1 | `tools/list` (`mcp/03`) | `list_trust_accounts` is present; the `get_trust_balance` and `list_trust_transactions` descriptions are the changed ones | 22 tools including `list_trust_accounts` (`includeClosed` default true). `get_trust_balance` covers "With a customerId and no trustAccountId … across every account, one row per account … trustAccountId is null" and "firm's default trust banking account … accountUsed". `list_trust_transactions` covers the default account, `accountUsed`, `clientAccountIds` and "page size capped at 50". `trustAccountId` is optional on both. | PASS |
| 2 | Carol `list_trust_accounts {}` (`mcp/05`) | A, B, the investment account and the closed account; A masked `••••6789`; exactly one `isDefault` | 4 accounts in this order: A (ACTIVE, primary, `isDefault:true`, `••••6789`), B (`••••4455`), Investment (INVESTMENT, "Section 86(4) investment account", `••••8899`), Closed (CLOSED, `closedDate 2026-12-02`, `••••6655`). Only A has `isDefault:true`. Order is open accounts, then primary, then banking before investment, then closed last. | PASS |
| 3 | Carol `list_trust_accounts {"includeClosed":false}` (`mcp/06`) | Open accounts only | 3 accounts (A, B, Investment); the closed account is absent | PASS |
| 4 | Carol `get_trust_balance {}` (`mcp/07`) | A's position, with `accountUsed.defaulted` true | `trustAccountId` A; `balanceMinor` 1 250 000; `totalTrustCreditorsMinor` 1 250 000; `cashbookMinor` 1 250 000; `asAt` 2026-12-02; `accountUsed` {A, `••••6789`, ACTIVE, `defaulted:true`} | PASS |
| 5 | Carol `get_trust_balance {"customerId":Acme}` (`mcp/08`) | A row for A and a row for B; `balanceMinor` equals the sum of the rows; `trustAccountId` null; no `accountUsed` | `accounts` = [A 1 250 000, B 735 025]; `balanceMinor` 1 985 025 (1 250 000 + 735 025 = 1 985 025, checked by hand); `investedMinor` 0; `trustAccountId` null; `accountUsed` null | PASS |
| 6 | Carol `get_trust_balance {"trustAccountId":B}` (`mcp/09`) | B's position, `defaulted` false | `balanceMinor` 735 025; `cashbookMinor` 735 025; `accountUsed` {B, `••••4455`, `defaulted:false`} | PASS |
| 7 | Carol `list_trust_transactions {"customerId":Acme}` with no `page` or `size` (AU-1, `mcp/10`) | Succeeds over the real transport on the default account; `clientAccountIds` = [A, B] | `isError:false`; 1 item (DEPOSIT OBS-DEP-A, 1 250 000, RECORDED); `page` 0, `size` 50, `total` 1, `truncated` false; `accountUsed` {A, `defaulted:true`}; `clientAccountIds` [A, B] | PASS |
| 7b | Carol `list_trust_transactions {"customerId":Acme,"trustAccountId":B}` (`mcp/15`), an extra check | B's history | 1 item (DEPOSIT OBS-DEP-B, 735 025); `accountUsed` {B, `defaulted:false`}; `clientAccountIds` [A, B] | PASS |
| 8 | Unknown `trustAccountId` on `get_trust_balance` (`mcp/11`) | `not_found` | `isError:true`, `{"error":"not_found","message":"No trust account found for that id, or you do not have access."}` | PASS |
| 8b | Unknown `trustAccountId` on `list_trust_transactions` with a customerId (`mcp/14`) | `not_found` | `isError:true`, same `not_found` body as 8 | PASS |
| 9 | Member without VIEW_TRUST: `list_trust_accounts {}` (`mcp/22`) | `forbidden` | `isError:true`, `{"error":"forbidden","message":"You do not have permission to access this data."}` | PASS |
| 10 | Member without VIEW_TRUST: `get_trust_balance {}` (`mcp/23`) | `forbidden` | `isError:true`, `forbidden` | PASS |
| 10b | Member without VIEW_TRUST: `list_trust_transactions {"customerId":Acme}` (`mcp/24`), an extra check | `forbidden` | `isError:true`, `forbidden` | PASS |
| 11 | HB-10: no full account number in the MCP evidence | grep returns no file | see the HB-10 section below: no file matched | PASS |
| 12 | Audit cross-check | `mcp.tool.invoked` rows for Carol's calls; `mcp.access.denied` with `deniedGate` VIEW_TRUST | see the Audit section below | PASS |
| 13 | Figures match the books | MCP figures equal the ledger cards and the trust transactions | ledger card A 12 500.00 = 1 250 000 minor; card B 7 350.25 = 735 025 minor; psql `trust_transactions` gives 1 250 000 (A) and 735 025 (B) (`mcp/92-psql-trust-transactions.txt`); total balances A 12 500.00 and B 7 350.25 (`setup/12-*`). Adding A and B by hand gives 1 985 025, which equals check 5. | PASS |

## HB-10 grep

```
$ grep -rlE "0123456789|1122334455|5566778899|9988776655" qa_cycle/evidence/phase95/682B/mcp/
exit=1 (1 = no file matched)
```

The grep covers every full account number on the tenant: the seeded A, plus B, the investment account and the closed account that I created. Every MCP response shows only `••••NNNN`, and the audit `details` contain account ids, never numbers. The `setup/` folder does contain the numbers, because it holds the account-creation requests and the firm REST responses. A separate grep for JWTs (`eyJ`) over the whole `682B/` evidence tree also matched no file.

## Audit cross-check (read-only psql, `mcp/90-audit-events-mcp.txt`, `mcp/90b-audit-events-mcp-details.txt`)

There are 16 `mcp.%` rows (5 + 8 + 3) in `tenant_7d218705360b.audit_events`, all with actor Carol Member:

- **`mcp.tool.invoked`: 8 rows.**
  - `list_trust_accounts` ×3: `{includeClosed:true}` rowCount 4, twice, and `{includeClosed:false}` rowCount 3.
  - `get_trust_balance` ×3:
    - `{accountDefaulted:true}`, refs [A];
    - the customer call, rowCount 2, refs [A, B, Acme];
    - `{accountDefaulted:false}`, refs [B].
  - `list_trust_transactions` ×2: `{accountDefaulted:true}` refs [A, Acme], and `{accountDefaulted:false}` refs [B, Acme].
  - One of the `list_trust_accounts {}` rows (03:56:47) came from a probe I discarded; see the Notes section.
- **`mcp.access.denied`: 3 rows**, all with `deniedGate` VIEW_TRUST, for `list_trust_accounts`, `get_trust_balance` and `list_trust_transactions`.
- **`mcp.session.opened`: 5 rows.** The 03:56:31 session is the failed zsh attempt from note 1. My 6th session (03:58:19, used for note 3) was opened after this query ran.
- The `not_found` calls (checks 8 and 8b) and the input-validation failure (note 3) wrote no `mcp.tool.invoked` row. This matches the existing audit-on-success behaviour.

The backend log excerpt (`mcp/91-backend-log-mcp.txt`, `grep -i mcp | tail -50`) shows MCP auto-configuration at startup, one session-open INFO line per `initialize`, and the two harness errors described in note 1. It has no trust-tool errors.

## Notes / non-defects

1. **Harness error, not product.** My first `rpc` attempt ran under zsh, where `${2:+-H "Mcp-Session-Id: $2"}` is not word-split. The session header was merged into the Content-Type value, and the server answered 400 "Invalid message format" (backend log 03:56:31Z: `Invalid mime type "application/json Mcp-Sess…"`). I re-ran under bash and every call worked. The failed files were discarded.
2. **Ordering artefact.** A probe intended to show `not_enabled` before enablement actually ran after the connector was enabled, because the first, zsh, attempt had failed. Its files were discarded; that probe is the audit row at 03:56:47Z. A `not_enabled` check was not in the brief's list and was not observed.
3. **Calling without a required argument.** `list_trust_transactions` without `customerId` (`mcp/32`) returns `isError:true` with "Validation failed: structuredContent does not match tool outputSchema. Validation errors: [: required property 'customerId' not found]". The input is rejected correctly. The words "outputSchema"/"structuredContent" are misleading framework text from Spring AI's `ToolInputValidator`, not this slice. Recorded as LOW, pre-existing, framework behaviour, not a defect.

## Defects

None.
