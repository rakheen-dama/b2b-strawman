# Phase 95 — decisions log

Defaults applied by builders under the standing protocol (no founder stop). The orchestrator may overrule any row before the family that uses it is built. Status DEFAULT = applied, not yet ruled. Source = the 678A brief's "Risks and contradictions" (R-n) / "Behaviour the architecture leaves open" (B-n) unless stated.

| # | Slice | Decision | Default applied | Source | Status |
|---|---|---|---|---|---|
| D-1 | 678A | `isDefault` on single-account responses (get / create / update / make-primary / close) | true when the id equals `TrustAccountDefaults.defaultBankingAccount()`, read after the write was flushed | B-1 | DEFAULT |
| D-2 | 678A | `listTrustAccounts()` without an argument | kept as `listTrustAccounts(false)` | B-2 | DEFAULT |
| D-3 | 678A | Order of the account list | JPQL `ORDER BY CASE …` in `findAllOrdered`: ACTIVE before CLOSED, primary, banking before investment, opened date, id | B-3 | DEFAULT |
| D-4 | 678A | Client names in `CLIENT_BALANCES` | `clientBalances(id, null)` filtered `<> 0`, names through `CustomerRepository.findAllById`, by name (case-insensitive) then id; `TrustLedgerQueryRepository` untouched | B-4, R-16 | DEFAULT |
| D-5 | 678A | "First 5 investment references": an investment has no reference | "{institution} · ••••{last4}" (institution alone when too short to mask), by deposit date, created at, id; " and {k} more" as for clients | B-5, R-15 | DEFAULT |
| D-6 | 678A | Open unidentified deposits "as at now" | `unidentifiedItemBalances(id, 9999-12-31)` rows with a balance (future-dated rows count, as in `cashbook(id, null)`) | B-6 | DEFAULT |
| D-7 | 678A | Amounts and dates in refusals | `IntegrityMessages.rand` / `.date` (house format) | B-7 | DEFAULT |
| D-8 | 678A | Singular forms of the blocker texts (X3 has plurals only) | the B-8 sentences; founder list + RG-2 | B-8, R-12 | DEFAULT |
| D-9 | 678A | Several draft reconciliations | count = drafts, sample empty, message names the latest period end | B-9 | DEFAULT |
| D-10 | 678A | Close warning condition | last COMPLETED reconciliation before the later of (last entry in any status, last day of the previous SA month); none completed → no warning | B-10 | DEFAULT |
| D-11 | 678A | `canClose`; refusal order | `blockers.isEmpty() && !successor.required()`; `CLOSE_BLOCKED` before `PRIMARY_NEEDS_SUCCESSOR` | B-11 | DEFAULT |
| D-12 | 678A | The successor text needs {n} | `successor.activeBankingAccounts` (other open banking accounts) added; the 409 property has the same name and value | B-12, R-14 | DEFAULT |
| D-13 | 678A | `CLOSE_BLOCKED` title and detail | "This account can't be closed yet"; detail = the messages joined with a space | B-13 | DEFAULT |
| D-14 | 678A | Close check of a closed account | 400 "Cannot close trust account" / "Account is already closed"; unknown id 404 | B-14 | DEFAULT |
| D-15 | 678A | Create with an unknown `accountType` string | unchanged (`valueOf`) | B-15 | DEFAULT |
| D-16 | 678A | Audit values | ids as strings, `was_primary` / `is_primary` booleans, opened dates ISO and only when changed; `from_*` absent when there was no primary | B-16 | DEFAULT |
| D-17 | 678A | Race case (b) "approval of a payment raised before the close" is unreachable through services | that one case puts the (non-primary) account to CLOSED straight in the table; case (a) is service-driven | R-2 | DEFAULT |
| D-18 | 678A | "`setPrimary` has three callers" (§20.8.4) | two callers (`makePrimary`, `closeTrustAccount`); create passes the flag through the constructor; the scan also pins the constructor to `createTrustAccount` + the demo seeder, and all three take the lock first | R-3 | DEFAULT |
| D-19 | 678A | `PRIMARY_CHANGED` has two texts | the X3 pair for the stale check and for the unique-index translation | R-5 | DEFAULT |
| D-20 | 678A | `expectedPrimaryId: null` | no stale check (JSON null and absent are the same); still serialised, exactly one primary | R-6 | DEFAULT |
| D-21 | 678A | Order of the opened-date refusals | future, then take-on cutover, then first entry (else the take-on text could never show) | R-7 | DEFAULT |
| D-22 | 678A | First entry bound | `MIN(transaction_date)` over any status, rejected rows included (§20.3.1.4) | R-8 | DEFAULT |
| D-23 | 678A | `recordOpening` on a closed account | `IllegalStateException`, like its other guards; unreachable | R-9 | DEFAULT |
| D-24 | 678A | 400 make-primary wording (X3 one sentence, §20.3.1.2 title + detail) | create: title + detail of §20.3.1.2; make-primary: title without the stop, detail = the X3 sentence | R-13 | DEFAULT |
| D-25 | 678A | The spec clears / sets the OTHER primary from an unlocked read; `TrustAccount` has no `@DynamicUpdate` / `@Version`, so that UPDATE rewrites every column and could undo a concurrent edit or take-on of that account | the other account is read `FOR UPDATE` as its first read (`findPrimaryForUpdate`; close: `findByIdForUpdate` of the id found by a scalar read `findActiveBankingRefs`). Same row lock the UPDATE takes anyway, taken just before it; lock order unchanged. Test: `MakePrimaryRaceIntegrationTest.anEditOfTheOldPrimaryCommittedMeanwhile_isKept` | builder reading of §20.3.1.3 / .5, R-23 | DEFAULT |
| D-26 | 678A | `openedDate` equal to the stored one | not a change: no bound is checked and nothing is audited | builder reading | DEFAULT |
| D-27 | 678A | Texts with no X3 wording on the backend | activity "{actor} made {name} the primary trust account" ("{actor} changed the primary trust account" without a name), audit label "Primary trust account changed" | R-12 | DEFAULT |
| D-28 | 678A | Wording of the CASHBOOK blocker's `count` | 1 (sample empty) | builder reading | DEFAULT |
| D-29 | 678A | Tests need a firm each ("the primary" is one per firm) | new shared helper `testutil/TestTrustFirm` (provision + account calls over HTTP), one file more than the plan | builder | DEFAULT |
| D-30 | 678A | The brief lists `LegalDemoDataSeeder` as unchanged ("one per tenant"), but a demo **reseed** does not clear `trust_accounts` and seeds a second primary SECTION_86 account — the old index ignored SECTION_86, `uq_trust_accounts_one_primary` refuses it (`DemoReseedTest` 3 of 5 red under V40; `POST` reseed would be a 500) | the seeder passes `!trustAccountRepository.existsPrimary()`; the accumulation of demo accounts is left as it is (F-678A-3) | Tier 2 finding | DEFAULT |
| D-31 | 678A | Shared label and the tab's actions file did not exist | `lib/trust/account-label.ts` created here (679A reuses it; also holds `maskedLast4` and the FD-12 check); new `_tabs/trust-accounting-actions.ts`; `createTrustAccount` / `fetchTrustAccounts` stay in `trust-accounting/actions.ts` | R-10, R-11 | DEFAULT |
| D-32 | 678A | Screen texts with no X3 wording | FD-12 warning "Another trust account has this name and the same last four digits."; "Closed on {date}"; "Edit trust account" / "Save changes"; "Couldn't check whether this account can be closed. Try again."; "Checking whether this account can be closed..."; fallbacks used only when the server sends no sentence: "Failed to save the trust account", "Failed to make the account primary", "Failed to close the trust account". Founder list | R-12 | DEFAULT |
| D-33 | 678A | FD-12 comparison | name trimmed and case-insensitive, last four of the typed number; against every account, closed ones included; excludes the account being edited. Only where the list is known (Settings): the dashboard's empty state and Place Investment pass no accounts | builder | DEFAULT |
| D-34 | 678A | Row actions' accessible names | `aria-label` "Edit {label}", "Make primary {label}", "Close {label}" (visible text first; an `aria-label`, not hidden text, so `getByText(label)` finds the row title only) | builder | DEFAULT |
| D-35 | 678A | Row titles of Approval Settings | `trustAccountLabel` too ("Account label everywhere … rows") | X3 | DEFAULT |
| D-36 | 678A | `day-00-firm-setup.spec.ts:252` expects the exact text "Mathebula & Partners Trust Account" in the accounts section; the row title is now the label. Not in AC-7 / the brief | that one line expects "{name} · ••••6789" | builder finding | DEFAULT |
| D-37 | 678A | Help text under "Set as primary" when the firm has no primary and the user unticks the box | unchanged: X3 ties it to "none exists", not to the tick ("This account will become the primary." is then not true); founder list | X3 | DEFAULT |
| D-38 | 678A | What the dialogs do after a refusal | the refusal stays on screen; `PRIMARY_CHANGED` re-reads the list at once (the open dialog then names the new primary, and a second confirm sends it); any other refusal re-reads it when the dialog is dismissed, so the row (and the message with it) is not removed under the user. The close check's 400 ("Account is already closed") is shown as is | builder | DEFAULT |
| D-39 | 678A | Blocked / successor state of the close dialog needs a description | the account label; the successor sentence is the body (announced) | builder | DEFAULT |
| D-40 | 678A | `UnsettledSubmitNotice` on account management says "check the ledger" | the shared notice is reused unchanged (ruled wording) | brief | DEFAULT |
