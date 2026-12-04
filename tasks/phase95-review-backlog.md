# Phase 95 — review backlog (deferred findings)

**Founder 2026-12-04:** next batch in order 10b → 7c → 8b (UI: add `MCP_ACCESS`/`MCP_WRITE` to the role and member screens; default Member role unchanged; connect-kazi guidance) → 7b; 2c and G95-1 accepted. Runbook: `tasks/handover-2026-12-04.md`.

Every finding raised in review of the Phase 95 slices (#1914–#1924) and follow-ups (#1925–#1929) that was **not** fixed in its PR, with the reason. High/Medium findings were fixed in-PR (house rule: only HIGH/MEDIUM in the PR; the rest come here). Each PR body's "Review audit trail" has the detail. Status: OPEN unless marked.

## Queued follow-up PRs (founder order, `tasks/phase95-multiple-trust-accounts.md` header)
| # | Item | Severity | Status |
|---|---|---|---|
| 1 | F-681B-19 template editor drops node attrs | HIGH | Done #1925 |
| 2 | D-97 resume + FU-95-1 discard draft reconciliation | MEDIUM | Done #1926 |
| 2b | Stale tab records/matches on a statement no draft uses | MEDIUM | Done #1927 |
| 2c | Investments "Record interest" from a line needs a draft (orchestrator ruling; reverses 648B — founder to confirm) | MEDIUM | Done #1928 |
| 3 | D-98 printed Client Ledger Statement names account and client | MEDIUM | Done #1929 |
| 4 | D-166 SoA "general" relabel (RG-2 wording: "Of the total held in trust, general trust money:") | MEDIUM | Done #1930 (legal-za pack v18) |
| 5 | F-679B-22 wizard Back during completion | MEDIUM | Done #1931 |
| 6 | D-130 refuse client postings (deposit, payment, refund, fee transfer, transfer) on an INVESTMENT account | MEDIUM | Done #1932 |
| 7 | XC-2 family: mask full account/investment numbers on screens and API (Place Investment option, Settings rows, `TrustAccountResponse`, investment responses, integrity message); full number only via MANAGE_TRUST `GET /api/trust-accounts/{id}/account-number`. Section 35 auditor export deliberately keeps full numbers (legal opinion; founder sign-off pending) | LOW | Done #1933 |
| 7b | Section 35 auditor export **and the investment register report** (`InvestmentRegisterQuery`, FINANCIAL_VISIBILITY; a custom role could hold it without MANAGE_TRUST): restrict generation to trust-management permission, audit-log each generation, mark the file confidential (legal opinion, POPIA s19) | LOW | Open |
| 7c | Take-on report (`/api/take-on/reports/**`, VIEW_TRUST) prints full trust and investment account numbers in its stored JSON/PDF/CSV (`TakeOnReportService:365,435`, `TakeOnReportRenderer:295,454,580`) — the one API a member without MANAGE_TRUST can still read a full number from; restrict reading to MANAGE_TRUST (stored renders are immutable, so masking at render leaves old ones) | MEDIUM (privacy) | Done #1938 |
| 8 | F-682B-2 MCP_ACCESS front door on every MCP tool call and resource read | MEDIUM | Done #1934 |
| 8b | **Behaviour change from #1934, founder decision:** the default Member role holds no `MCP_ACCESS`, so members lose all AI tools until granted, and the role dialog / member override (`frontend/lib/capabilities.tsx` `CAPABILITY_META`) cannot grant `MCP_ACCESS`/`MCP_WRITE` (API only). Expose both in the role and member screens; decide whether the default Member role should hold `MCP_ACCESS`; `claude-for-legal-sa` `connect-kazi` step 3 should say "ask your admin for MCP access" on `forbidden` | MEDIUM | Open |
| 9 | F-682A-8 uncleared flash timers (invoice copy link + 14 identical sites; shared `useFlashTimer`, no-op after unmount) | LOW | Done #1935 |
| 10 | F-682B-1 null-safe optional page/size in `get_matter_activity` and `get_audit_events` (no other tool affected) | LOW | Done #1936 |
| 10b | Unexpected MCP tool exceptions reach the AI client verbatim (Spring AI `isError` text: NPE detail, Postgres schema/relation names, constraint `Key (col)=(value)`) and write no audit row; sanitise + audit centrally in `McpFrontDoor.guard` (recognise house `McpError` payloads, replace the rest with a safe `internal_error`, log server-side), ~1–2 h; POPIA egress, relevant to Phase 94 | MEDIUM | Done #1937 |

## Deferred review findings, not yet queued
| Source | Finding | Severity | Notes |
|---|---|---|---|
| #1938 (noted) | Uploaded take-on INVESTMENTS cells (`investmentAccount`, `accountNumber`, `TakeOnFieldCatalogue.java:66,78`) are readable as typed by MANAGE_TAKE_ON + VIEW_TRUST or SIGN_OFF_TRUST_TAKE_ON + VIEW_TRUST without MANAGE_TRUST — rows (`TakeOnController.java:184`), sign-off review (`:250`), source preview (`:140`), raw file (`:158`); gating them changes the sign-off review (product decision) | MEDIUM (privacy) | founder decision |
| #1938 review | `observe.mjs` ran on a stack with no take-on report and its listener records only 403s (CodeRabbit Minor, same point); loose CSV substring check `TakeOnReportIntegrationTest.java:740`; results-step note names only trust account numbers, no next step; permissive `canReadReport` defaults; architecture §17 still says VIEW_TRUST for `/api/take-on/reports/**` | LOW | |
| #1937 review | MCP sanitiser: only `RuntimeException` caught (`McpFrontDoor.java:148,195`; an `Error` outside Spring AI's reflective call would skip it); most tool failures audit `errorClass=unrecognised_error_result` and resource failures always `McpError` (SDK wrapper), true class only in the log; `McpToolAudit` class Javadoc lists two of three event types; `McpErrorTest` doubles as a cross-package fixture; CodeRabbit nitpick: move persisted-audit assertions out of the `/mcp` transport tests | LOW | |
| #1937 (noted) | `list_matters` does not catch `InvalidStateException` for an unknown status (`MatterTools.java:92`; `ClientTools.java:103-104` returns `invalid_request`); typed `UUID`/`LocalDate` tool params (`MatterTools.java:122`, `BillingTools.java:176`) fail in Spring AI argument conversion — both now answer `internal_error` instead of `invalid_request` | LOW | |
| #1936 review | page × size beyond `Integer.MAX_VALUE` fails on DB-paged MCP tools but returns an empty page on list-paged ones; a shared `McpPagination.clampPage` would align them | LOW | |
| #1935 review | Two delayed dialog-close timers never cleared (`SendForAcceptanceDialog.tsx:101`, `GenerateDocumentDialog.tsx:231`; call the parent after 800 ms) and the 150 ms delayed open in `GenerateDocumentDropdown.tsx:112/115/119` — different pattern, low risk | LOW | |
| #1934 review | MCP front door: startup guard should also refuse ASYNC/STATELESS spec lists (config pinned SYNC today); resources checked by count not by name in `McpAuthEnforcementTest`; granted-member assertion can pass on a JSON-RPC error (`:421`); `obs.sh` records but does not assert, accepts a failed restore PUT | LOW | |
| #1933 review | Reading the full account number is not audited; no explicit cross-tenant 404 test for `/account-number`; investments identical in every visible field are told apart only by "(n of m)"; a bank name containing "(i of n)" text could collide with a numbered label | LOW | |
| #1931 review | Wizard during Complete: an in-flight unmatch refusal banner can show on the completion card; account switch is ignored silently (disable the switcher instead); no `beforeunload` guard for browser Back/sidebar (pre-existing); F-679B-19..21 (other CodeRabbit wizard findings: record-from-line generation check order, recovery-calculation replaces a completion refusal, `figuresStale` not set on a refused calculation) | LOW | |
| #1930 review | Firm-side matter Statements list column "Trust balance held" (`frontend/components/legal/project-statements-tab.tsx:137,154-159`) shows only the general part for a multi-account client — same mislabel as D-166 | MEDIUM | follow-up |
| #1930 review | Single-account SoA with s86(4) money reads "Trust balance held: R0,00" beside the invested amount, while the CTS prints general + invested; changing it breaks HB-8 (single-account byte-identical) | founder / RG-2 | decision needed |
| #1929 review | CSV export `# Parameters:` / `# {report}` lines written raw; unknown free-text query params reach the file (`ReportRenderingService.java:141,145`, `ReportingController.java:79`) → crafted export link can plant a formula cell | LOW (security) | fix: `escapeCsv(oneLine(..))` and/or only declared params |
| #1925, #1926, #1927, #1928, #1929 CodeRabbit | Evidence scripts (`qa_cycle/evidence/*/obs/*.mjs`, `raw/run-e2e.sh`) exit 0 when a check/suite fails; runner kills any :3002 process; one OBS balance regex can match the credit; README cites git-ignored `.log` files | LOW (tooling) | one shared exit-status helper for evidence runners |
| #1926 review B | Draft whose recorded line cannot be unmatched (unidentified deposit already allocated/paid to Fund; s86(4) interest on a withdrawn investment) can only be completed, not discarded | LOW | follows from the ruling |
| #1926 review B | Unreadable statement text; capability read failure blames permissions; no Discard on step 1 of a resumed draft; discard dialog does not name the account; discard audit lacks former classifications; round-5 refusal could say "open New Reconciliation again" | LOW | UI polish |
| #1926 CodeRabbit | Draft lookup limited to the first page (1000 newer completed reconciliations); no retry after a failed next-draft read | LOW | |
| #1927 / #1928 reviews | Auto-match / exclude / unmatch have no draft check (stale tab can change matches; no money moves); after a re-point the left statement's matched lines stay matched (652C D-5); Javadoc "locks every line" wording; `draftAsAt` can silently no-op | LOW | |
| #1928 | Pre-change interest recorded with no draft: statement cannot be discarded/replaced; unmatch only after starting a reconciliation on it | LOW | no live tenants |
| #1919 (681B) | D-184 firm-edited legacy SoA template prints combined totals without naming accounts | by design | founder list |
| #1920 (682A) | F-682A-5 Section 35 without trust access shows "Something went wrong"; F-682A-6 interest rate 7.25 → 500; F-682A-7 export uses stale run settings; D-187 "Trust Account" column on R&P; D-199 " (2)" duplicate-label suffix (unratified wording) | LOW | founder list for wording |
| #1921 (682B) | XC-4 `claude-for-legal-sa` trust-reconciliation skill should call `list_trust_accounts` first (issues disabled on that repo) | LOW | sibling repo |
| #1922 (683A) | F-683A-1 `periodEnd=2026-02-29` answers for 28 Feb; OBS used one direct SQL update to backdate a close date (QA rule) | LOW | |
| #1923 (683B) | F-683B-1 list endpoints load full lists for summaries (perf) | LOW | |
| #1924 (684A) | F-684A-1 `evidenceShot` unbounded wait; F-684A-2 posting/reconciliation e2e helpers copied in three specs; re-seed unsupported after the two-accounts spec | LOW (tests) | |
| decisions log | D-37 help text after unticking "Set as primary"; D-118 first approval on a closed account (dual); D-120 approval notifications do not name the account | LOW | founder-ruled backlog |

## Attorney sign-off (release gates, not build blockers)
RG-1 (firm-wide monthly list, FD-1/FD-11, P-1, D-218 sentence) and RG-2 (close guard, multi-account statement layout and wording incl. D-166 relabel, CTS inclusion, D-45/D-46 discard wording) — open.
