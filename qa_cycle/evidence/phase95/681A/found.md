# 681A found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| F-681A-1 | Hypothesis (by reading, not reproduced): a CLIENT deposit on an INVESTMENT account is refused nowhere (`postDeposit` checks only CLOSED; no database check). Such money is listed and counted, never offered by the chooser, and its row has no ledger link (A-8) | `TrustTransactionService.postDeposit` | LOW, hypothesis, pre-existing |
| F-681A-2 | A VIEW_TRUST member who cannot see a client's matters sees the client's total (XC-6, kept and named; matter reads keep the matter's visibility) | `GET /api/clients/{clientId}/trust-balances` | note |
| F-681A-3 | `fetchTrustAccounts` still returns full account numbers to the browser (XC-2); nothing new carries one | `TrustAccountResponse` | note, pre-existing |
| F-681A-4 | The fee transfer dialog on the tab still asks for a client id and a fee note id, although the tab knows the client (A-30) | `RecordFeeTransferDialog` | LOW, pre-existing |
| F-681A-5 | The client and matter lists' trust columns stay general money only (FD-3); they can now differ from the tab of the same client by the invested amount | list columns | note, ruled |
| F-681A-6 | The client page's and the matter page's `showQuickActions` (`isAdmin`, `canManage`) are not the server's rule (MANAGE_TRUST); the card now asks for both (A-10), so a MANAGE_TRUST member who is neither admin nor lead still has no buttons, as before | pages | LOW, pre-existing |
| F-681A-7 | "Last transaction" is formatted with `new Date("YYYY-MM-DD").toLocaleDateString`, so a browser west of UTC shows the day before | `TrustBalanceCard` | LOW, pre-existing |
| F-681A-8 | A matter row of a closed account has no "Closed" badge: `MatterAccountBalance` carries no status (A-24) | §20.4.4 | note |
| F-681A-9 | After a posting the chosen account stays, but a default that moves because of the posting moves the preselected account (A-11) | `TrustBalanceCard` | note, as specified |
| F-681A-10 | Docs to amend at close-out: §20.3.4.1 (`asAt` default is undated, A-2), §20.3.4.2 and §20.4.4 (`clientId` / `clientName` / `matterId`, A-1; no order in the SQL, A-5), §20.3.6 (`read` is unfiltered and returns `AccountActivity`, A-3), §20.5.2 (headline without "across N accounts", A-16), X1 (MANAGE_TRUST and the page's own gate, A-10), X4 (the one-row breakdown stays, A-14), ADR-407 ("read") | architecture docs | note |

Closed here: F-679B-30 (the scan's chain is wider; two new samples) and F-679A-2 (the last two primary-or-first fallbacks are gone, the allow-list is empty).

Brief against the code: the brief's derivation restores an earlier pick when the first client is chosen again; A-13 says a client change resets it, so client and account are one state (D-159). `TestTrustFirm` provisions without a country, so the firms of the new backend classes are in USD; ZAR stays pinned by `MatterTrustBalanceEndpointTest`. The REPEATABLE_READ isolation itself is not observable in a test of this kind (as 680A). Vitest counts above the baseline: 4 files, 84 cases.
