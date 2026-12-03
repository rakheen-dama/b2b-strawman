# FU-95-6 — D-130 / F-681A-1: no client postings on an investment trust account

Code head `7a1345f10` (branch `fix/trust-no-client-postings-on-investment-account`). Times are UTC, 2026-12-03.

| File | What |
|---|---|
| `red.txt` | Red run: the new `InvestmentAccountClientPostingIntegrationTest` (and its two fixture helpers) on main's service code. 9 tests, 4 failures. A client deposit on an INVESTMENT account (both bases) answers 201 `RECORDED`; a payment on it answers 201 `AWAITING_APPROVAL`; a payment raised there earlier is refused only as "Insufficient trust balance" (it would post if the client had stray money there). The other 5 (valid flows, stray-deposit reversal, closed-first order) already pass on main. |
| `green.txt` | The same class after the fix: 9/9. |
| `backend-verify.txt` | Full `bash scripts/verify.sh`: 8775 / 0 / 55, BUILD SUCCESS, 994 reports (main baseline 8766 / 0 / 55, 993 reports; +9 = the new class). |
| `e2e-gates.txt` | `test:e2e:legal-depth-ii` 40 passed / 4 skipped, `test:e2e:take-on` 17 passed, `test:e2e:exit-month` 16 passed — each on a fresh stack built from this branch. |
| `obs/obs.mjs`, `obs/obs.txt` | OBS on a fresh stack: 13/13 PASS. |

Inner loop before the full verify (`trustaccounting/**`, `takeon/**`, `architecture/**`, `legal/statement/**`, `WireVocabularyContractTest`, `McpToolContractTest`): 1865 / 0 / 0 / 29 skipped.

## OBS (`obs/`, exits non-zero on a failed check)

Fixtures went in through the public API only (mock IDP token, `Idempotency-Key`, the JSON the trust dialogs send). psql was read-only.

- Two clients each get R10 000 on the seeded primary GENERAL account (201, `RECORDED`): banking deposits are unchanged.
- A new s86(4) INVESTMENT account. Deposit, payment, refund, client-to-client transfer and fee transfer posted to it: each 400, with the title and detail in the PR body.
  - The fee transfer names a fee note that does not exist on this stack. The account-type rule answers before the fee note is read.
- psql: the investment account's rows, cashbook, CLIENT and CLIENT_INVESTMENT ledgers read `0 | 0 | 0 | 0` before and after. No row carries a refused reference.
- A s86(4) placement of R4 000 from the banking account into the same investment account: 201, approved by Bob (200, `APPROVED`). The account then holds one `INV_RECEIVE` row on `CLIENT_INVESTMENT`: `1 | 4000.00 | 0 | 4000.00`.
- The backend log has 0 ERROR lines.

Not observed on a stack: approval of a request raised on an investment account before this rule, and the reversal of a stray deposit from before it. Neither can be created through the API any more. Both are covered by the integration test, which uses fixture rows written past the service.
