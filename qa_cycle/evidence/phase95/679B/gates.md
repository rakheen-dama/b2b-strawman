# 679B gates (builder, 2026-12-01)

First part: the builder's head 9794c52d3. Then: after the review, OBS and CodeRabbit fixes (PR #1916). **The last section, "Final gates", replaces every figure and DEFERRED above it.**

Node v20.11.1, `rm -rf .next` first, each command in full. Run on the code of this branch's head; only `gates.md` was written after it.

| Gate | Baseline (679A) | 679B |
|---|---|---|
| Red first | — | 136 of 274 failed in the 12 new or re-pinned files on c16cadb38 (`red-679B.txt`); the scan red on exactly the six pages |
| `pnpm lint` | 0 errors, 74 warnings | exit 0; 0 errors, 74 warnings |
| `pnpm typecheck` | 0 | exit 0 |
| `pnpm format:check` | 0 | exit 0 |
| `pnpm test` (full) | 576 files; 5959 passed, 2 skipped | exit 0; 582 files; 6123 passed, 2 skipped |
| `pnpm build` | 0 | exit 0 |
| Backend | — | not run: no backend file in the diff |
| OBS (679.14) | — | run on 9794c52d3 by the OBS agent: `obs/README.md` (968 of 983 script checks, F-1 to F-8). The fixes were observed in round 2 and r11 (see "Final gates") |
| E2E-LEGAL + take-on | 105 / 40 + 4 / 16 / 17 | not run here; see "Final gates" |

Commits 1 and 2 typecheck on their own. The dialog-line assertions of the `*-accounts` files are green from commit 2 (7 cases red at commit 1), everything from commit 3.

## Mutations
One product line broken at a time, the named file run, the line restored (30 of 30 red).

| Mutation | Result | Failing cases | First |
|---|---|---|---|
| M1 TransactionActions not keyed | RED | 1 | another account in view closes a dialog opened on the one before |
| M2 transactions content not keyed | RED | 1 | another account in view drops a filter still being typed on the one before |
| M3 TrustBalanceCard quick actions not keyed | RED | 1 | another account after a revalidation closes an open dialog |
| M4 wizard not keyed | RED | 1 | another account in view starts a fresh wizard: nothing of the one before |
| M5 other-creditors content not keyed | RED | 1 | another account in view closes the dialog record-interest-memo-btn opened |
| M6 client-ledgers content not keyed | RED | 1 | another account in view drops what was typed in the search box |
| M7 PrintStatementButton not keyed | RED | 1 | another account in view clears the statement dates typed on the one before |
| M8 closed: transactions canManage ignores readOnly | RED | 1 | a closed account is read-only: its rows, a notice, no write even for an owner |
| M9 closed: transactions canApprove ignores readOnly | RED | 1 | a closed account is read-only: its rows, a notice, no write even for an owner |
| M10 closed: other-creditors canManage ignores readOnly | RED | 1 | a closed account is read-only: no memo, no correction, no allocation, no payment |
| M11 closed: New Reconciliation offered | RED | 1 | a closed account: its history and notice, nothing to start (D-45) |
| M12 closed: wizard opens | RED | 1 | a closed account: the notice and the way back, no wizard (D-45) |
| M13 open statements of closed accounts listed | RED | 2 | the open statements of every open account, labelled, and of no closed one |
| M14 scan: stale allow-list entry | RED | 1 | every allow-list entry still matches |
| M15 scan: a fallback comes back | RED | 1 | no fallback outside the allow-list |
| M16 URL account ignored on the card | RED | 6 | ?account= reads that account's card and history, and prints its statement |
| M17 full rows reach TransactionActions (HB-10) | RED | 1 | hands the client components plain data and no full account number (HB-10) |
| M18 items memo on the account object | RED | 1 | a refresh of the same account, read as a new object, keeps an item's dialog open |
| M19 filter timer survives unmount | RED | 1 | another account in view drops a filter still being typed on the one before |
| M20 confirmSwitch never asks | RED | 4 | step 2 asks before a switch: no keeps it, yes switches |
| M21 confirmSwitch asks after completion | RED | 1 | Back, Done and the locked list carry the account |
| M22 header drops confirmSwitch | RED | 1 | hands the switcher confirmSwitch (679B) |
| M23 highlight survives a switch | RED | 1 | switching drops the page and highlight and keeps the filters |
| M24 itemsPage survives a switch | RED | 1 | switching drops both pages and keeps the year |
| M25 search form drops the account | RED | 2 | the toggle, the pager and the search form keep the account and the closed toggle |
| M26 a dialog posts elsewhere | RED | 1 | 'RecordRefundDialog' posts to the account it names |
| M27 wrong word | RED | 3 | 'RecordTransferDialog' says 'On' and the label, as text |
| M28 Withdraw names the account in view, not the row's | RED | 2 | a withdrawal names the row's funding account (acc-2) |
| M29 expired session swallowed on the monthly list | RED | 1 | an expired session while reading the accounts goes to the re-login flow |
| M30 dashboard gate back | RED | 1 | offers Record Transaction on acc-b, on that account |

## Re-pinned, not weakened
- `trust-transactions`, `trust-client-ledgers`, `client-ledger-page`, `trust-other-creditors`, `trust-reconciliation`: the mocked account gained `isDefault`, the last four and the section; pager / filter / row hrefs gained `account=acc-1`; the no-account text is X3's. "never an investment account" holds through `isDefault`.
- `trust-client-ledgers` "no slug prop" became "slug and accountId" (the row link carries the account).
- `trust-reconciliation`: eleven Suspense renders became one `renderWizard` (the server page awaited); ten `account-select` waits became the chip. Open statements show the label.
- `trust-dashboard`: the interim gate case became "offered on every open account".
- `trust-balance-card-locked-month`, last case: with the accounts list failed the balance stays and no posting is offered (A-14; it asserted an open dialog without a warning).
- `investments-data-table`, `investments-page-accounts`: `fundingLabels` became `fundingAccounts` + `showFundingAccount`.
- e2e: the five files of P-15 (`helpers/trust-balanced-month.ts` needed none; `helpers/legal-lifecycle.ts` gained the switch helper).

