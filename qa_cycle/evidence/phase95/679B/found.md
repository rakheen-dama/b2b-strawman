# 679B found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| F-679B-1 | The disbursement's "Trust Transaction" link carries no account (its response has no account id), so it opens Transactions on the default; `highlight` is read nowhere, so no row is marked either (A-16) | `frontend/app/(app)/org/[slug]/legal/disbursements/[id]/detail-client.tsx:298` | LOW, pre-existing |
| F-679B-2 | The audit log links a trust transaction to `/trust-accounting/transactions/<id>`, a route that does not exist | `frontend/components/audit/entity-cell.tsx:11` | LOW, pre-existing |
| F-679B-3 | The server accepts an interest memo on a closed account (`saveInterestMemo`; no money moves). The screen hides it (A-20). Statement upload and reconciliation create / calculate / complete are the same (D-45, ruled) | `TrustInterestMemoService` | LOW |
| F-679B-4 | When the accounts cannot be read, the filter links beside the error card drop the requested `?account=`: after a transient failure a filter click opens the default account (named by its chip). Investments' pager does the same since 679A | Client ledgers `query` | LOW |
| F-679B-5 | After a switch inside the reconciliation wizard the focus is not on the switcher: the whole wizard, header included, is keyed by the account (D-94). The other screens keep it | `reconciliation/new/page.tsx` | LOW |
| F-679B-6 | A page refresh closes an open Allocate / Pay-to-the-Fund dialog: the client roster is a new array on each render and remounts the actions column. Pre-existing; the account does not add to it (tested) | `UnidentifiedDepositsTable.tsx` (`customers` in the memo) | LOW |
| F-679B-7 | A statement PDF asked for on one account and answered after a switch still downloads; its file name has the client and the dates, not the account | `print-statement-button.tsx` | LOW |
| F-679B-8 | The dialog line is not part of the dialog's accessible description (Radix describes a dialog by its description only), so a screen reader meets it when reading on from the title | `DialogAccountLine` | LOW |
| F-679B-9 | The dropped-upload message still says "the account or period changed while it uploaded"; the account can no longer change under a wizard (a switch starts another one). Existing text, left | `ReconciliationWizard.tsx` | note |
| F-679B-10 | The new-reconciliation step 1 is still titled "Select Trust Account & Period" / step label "Select Account" though the account is chosen in the header (A-23) | same | note, founder list if wanted |

Carried from 679A and closed here: F-679A-1 (scan), -2 (six pages; the two left are 681A's), -4 (widget link; the figures are 680A's), -5 (gate removed), -7 (helper), -14 (chip and hint wrap), -15 (Place menu wraps, dialog names the account), -18 (`confirmSwitch`). -14 and -15 are class changes: 390 px is still to be observed (OBS check 10).
