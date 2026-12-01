# 679B OBS round 2 — PR #1916, head fe882bb0f07f4e03e8bd27b09a914db1ed87643c (2026-12-01)

Fresh e2e mock-auth stack of this head (built by the orchestrator, left up). Chromium through the Playwright library, node 20.11.1. Fixtures through the UI and public
APIs (incl. `POST /internal/orgs/provision`); psql read-only. `r01`, `r02` = round 1's 01, 02; helpers `../lib.mjs`, `../browser.mjs`, `../common.mjs`. Run in order r01 … r10.

Script checks: 311 PASS, 14 FAIL of 325. FAIL lines: four `pill … field` (r03) are G-1. The other ten are observer mistakes: three r03 keyboard lines (Enter 0 ms after
the letter; control in r03b: the same keys with nothing typed also stay on B, with 60 ms they switch), three r04 `date` (the statement's date field was used; redone in
r10), one r05 `pill` (key order only, same values), two r06 (absolute request counts; the wizard's own start-up reads were counted), one r08 (a wrong expected blocker:
the withdrawal needed no approval, the close was refused all the same). r03 stopped at an observer error after its "Back" line and went on in r03b; r03's console was
not printed (its pill, date and half-an-id cases: r03b, r10). `R7 place pre` proves nothing (compares the chip with itself; the value seen is "All banking accounts").

A = Mathebula ····6789 (primary), B = Obs B ····2222, C = Obs C ····7777 closed, D = Obs D ····6161 (closed in r08), I4 86(4) investment account.