## After the review, OBS and CodeRabbit fixes (PR #1916)

Node v20.11.1, `rm -rf .next` first, each command in full, on the fixed code (only `.md` files written after).

| Gate | Result |
|---|---|
| Red first | 27 of 220 failed in the 8 changed files on 9794c52d3's product code (end of `red-679B.txt`); 3 of them are the new D-72 text, the rest new cases; after it, one expected link of the ledgers case was compared by its parameters instead of their order |
| `pnpm lint` | exit 0; 0 errors, 74 warnings |
| `pnpm typecheck` | exit 0 |
| `pnpm format:check` | exit 0 |
| `pnpm test` (full) | exit 0; 582 files; 6159 passed, 2 skipped |
| `pnpm build` | exit 0 |

Mutations, 24 of 24 red (M43 to M45 and M53, M54 prove the tightened tests that were green at once):

| Mutation | Result | Failing cases | First |
|---|---|---|---|
| M31 (superseded by the G-1 fix) blur no longer sends a pending filter | RED | 3 | leaving the field sends what was typed at once, and only once (679B) |
| M32 (superseded by the G-1 fix) blur sends but leaves the timer running | RED | 3 | leaving the field sends what was typed at once, and only once (679B) |
| M33 filter timer survives unmount | RED | 2 | a typed id is sent after half a second, and never after the filters are gone (679B) |
| M34 Withdraw offered on a closed funding account | RED | 1 | All banking accounts: Withdraw on an open account's investment, none on a closed one's |
| M35 no Withdraw without an account: button unguarded | RED | 1 | All banking accounts: Withdraw on an open account's investment, none on a closed one's |
| M36 the funding account status is not carried | RED | 1 | All banking accounts: Withdraw on an open account's investment, none on a closed one's |
| M37 an upload in flight is not a draft | RED | 1 | an upload still running asks too, also from step 1, and no longer once it has failed |
| M38 a failed upload stays a draft | RED | 1 | an upload still running asks too, also from step 1, and no longer once it has failed |
| M39 scan: `\|\|` accounts[0] comes back | RED | 1 | no fallback outside the allow-list |
| M40 scan: ?? accounts.at(0) comes back | RED | 1 | no fallback outside the allow-list |
| M41 scan: a multi-line isPrimary fallback comes back | RED | 1 | no fallback outside the allow-list |
| M42 scan: filter(isPrimary)[0] comes back | RED | 1 | no fallback outside the allow-list |
| M43 completeness: a new trust dialog without the line | RED | 1 | every other trust dialog is exempt for a stated reason; a stale exemption fails |
| M44 completeness: a new trust dialog elsewhere | RED | 1 | every other trust dialog is exempt for a stated reason; a stale exemption fails |
| M45 completeness: a stale exemption | RED | 1 | every other trust dialog is exempt for a stated reason; a stale exemption fails |
| M46 ledger links drop the requested account | RED | 2 | the accounts cannot be read: the controls keep the requested account (acc-b) |
| M47 an unresolved id is kept in links | RED | 1 | an id that is not one of the firm's is kept in no link |
| M48 repeated closed param lost (transactions) | RED | 1 | a repeated closed param stays on in every link |
| M49 repeated closed param lost (card) | RED | 1 | a repeated closed param stays on in every link |
| M50 canManage without an account | RED | 2 | an accounts read that failed: the client roster and the members are not read |
| M51 canApprove without an account | RED | 2 | an accounts read that failed: the client roster and the members are not read |
| M52 expired session swallowed on the new wizard | RED | 1 | an expired session while reading the accounts goes to the re-login flow |
| M53 Done navigates nowhere | RED | 1 | Back, Done and the locked list carry the account |
| M54 the list link names a fixed list | RED | 2 | ?account=acc-b reads that account's; every link carries it |

Re-pinned: `reconciliation-accounts` (the D-72 text; each account its own reconciliation and locked list; Done asserted as one new navigation) and `investments-data-table` (the funding account carries its status). The scan's allow-list is unchanged (two files).

## Final gates — PR #1916, product code of fd09cad65 (2026-12-01)

Only evidence and records are pushed after fd09cad65.

| Gate | Baseline (679A / 678A) | fd09cad65 |
|---|---|---|
| FE-GATE (run by the orchestrator) | 576 files / 5959 + 2 skipped | 582 files / 6162 + 2 skipped; lint 0 errors (74 warnings, as before), typecheck, format:check, build 0 |
| legal-lifecycle | 105 | 105 |
| legal-depth-ii | 40 + 4 skipped | 40 + 4 skipped |
| exit-month (production portal on :3002) | 16 | 16 |
| take-on | 17 | 17 |
| portal e2e (production portal on :3002) | 34 | 34 |
| OBS | — | round 1 on 9794c52d3 (968/983 script checks), round 2 on fe882bb0f (311/325), r11 on fd09cad65; every FAIL line explained in `obs/README.md`, `obs/round2/README.md`. DEFERRED: the lists there |
| BE-VERIFY | — | none (no backend file; the task file plans none for this slice) |

Each e2e suite ran on its own fresh stack built from the branch; the same five also passed on fe882bb0f.
The G-1 fix: 4 new cases red on fe882bb0f's filters (`red-679B.txt`); mutation "the switcher does not announce a switch": 2 red.
