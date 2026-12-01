# 678A OBS — PR #1914, head ec33ad147 (2026-12-01)

Fresh e2e mock-auth stack (`e2e-down.sh` + `e2e-up.sh` from the worktree, exit 0). Chromium through the Playwright library,
1280x720, node 20.11.1. Fixtures only through the UI and public APIs; psql read-only. Scripts and logs are in this folder:
`01-api` · `02-api-blockers` · `03-browser-1` · `04-api-zero` · `05-browser-2` · `06-demo` · `07-takeon` · `08-browser-3` · `09-no-primary` · `10-dark` · `11-plurals`
(run in that order on a fresh stack; `lib.mjs`, `browser.mjs` are helpers). Script checks: 173 of 177 printed PASS; the four FAIL lines are
**F-1** (12h), **F-2** (17g), **F-3** (20h) and an observer mistake (19a: the script expected B before E; both open on 2026-09-01, the id decides and E is first, as §20.3.1.7 says).
After its run, dead lines (a comment and an unused query) were removed from `08-browser-3.mjs`; 1b's "PASS" is the constraint text in `01-api.log`, read by eye.

| # | Check | Expected | Observed | Result | Artefact |
|---|---|---|---|---|---|
| 1 | V40 | applied; CHECK; unique index; old index gone; default false | Flyway 40 `true`; `chk_trust_account_primary_banking`; `uq_trust_accounts_one_primary … (is_primary) WHERE is_primary`; old index 0 rows; default `false` (also on a second tenant, 22c) | PASS | 01-api.log, 06-demo.log |
| 2 | Create | B not primary; 409 `PRIMARY_EXISTS`; investment primary 400 | exact titles / details / code; refused creates left no row | PASS | 01-api.log 2a–2d |
| 3 | Make primary | 200; one primary; audit | 200, `isPrimary`+`isDefault`; `1:Obs B Trust`; `trust_account.primary_changed` from A to B `reason user` | PASS | 01-api.log 3a–3c |
| 4 | Stale / null | 409 `PRIMARY_CHANGED` | stale, `null` and `{}` all 409 with the X3 title and detail; already primary 200 and no second audit row; investment 400; null accepted when there is no primary (12m) | PASS | 01-api.log 4a–4h, 09 |
| 5 | Close blocked | CLIENT_BALANCES + CASHBOOK name the client; PENDING_APPROVALS | all **six** kinds reached by product flows, fixed order; 409 `CLOSE_BLOCKED` body blockers = close-check blockers; account stays ACTIVE | PASS | 01-api.log 5a–5g, 02 5i–5o |
| 5h | Two clients + / − | both named, cashbook zero | **not reachable**: the reversal that would put a client in debit is refused at approval ("Insufficient trust balance …") | DEFERRED (guard test `offsettingClientBalances_areRefused_namingBothClients`) | 02-api-blockers.log |
| 6 | Close at zero | 200; promotes; audit | B, E, T (taken on), F, A closed at zero; A → F promoted by API; `closed` (`was_primary`) and `primary_changed` (`closed_previous_primary`) rows | PASS | 04, 05, 09 logs |
| 7 | Successor | 409 `PRIMARY_NEEDS_SUCCESSOR` | exact title / detail; `activeBankingAccounts` 3 | PASS | 04-api-zero.log 7a–7b |
| 8 | List | order; one `isDefault`; last4 | ACTIVE only by default; closed last with `includeClosed`; one `isDefault` in each; none with no open banking account; first open banking account when no primary | PASS | 05 8a–8d, 09 8e |
| 9 | openedDate (API) | future / first entry / take-on refused; valid accepted | three X3 sentences exact under "Cannot update trust account"; = first entry and earlier accepted; audit `opened_date_from/to` | PASS | 01 9a–9g, 07 9h–9j |
| 10 | Permissions | Carol 403, no session 401, unknown 404 | 403 / 401 / 404 on make-primary, close-check, close, PUT; Carol create 403; Bob close-check 200; another tenant's id 404 on five routes | PASS | 01 10a–10f, 06 22d |
| 11 | Closed account | posting refused | 400 "Cannot record deposit" / "Cannot record payment", "Trust account is closed"; edit, close, close-check, make-primary of it 400 with the exact texts | PASS | 05 11a–11f |
| 12 | Stale tab (Alice + Bob) | refused, list re-read, second confirm works | refused with "Someone else changed the primary trust account. Reload to see the current primary."; the open dialog then names B; second confirm → C primary; DB as expected | PASS (behaviour) | 02, 03 png; 03 log |
| 12h | Stale message | X3 **title** "The primary account has changed" | @ec33ad147: **not on screen** (0 occurrences); only the detail is shown. @b091a2359: title and detail on screen | FAIL F-1 @ec33ad147 → **PASS** re-observed @b091a2359 | 03-stale-primary-bob.png, 24-stale-primary-title.png |
| 13 | Edit | bounds inline; name persists; FD-12 | three sentences inline (future, first entry, take-on); rename after reload and in DB; duplicate warning (case / spaces ignored), save stays enabled | PASS | 06, 07, 08, 20 png |
| 14 | Close refused | blockers with names | six texts verbatim, no close button; a deposit landing after the check → refused on confirm and blockers shown; plurals and "and 2 more" verbatim | PASS | 05, 15, 23 png |
| 15 | Close at zero | body, warning, toast, closed row | body / button / warning exact; toast "Mathebula & Partners Trust Account · ••••6789 is now the primary account."; none when not primary or no other; closed row last, "Closed on 1 Dec 2026", no buttons, toggle off by default and hidden with no closed account | PASS | 13, 14, 16, 17 png |
| 16 | Successor dialog | X3 title and text | exact, no close button | PASS | 04 png |
| 17 | Create dialog | unticked / ticked + help / absent | exact; unticking is honoured (no primary); SECTION_86 keeps the box | PASS | 09, 10, 18 png |
| 17g | Duplicate primary | X3 **title** "This firm already has a primary trust account" | **not on screen** (0 occurrences); only 'Create the account without "Set as primary", then use Make primary on it.' @b091a2359: title and detail on screen | FAIL F-2 @ec33ad147 → **PASS** re-observed @b091a2359 | 11, 25 png |
| 18 | Carol | no actions | "You don't have access to Trust accounting — showing Rates instead."; no list, no Add, no actions | PASS | 12 png |
| 19 | X3 strings, verbatim | this screen | all equal except F-1, F-2 (titles only). "Investment accounts can't be primary." and "A closed account can't be primary." have no UI path (API exact). Type badges are not on this screen (§20.6.2 switcher, 679A) | PASS except F-1, F-2 | logs |
| 20 | Dialogs fit | footer in the viewport | edit, close (all states), make-primary fit. **Create dialog: footer at y 730–766 of 720 on opening**; reachable by scrolling the dialog (20k). Same classes and same fields on `main`, so **pre-existing** by diff (main not rendered) | **FAIL F-3 (pre-existing)** | 09, 21 png |
| 20z | Console | none | no hydration warning, no page error, no HTTP ≥ 400. One "failed to fetch userinfo" in run 03 (the script left the dashboard mid-fetch); not repeated when the page settles (18b) | PASS | 03/05/08/09-console.log |
| 21 | Backend log | no ERROR / 500 / stack trace | 0 ERROR, 0 entries with an exception; WARN = fonts, boot, the 401/403 probes | PASS | backend-log-figures.txt |
| 22 | Demo profile | boots with its SECTION_86 primary | second org + PILOT + demo reseed ×2 (platform-admin endpoints): 200 / 200, one SECTION_86 primary; the second reseed's account is not primary | PASS | 06-demo.log |
| 22k | `POST /demo/provision` | 200 | 400 "Keycloak not configured" — this stack has no Keycloak | DEFERRED | 06-demo.log |
| — | Dark mode glance | legible | legible; destructive Close legible | PASS | 19 png |

