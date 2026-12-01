# 679A OBS — PR #1915, head 74755f26a (2026-12-01)

Fresh e2e mock-auth stack (`e2e-down.sh` + `e2e-up.sh` from the worktree, exit 0; left up). Chromium through the Playwright library, node 20.11.1.
Fixtures only through the UI and public APIs (incl. `POST /internal/orgs/provision`); psql read-only. Two further organisations were opened in the
browser with the mock IDP's own token. Scripts and logs: `01` … `12` (run in that order on a fresh stack; `lib.mjs`, `browser.mjs` helpers; `*-console.log`).

Script checks: 231 of 238 printed PASS. The seven FAIL lines: four observer mistakes (8k keys sent before the list was open, passes in 05; 13b guessed
header names, the screen has no Funding account column; "10 carol" see check 10; 21.1e substring match on the page description, passes as p10) and
F-1 (twice), F-2.

Accounts: A = Mathebula & Partners Trust Account ····6789 (seeded primary) · B = Obs B Trust ····2222 (created in Settings) · I3 / I4 investment
(86(3) / 86(4)) · X, Y closed · S = Obs S Section 86 ····8686 · foreign = ForeignFirm Trust in `obs-foreign-679a`.

| # | Check | Observed | Result | Artefact |
|---|---|---|---|---|
| 0 | One account: no switcher, toggle or notice; plain Place; no "1 of N" at home | all absent; chip on A | PASS | 01 log |
| 1 | Dashboard without `?account=` | opens on A, URL not rewritten, combobox named "Trust account"; options `A General Primary`, `B General` (closed and investment absent) | PASS | 04 log 1a–1d, 01 png |
| 2 | Switch A → B, figures | A: cashbook = creditors R99 272,00, pending 5, not reconciled. B: R39 287,00 = R39 287,00, pending 7, draft to 31 Oct. Tiles, 12-month trend table (cashbook and creditors), newest 10 transactions = psql and = `GET trust-position?accountId=`. B after more placements: pending 21 = psql (12 y3) | PASS | 04 log 1.*, 2.*; 01, 03 png |
| 2s | "Statements figures" | the dashboard has no statement figure (nothing to pass); the Reconciliation tile is compared instead | n/a | 04 log |
| 3 | URL, reload, new tab, history | `?account=<B>`; reload, new tab; Client Ledgers / sidebar and back, forward restore B; `replace`: back leaves to the page before (D-53); current value does nothing; three switches in a row: last wins | PASS | 04 3a–3j, 10 p6–p7 |
| 3k | Keyboard | Enter / Down / Enter and typeahead switch; focus stays on the trigger | PASS | 05 log |
| 4 | Links from B | Client Ledgers, Record Transaction, View all carry `account=<B>`; after a fallback they carry the account shown | PASS | 04 4a, 6a3 |
| 5 | Integrity links | flags on B (bank statement, Fund creditor, unidentified deposit) and on I4 carry the flagged account; all open (200); label with last four | PASS | 04 5a, 10 p8, 04 png |
| 5i | Investment flag → `investments?account=all`; client flag | not reachable by product flows (the ledgers always agree) | DEFERRED (vitest) | — |
| 6 | `?account=` random, foreign, I4, `all`, garbage, 1500 chars, array garbage+B | default A + "That trust account isn't available here. Showing Mathebula & Partners Trust Account · ••••6789." verbatim, `role=status`; array A/B: first wins; empty: no notice. Foreign: nothing of it in any response; both dashboard endpoints 404 | PASS | 04 6a–6i, 05 png |
| 7 | Closed X | "Obs X Closed · ••••7777 is closed. Its history is read-only."; Closed badge; no Record Transaction; figures and trend = psql; listed | PASS | 04 7*, 06 png |
| 8 | Toggle | `closed=1`, X and Closed badge listed; off again; switch keeps it; one open + one closed: toggle without select (D-47) | PASS | 04 8a–8f, 08 21.3; 07, 19 png |
| 9 | No full account number | dashboard (A, B, I3, I4, X) and home (A, B, S, I3, I4): in none of the HTML / RSC / JSON responses. Investments: A, B, X none; I3, I4 (Alice) only in `investmentAccounts` of the Place dialog — pre-existing (XC-2); Carol: none at all | PASS | 04 9, 06 9, 07 20d, 10 p9 |
| 10 | Home | Alice, Bob: chip A, "1 of 2 trust accounts · Open the trust dashboard to switch" (I3, I4 not counted) → `/trust-accounting?account=<A>`; no switcher; awaiting approval = API. Carol: widget absent by design (`firmView`, `lib/dashboard-home.ts:141`, not in the diff) | PASS | 07 10*, 14, 15 png |
| 11 | B primary (Settings UI) | home (Alice, Bob), dashboard, both endpoints → B; the A link still opens A | PASS | 07 11a–11f |
| 12 | SECTION_86 primary S (created in UI) | position and trend without id → S, one `isDefault`; dashboard, Investments, home S, "1 of 3", badge "Section 86"; A restored. Explicit CLOSED / INVESTMENT id 200, unknown 404; investment-only firm 404 "No trust account" / "No open trust banking account has been configured" | PASS | 07 12a–12g, 08 21.1f–21.2c, 17 png |
| 13 | Investments default | A, its 12 rows | PASS | 06 13a |
| 14 | All | 25 rows from A and B in one list over two pages, no repeats, order = psql `deposit_date desc, id`; repeated with 41 rows / 11 shared dates; Funding account cell = psql on every row; pager keeps account, closed, basis; basis filter drops page; back / forward / reload | PASS | 06 14*, 10 p3–p4; 08, 09 png |
| 15 | B only | B's rows only, no Funding column; from page 2 the page is dropped; per-account pager (27 rows) keeps `account=<B>`; back to All | PASS | 06 15*, 10 p1–p2, 10 png |
| 16 | Place in All | menu "Trust account": A, B only; B chosen → DB row on B (86(3) and 86(4)); A after B → row on A; forms not shared | PASS | 06 16a–16f; 12, 13 png |
| 17 | Place, single | plain button; A default, B, and B after a switch: DB row on the account in view | PASS | 06 17a–17d |
| 18 | Closed on Investments | X: notice, no Place. Y (closed, funded a withdrawn investment): row listed, no Actions column; in All its label is shown | PASS (F-3) | 06 18*, 12 log, 11 png |
| 19 | Investments notices | I4, foreign, garbage, `ALL`: exact notice, A's rows | PASS | 06 19a–19e |
| 20 | Carol | reads both screens, switches; no Place, no Actions; place 403. Without VIEW_TRUST (custom role, restored): home widget absent, dashboard "Unable to load …" (as before), Investments 404, five APIs 403; no session 401 | PASS | 07 20a–20j, 16 png |
| 21 | No open banking account | never any, investment-only, closed-only: title and body verbatim, link to Settings, Add Account; Investments text only; no notice; closed history reachable; home widget absent | PASS | 08 log, 10 p10; 18, 20 png |
| 22 | 1280 / 390, light / dark | no sideways page scroll on five screens; trigger and dropdown inside the viewport; nine columns fit at 1280 (table 918 px, sticky Actions), scroll inside the frame at 390 (766 in 308); measured text contrast 4.5–20 | PASS except F-1 | 09 log, 21–25 png |
| 23 | Console / logs | no console error, hydration warning or HTTP >= 400 except Carol's expected 404; backend 0 ERROR; frontend log one caught 403 (Carol without VIEW_TRUST) | PASS | *-console.log, backend-log-figures.txt |

