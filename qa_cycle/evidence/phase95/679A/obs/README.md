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

# Round 2 (412c1b370)

2026-12-01. Same stack and data; `backend` and `frontend` rebuilt from this worktree at 412c1b370 (`e2e-rebuild.sh`, exit 0, 13:44 SAST). The rebuild kept
the data (42 investments before and after). Chromium through the Playwright library, node 20.11.1. Fixtures through the UI and public API only, psql
read-only. Scripts and logs `13` … `18` (reusing `lib.mjs`, `browser.mjs`). Script checks, final runs: 131 of 133 PASS; the two FAIL lines are R2-1 and R2-2.
Scripts 14 and 15 were each run again after an error in the script (a regex without the no-break space; a locator that matched two dialogs), so their first
runs left three more reversed interest entries and one more R77 deposit on A in the data.

| # | Check | Observed | Result | Artefact |
|---|---|---|---|---|
| a | Place dialog and Back (D-69) | B, sidebar Investments (client navigation, 0 document loads) to A, dialog filled on A, Back: URL and chip B, 0 dialogs, no scroll lock / overlay / aria-hidden left; the form on B is new; row on B (`8c9f20f8…`), the abandoned form posted nothing. Forward: A, closed, row on A. Also All / A both ways | PASS | 13 log, 27 png |
| a′ | A placement already sent, answer held 4 s, Back meanwhile | B in view, dialog closed, one POST, one row on A, not in B's list; the next Place on B is on B | PASS | 13 a11–a13 |
| b | Interest entries in All (Absa, 86(4), funded from B) | interest posted through the UI (gross 20, 10, 30). After each reversal the register refreshed (R 60 → 40 → 30) with the same dialog node still open; a second entry reversed without reopening; Close works. B alone: 30 → 0, still open | PASS | 14 log, 28 png |
| c | Record Transaction (D-65) | A (with and without the param) 1, to `transactions?account=<A>`; B, S (open), X, Y (closed) 0; A → B → A by the switcher 1, 0, 1; from A a deposit of R77 through the UI is on A. Carol: A 1, B and X 0 | PASS | 15 c*, 29 png |
| d | Register over 100 rows | 110 placed (total 156: A 46, B 109, Y 1; 20 shared dates). All: 100 + 56, order = psql `deposit_date desc, id`, 156 distinct, Funding cell = psql on every row; reload, back, forward, Previous. B: 100 + 9, order = psql | PASS | 16 d1, d3 |
| d′ | Switch, pager, filter | All page 2 → B and B page 2 → A drop `page`; Next keeps `account=all` / B and the basis; the basis filter drops `page` | PASS | 16 d2, d3d, d6 |
| d″ | Past the end (D-64) | 307 then 200 to the last page: all (`page=99`, `page=2`) → `page=1`, 56 rows; B → 9; B + closed + 86(3) keeps all three params, 7 rows; B + 86(4) → `page=0`, 2 rows; A, no account → `page=0&account=<A>`, 46 rows | PASS (R2-3) | 16 d4 |
| d‴ | Repeated account (F-2) | `?account=all&account=<B>`: Next is `?account=all&page=1`, All's page 2. B first: stays on B | PASS | 16 d5 |
| d⁗ | Maturing highlight | All page 1: `R2 B 060`, page 2: `Absa`; B: both; = psql (ACTIVE, matures within 30 days) on each page; amber row | PASS | 16 d7, 33 png |
| e | Empty register (D-67) | X closed (also `page=99`), Carol on S and X: "No investments found.", no Place; Alice on S (open, none): "No investments yet. Place one to get started.", one Place | PASS | 15 e*, 30 png |
| f | 390 px, long unbroken name in the dropdown | list 10–380 in 390, options 15–375, the name wraps in four lines, "General" at 276–343 visible; light, dark, dashboard, Investments; 1280 as well | PASS | 17 f*, 36 png |
| f2 | The same name in view (outside the dropdown) | dashboard at 390: the page scrolls sideways (483) | FAIL, LOW R2-1 | 18 f2, 37 png |
| f3 | Place menu at 390, long names | menu 752 px wide in 390 | FAIL, LOW R2-2 | 18 f3, 38 png |
| g | Header, dashboard and Investments, 1280 + 390 | no account: no toolbar row; one account: chip only (22 px); one + investment account: same; closed only: toggle only (18 px), with `closed=1` select and toggle; closed in view: chip, Closed, select, toggle; several: chip and switcher. No empty row, 32 px to the next block everywhere, no sideways scroll | PASS | 17 g*, 34 png |
| h | Balance trend | 200 and every month = psql (cashbook and creditors, 12 and 24 months): no id = A (99 426 = 99 426), A, B (38 987 = 38 987), X (0), Y (400 in Nov, 0 in Dec), S, I3; unknown 404; months 0 / 25 400; 24 requests at once all 200; screen table A, B, X = psql | PASS | 15 h* |
| h′ | Home widget | Alice, Bob: chip A, R 99 426,00 twice, awaiting 9 = psql, "1 of 3 trust accounts · Open the trust dashboard to switch" → `?account=<A>`, no switcher | PASS | 15 h home, 31 png |
| i | Console / logs | scripts 13–18: no console error or warning, page error, hydration error or HTTP >= 400; backend 0 ERROR (8 WARN, all at start-up); frontend log start-up lines only | PASS | 13–18-console.log, backend-log-figures-r2.txt |

F-1 (in the dropdown), F-2 and F-3 of round 1 are fixed as observed above.

## Defects, round 2
- **R2-1 LOW** 390 px, a name with a 70-character unbroken word in view: the chip cuts the name and part of the masked last four (`TrustAccountChip.tsx`, the Badge has no `wrap-anywhere`), and the Trust Balance hint "… cashbook balance" runs out of its card, so the dashboard scrolls sideways to 483 px (`trust-accounting/page.tsx:104`; that line is as before 679A). Investments: no sideways scroll.
- **R2-2 LOW** 390 px, All: the Place menu does not wrap. A label over about 52 characters runs off the screen with its last four (752 px for the 95-character name, ordinary words). Two accounts that share the first 50 characters cannot be told apart there, and the dialog does not name the account (D-54, O-2, 679B). The seeded 45-character label fits (331 px). `InvestmentPageClient.tsx:94` (no max width).
- **R2-3 LOW** `?account=<unavailable>&page=99`: the redirect writes `account=<A>`, so the "isn't available here" notice is not shown. Hand-typed only. `investments/page.tsx`, the `redirect`.

## Observations, round 2
- O-7 A basis filter with no rows on an account that has investments says "No investments yet. Place one to get started." (as before 679A).