## Observations (not failures)
- O-1 "Complete or discard it first." — a draft reconciliation cannot be discarded: no endpoint or button; discarding its statement is refused (400 "The draft reconciliation to 30 September 2026 uses this statement. Continue …"). X3 text as ruled; an unbalanced draft can only be completed or continued (02 log, last call).
- O-2 Two investments in one account read "Standard Bank · ••••4444, Standard Bank · ••••4444" (D-5: no reference) — 23 png.
- O-3 With no open banking account the trust dashboard opens on the investment account and Transactions says "No trust accounts have been set up yet." (679A scope) — 05 log 15s.
- O-4 After the stale refusal the dialog already shows the new primary but still says "Reload to see the current primary." (D-38).
- O-5 Help text after unticking still says "This account will become the primary." (D-37) — 09 log.
- O-6 At 1280 the action column wraps under a long account name (Mathebula row), so rows differ in layout — 14, 17 png.
- O-7 Each demo reseed adds another demo trust account (F-678A-3, known).

## Re-observation @b091a2359 (2026-12-01)

`e2e-rebuild.sh frontend` from the worktree (exit 0; the frontend container was recreated at 09:40:06Z, backend and data unchanged, so the
data is the run above's). `12-reobserve.mjs`, Chromium through the Playwright library: 11 of 11 PASS, no console error and no HTTP >= 400
(`12-reobserve.log`). After the run an unused import line was removed from the script. Two fixture accounts were created through the API.

| # | Check | Observed | Result | Artefact |
|---|---|---|---|---|
| 12h (F-1) | Alice moves the primary, Bob's stale tab confirms | alert reads "The primary account has changed" / "Someone else changed the primary trust account. Reload to see the current primary."; `role="alert"`; title once on screen; footer in the viewport; DB unchanged by the refusal | **PASS** | 24-stale-primary-title.png |
| 12k | Second confirm | dialog names the new primary; confirm closes it; DB primary = Bob's account | **PASS** | 12-reobserve.log R8 |
| 17g (F-2) | Create with "Set as primary" while a primary exists | alert reads "This firm already has a primary trust account" / 'Create the account without "Set as primary", then use Make primary on it.'; no row created, primary unchanged | **PASS** | 25-create-duplicate-primary-title.png |

19 is then PASS for every X3 string that has a path on this screen. F-3 is unchanged (`found.md` F-678A-8).