## Defects
- **F-1 LOW** 390 px, an account name with one very long unbroken word: the option's text runs past the dropdown's right edge and pushes its badge out of sight (02 png). Ordinary long names wrap. `TrustAccountSwitcher.tsx` (no `break-words` / `min-w-0` on the option text).
- **F-2 LOW** Investments with a repeated param (`?account=all&account=<B>`): the page shows All, but Next goes to `?page=1` without `account`, so page 2 is the default account ("14 investments found", "No investments yet …", no notice). `searchParamsToQuery` drops arrays (`investments/page.tsx`, `query=`). Hand-typed URL only (11 log).
- **F-3 LOW** A closed account with no investments says "No investments yet. Place one to get started." under "Its history is read-only." (11 png); same text past the last page (D-64: "Page 100 of 2", "25 investments found"). `investments/page.tsx` `empty`.

## Observations
- O-1 pre-existing: a highlighted Select option in dark mode is white on teal, about 2.3:1 (21 png); `components/ui/select.tsx`, not in the diff.
- O-2 The Place dialog in All says "from this account" without naming it (D-54, 679B) — 13 png.
- O-3 An upper-case UUID of B in the URL is "not available" (the match is case-sensitive) — 04 6j.
- O-4 Home skeleton 248 px (`dashboard/loading.tsx:31`); the widget with chip and line is 282 px at 1280, 318 px at 390.
- O-5 Carol (no MANAGE_TRUST) sees Record Transaction on the dashboard, as before.
- O-6 `reconciliation`, `client-ledgers`, `transactions`, `other-creditors` carry `?account=` and ignore it until 679B (F-679A-2).