| # | Observed | Result | Artefact |
|---|---|---|---|
| R1 | Client ID and Matter ID on B, A chosen 138 to 262 ms after the last character: ends on A with A delayed 2.5 s, A 0.7 s, normal, B delayed, both delayed; mouse, typed key by key, keyboard (focus + Enter + letter + Enter; real Shift+Tab). Rows = psql under the URL; the fields show what the URL filters by (the id goes along to A if B's filtered page came first, else it is dropped, field empty). Tab / click elsewhere: request after 2–27 ms, one only, none after 500 ms. Waiting: one request at 507–509 ms, nothing on leaving later. Clearing works. Back with text pending: A stands | PASS | r03, r03b, r04 logs |
| R1 pill | Type pill (or a date) within 500 ms after typing: type applied, B kept, rows = psql of the URL, but the typed id is not applied and stays in the field | FAIL, LOW G-1 | r03, r10 logs, r03 png |
| R2 | Not reachable on the stack itself. Same frontend image as a second container (3011, removed) behind a proxy answering only `GET /api/trust-accounts` with 503: client ledgers error card, pill and search form keep B (also repeated `account`, `closed=1&closed=0`), the retry opens B; wizard card and its back link on B; other screens no buttons. With 401: sign-in page (session expired), not the card | PASS (injected fault) | r05 log, png |
| R3 | `closed=1&closed=0`, `closed=1`, none: every filter and pager link, clicked pager, status pill, date, client ID, non-zero pill, search form on transactions / ledgers / card keep account and closed=1; toggle on. `closed=0&closed=1`: toggle off, no closed on links (first wins) | PASS | r04, r10 logs |
| R4 | Held investment on D: close 409 CLOSE_BLOCKED, INVESTMENTS_HELD the only blocker; D closed later shows no Withdraw on its withdrawn row, B's row has it. The gate itself: real data DEFERRED (the guard does not let it exist); simulated (proxy rewrites B's status in the accounts answer): no Withdraw on B's ACTIVE row, A's row keeps it; B in view: no action | DEFERRED on real data; simulated PASS | r08, r09 logs, png |
| R5 | Question verbatim on: step 2; step 1 during a 5 s upload; step 1 with a landed statement; steps 3, 4. Cancel keeps account, URL, step, period, trigger, and the finished upload becomes this wizard's statement. OK (mouse, keyboard): B, step 1, empty; import on A only, one request, nothing on B. No question: step 1 with nothing, step 2 then Back, after a refused, late-refused, aborted or duplicate-cancelled upload, the closed toggle | PASS | r06 log |
| R6 | B: October (upload, match 2 of 3, one recorded, calculated R 59 726,78 three ways, completed) and November (23 of 23, Done). After each step, step and account kept. History on B, A's history and rows unchanged; Back (step 1), locked list, list's back link, Done carry B; a switch after completion asks nothing | PASS | r07 log, png |
| R7 | Deposit on B, payment on A (approved), place in All from B and from D, allocation on B, withdraw in All: line exact, row on the named account, no other banking account changed | PASS | r08 log, png |
| R8 | Ledger search (button and Enter) and non-zero pill keep B; X3 transactions (3 URLs), ledgers, wizard: 0 visible buttons, no filters, no console line; closed C on six screens and Investments: notice, chip, no write | PASS | r04 log, png |
| R9 | `new?account=C` (also `closed=1&closed=0`): header, notice, back link to C, C's history opens | PASS | r04 log, png |
| R10 | r04 (Alice, X3), r06, r07, r08, r09, r10: no console error, warning, page error or request >= 400 (r06's single line is the request the script aborted). r03b: 4 page errors `Cannot read properties of null (reading 'focus')`, as many as control runs with 0 ms keys (G-3). r05: the 404 of the card under the injected fault. Backend ERROR 0; frontend start-up lines only. r03's console: not observed | PASS with G-3 | logs, log-figures.txt |

## Findings
- **G-1 LOW, new with this fix** Transactions: type or paste a Client / Matter ID and click a type pill within 500 ms (seen at 0, 100, 300 ms). Leaving the field sends the id, the pill's
  link (made before) then replaces it: URL `type=DEPOSIT` without `customerId`, all 50 deposits of B listed, the field still shows Beta's id (Beta has one). Leaving the field
  again does not apply it; a reload empties it. After 900 ms both apply. The same with a date right after typing (B, all rows, id still in the field) and with Client ID → Tab →
  Matter ID inside the same moment (only the matter applies). Read in the code, not run: before, the pending timer fired last and applied the id without the type, so the field was true.
- **G-2 LOW, what is left of F-1** choose A (slow), and while B's page is still there type into its Client ID: 500 ms later the filter goes out for B and the switch is undone (chip, URL B; nothing posts). r03b
- **G-3 note** Enter pressed 0 ms after the list opened and a letter was typed: the choice stays on the current account and Radix's Select throws the page error above. Also without any filter text (the control).
- **G-4 note** half an id ("abc") and then the switch: A opens with `customerId=abc` and "Unable to load transactions", the text in the field, the filters usable. r03b
- **G-5 note, pre-existing** with the accounts read failing the ledger card is "Page not found" (`catch → notFound()`, c16cadb38 the same). Seen, origin not checked: the expired session's `returnTo` is `/dashboard`.

## After the G-1 fix: r11, on fd09cad65 (frontend rebuilt, same fixtures)

The filters no longer send on leaving the field; a switch drops what is waiting. r03 and r03b run again by the orchestrator
(`r11-r03-typing-switch.mjs`, `r11-r03b-typing-switch.mjs`; only log and screenshot names differ).

| | Result |
|---|---|
| r11-r03b (keyboard, 16 timings; pill, date) | 38/38 |
| r11-r03 | 78 PASS, 8 FAIL, then the known stop on the collapsed sidebar (last block, covered by r03b) |
| F-1, mouse and paste, every delay, both fields | PASS: ends on A, nothing undone |
| G-1, pill right after typing, normal speed | PASS: the field shows what the URL filters by |

The 8 FAIL lines: 4 "leaves at once" expectations of the replaced behaviour (now one request at 502–508 ms, as on main);
2 keyboard lines with Enter 0 ms after the letter (G-3, observer timing; r03b has them at 60 ms, PASS);
2 "pill, B delayed 2.5 s": the timer's request replaces the pill's that is still loading, so the id applies and the type does not.
URL, pills, field and rows agree. Same as on main from reading its code (timer with the query on screen); LOW, F-679B-29.
