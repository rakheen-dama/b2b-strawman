# FU-95-4 — D-166 / F-681B-1: SoA summary label with several trust accounts

Code head `22b1c2d6e` (branch `fix/trust-soa-general-balance-label`). Times are UTC, 2026-12-03.

| File | What |
|---|---|
| `01-red.txt` | Red run (`e3e01c542` + the red tests): 31 failures, 0 errors. The label tests show "Trust balance held: R49 500,00" next to "Total held in trust, all accounts: R149 500,00", and the pack tests expect v18. The one-account test with invested money already passed: it guards the current output. |
| `02-green-targeted.txt` | Targeted green run, 358 tests including `SingleAccountStatementGoldenTest` 33/33. That test and its snapshots are unchanged. |
| `03-backend-verify.txt` | Full `bash scripts/verify.sh`: 8766 / 0 / 55, BUILD SUCCESS, 993 reports. |
| `04-e2e-two-accounts.txt` | `test:e2e:two-accounts` on a fresh stack: 13 passed. |
| `05-e2e-legal-lifecycle.txt` | `test:e2e:legal-lifecycle` on a fresh stack: 105 passed. |
| `06-e2e-legal-depth-ii.txt` | `test:e2e:legal-depth-ii` on a fresh stack: 40 passed, 4 skipped (the usual baseline). |
| `obs/` | Browser and API OBS on one database: **M** (main `e3e01c542`, pack v17), then `e2e-rebuild.sh backend` from this branch gives **S** (pack v18 after the upgrade). |

## OBS (`obs/`, every script exits non-zero on a failed check)

Fixtures went in through the public API only. psql was used read-only. Login was mock auth (Alice).

- `01-fixtures` (4/4 PASS): four clients for 1–30 November 2026.
  - Dlamini: two accounts. R142 000 on A, of which R100 000 is placed under section 86(4), and R8 000 less R500 on B. That gives R49 500 general money and R149 500 in total.
  - Twofold: R300 on A and R700 on B.
  - Plain: R1 000 on A.
  - SoloInvest: R20 000 on A, of which R5 000 is placed.
- `02-docs M|S`: the four SoAs, each saved as HTML, the stored PDF, and its `pdftotext -layout` text (`M/`, `S/`). M reproduces F-681B-1: "Total held in trust, all accounts: R149 500,00" and "Trust balance held: R49 500,00" on one document.
- `05-upgrade` (4/4 PASS):
  - The boot log says "Reconciled template pack legal-za to v18 … 1 refreshed".
  - `pack_install` reads 18.
  - The platform SoA row holds the v18 body (sha256 `c120a4f0…`).
  - The CTS row still holds its v17 body.
- `04-compare` (22/22 PASS):
  - On S, Dlamini prints "Of the total held in trust, general trust money: R49 500,00" below "Total held in trust, all accounts: R149 500,00", and no "Trust balance held".
  - Twofold prints the same lines with R1 000,00.
  - For both two-account clients, S's HTML and PDF text equal M's with that one label replaced. Nothing else differs.
  - HB-8: Plain and SoloInvest (one account, with and without invested money) are byte-identical between M and S. The HTML comparison masks only the SoA reference and generation date. The PDF text comparison drops those two lines.
- `03-ui` (15/15 PASS), in the browser on S: Matter → Statements → Generate Statement of Account.
  - The dialog preview shows the new line for Dlamini and "Trust balance held: R1 000,00" for Plain (`UI/*-dialog.png`).
  - The PDF of the document the dialog stored, fetched through the API, prints the same lines (`UI/*-from-dialog.pdf.txt`).
  - "Download PDF" in the dialog shows "Failed to download document." on the e2e stack. 681B recorded the same: the presigned host is unreachable from the frontend container. It is not a check here.
- The backend log has 0 ERROR lines.

Not observed: a firm-edited or cloned v17 SoA on a stack. `LegalZaTemplateReconcileIntegrationTest` covers both in tests:
- (hh): a firm-edited pack row keeps its v17 body, and with it "Trust balance held".
- `clone_survivesByteIdentical_andReconcileDoesNotThrow`: a clone is never a reconcile target.
