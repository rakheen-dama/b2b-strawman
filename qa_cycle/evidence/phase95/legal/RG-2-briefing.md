# RG-2 — closing a trust account, and client statements across accounts (attorney briefing, updated 2026-12-07; first version 2026-12-04)

Adviser: Fable legal-adviser agent (sourced). **Status: awaiting attorney sign-off, then founder sign-off. Nothing here is released to a real firm until both sign.** No firm uses these screens yet.

## Changes since the 2026-12-04 version

The first version described a design and proposed changes. The founder ruled on those proposals on 2026-12-05 and the changes were built and merged on 2026-12-05 and 2026-12-06. This version describes what Kazi does now. You are asked to confirm or object to the built behaviour.

| Section | What changed in this pack | Built in |
|---|---|---|
| 1 | A closed account can now have a final reconciliation, up to the month it closed in. Bank lines from the closing statement can be recorded inside that window. The close warning names every unreconciled month. Two reminders were added to the close dialog. Five new points for you: no end date on the window; which date is the close date; bank lines on a closed account; a debit left on a closed account; the reminders. | #1947, #1948, #1952 |
| 2 | The unidentified-deposit sentence is changed. The server now refuses a reconciliation on a closed account outside the window (the first version said it accepted any). Two wording items are open. | #1947, #1952 |
| 3 | The three label changes are live. | #1952 |
| 4 | A one-account statement for a client with invested money now prints three lines. Two new points: the two client documents are drawn at different dates; rule 54.12 strictly covers the account given when a mandate ends. | #1951, #1952 |
| 5 | No change to Kazi. The optional "(closed)" marker was not built. | — |
| All | Each section now records the founder's ruling with its date and re-states the question. The "Corrected against primary source on 2026-12-05" notes are kept as written. | — |

**Context.** Kazi lets a firm keep several trust accounts and close one it no longer uses. A closed account takes no new entries, apart from the final reconciliation described in section 1; its history stays readable. Two client documents cover every account a client's money sits on: the Statement of Account (fees, disbursements and trust activity for a matter and period) and the Client Trust Statement (the client's whole trust history). The founder ruled the design without legal advice; you are asked to confirm or correct it.

**Where to look.** Evidence paths are relative to `qa_cycle/evidence/`. `#1947` and similar are the numbers of the merged changes (pull requests); each one's description ends with a "Review audit trail".

**How to read "certainty".** High = the text of the Act or Rules says it. Medium = my reading of the text, or audit practice. Low = my inference only.

**How to read "observed" and "tested only".** *Observed* = seen in a browser on a test system, with a screenshot or document you can open. *Tested only* = proved by an automated test with fixed dates, and not seen in a browser. The test system's clock cannot be moved, and Kazi stamps a close with today's date, so on that system the closing month is always the current month and cannot have ended.

**Words used below.** *Lock*: completing a month's reconciliation freezes that account's list of trust creditors for the month. *Closing month*: the calendar month in which the account was closed. *Window*: the months of a closed account that can still be reconciled, namely every month not yet locked, after any take-on date, up to and including the closing month.

## 1. Closing an account, and its final reconciliation (FD-6)

### What Kazi now does

**Before the close.**
- The close is refused while any of these holds: a client ledger on the account is not zero (each client, not the net); an investment placed from or held in it is not withdrawn; a transaction awaits approval; a reconciliation is in draft; an unidentified deposit is open; the cashbook is not zero. See `phase95/678A/obs/05-close-blocked.png`, `14-closed-row.png`. Unchanged, apart from one sentence (section 2).
- Unreconciled months only warn; they never block. The warning now names every month up to today that is not locked, including on an account that was never reconciled (before, such an account got no warning). Example: "2 months are not reconciled: November 2026 and December 2026. You can still reconcile them after the account closes, December 2026 from 31 December 2026." Observed: `rg-a/obs/01-close-dialog-warning.png`.
- When the account can close, the dialog adds two reminders (#1952). (i) "After the close, record the refund of any bank charge, and any payment to the Fund, before you lock the final month. Once that month is locked they cannot be recorded on this account; explain any balance left on it to your auditor." (ii) For a section 86(2) banking account only: "Tell the Legal Practice Council if this changes the banks where you keep trust accounts (rule 54.16.1), and keep the bank's nil-balance confirmation." Observed: `rg-d/obs/main/01-close-dialog-banking-account.png`; an investment account shows only the first (`02-close-dialog-investment-account.png`).
- The close date is the day the button is pressed. The firm cannot choose a date.

**After the close (#1947).**
- The closed account's Reconciliation page shows a "Final reconciliation" button and a notice, for as long as a month in the window is not locked. Example: "{account} is closed. Its history is read-only, apart from its final reconciliation: November 2026 and December 2026 are not locked yet. December 2026 can be reconciled from 31 Dec 2026." Observed: `rg-a/obs/02-reconciliation-final-entry.png`.
- The reconciliation offers only the months in the window. A month that has not ended is listed and cannot be chosen yet. Observed: `rg-a/obs/03-wizard-months.png`.
- The firm reconciles against the bank statement and completes; the month's list locks, and the firm-wide list for the month is stored when the last account locks. Observed for November on an account closed on 5 December: `rg-a/obs/05-completed-list-locked.png`, `06-all-accounts-stored.png`.
- Everything else is refused, by the server and not only by the screens: a month after the closing month ("This trust account closed on 15 March 2026. Only a month up to March 2026, the month it closed in, can still be reconciled."); a month already locked; a month that ends on or before a take-on date; and every other entry, such as a deposit. Observed: the Transactions page stays read-only (`rg-a/obs/08-transactions-still-read-only.png`).
- **The window has no end date.** The firm may do the final reconciliation a week or a year after the close.

**Bank lines from the closing statement (#1948).**
- A closing statement often carries a line Kazi has not yet recorded: a month-end bank charge, a closure fee, interest. Without recording it the month cannot balance.
- Inside the window, and only from a line of the bank statement during a reconciliation, the firm may record four kinds of entry on the closed account: a bank charge; a bank charge refunded from the business account; interest received for the Fund; interest paid to the Fund. Undoing the match reverses the entry.
- Still refused on a closed account: an unidentified deposit, section 86(4) investment interest, any client entry, any transfer, and the general "Reverse" action.
- Observed for November on an account closed on 5 December: a R12,50 service fee recorded from its line, the month balancing at −R12,50 with three warnings, completing and locking (`rg-a2/obs/02-fee-recorded.png`, `05-completed-list-locked.png`).

**A debit left on the closed account.**
- Once the closing month is locked, nothing more can be recorded on the account. If the refund of a bank charge arrives after that, the account carries the debit (R12,50 in the example) for good.
- Such an account stays in every later month's firm-wide list and in the trust reports, so the debit stays visible. See RG-1, section 2.

**Tested only (not observed in a browser), because the date would have to pass a month end:**
- Reconciling and locking the closing month itself after it has ended: `ClosedAccountFinalReconciliationIntegrationTest.theClosingMonth_isReconciledAndLockedAfterTheClose_andTheFirmListIsStored` (close on 15 March; March refused on 20 March because it has not ended; March reconciled and locked on 5 April; firm-wide March list stored).
- A bank charge dated after the close date, inside the closing month: `ClosedAccountBankLinesIntegrationTest.aBankChargeAfterTheClose_isRecordedUnmatchedAndRecorded_andTheClosingMonthLocks` (close on 15 March, fee dated 31 March, reconciled on 5 April); a refund of a charge: `aChargeRefundAfterTheClose_isRecordedAndUnmatched`.
- A closed account with a debit carried into later months: `ClosedAccountCarriedForwardIntegrationTest`.

### The rules

No rule covers closing one trust account while the firm keeps practising. The nearest text is for a firm that stops: rule 54.32 asks for a final list of trust creditors, confirmation that all are paid or taken over, and "a certificate of nil balance from the ... bank confirming that the trust banking account has been closed". Rule 54.14.9: no trust creditor's account may be in debit. Rule 54.10: records are balanced monthly, and a firm "shall be deemed to comply with this Rule if, inter alia, its accounting records have been written up by the last day of the following month". Rule 54.16.1: the firm tells the Council at once "the name and address of the bank or banks at which its trust banking account or accounts are kept", and then "any change in the name and address of such bank or banks". Rule 54.16.2: the Council may demand, within ten days, a bank-signed statement "certifying the amount of the balance of such trust banking account or accounts or trust investment account or accounts at such date or dates as may be specified". Section 86(5): interest on the account belongs to the Fund, so the last interest must be paid over. The IRBA guide (procedure 18, pp. 50–51) has the auditor compare the number and types of bank accounts held this year with last year and "follow up on bank accounts closed (completeness)"; where a firm stops practising, the auditor is to "obtain a bank confirmation showing the trust account to be nil, and confirm the date of closure of the account" (procedure 27, p. 64). The firm signs each year that "The firm's trust accounts have been updated and balanced monthly" (Appendix 6, §2(a), p. 91).

**Corrected against primary source on 2026-12-05.** Rule 54.16.1 was paraphrased too widely before ("any change in the bank or banks holding trust accounts"). Its words cover the name and address of the bank or banks where the trust banking account or accounts are kept. It does not mention the closing of one account, and it does not mention investment accounts. The IRBA quotation was missing the word "bank"; it is now exact. The recommendation and Question 1 are unchanged. *(Note of 2026-12-05, kept as written. The founder has since ruled and Question 1 is re-stated below.)*

### Founder rulings (all 2026-12-05)

1. **"Option 1".** Allow a final reconciliation of a closed trust account, covering every unlocked month up to and including the end of its closing month. Unreconciled months stay a warning, not a blocker. This replaces the earlier decision that a closed account is read-only for reconciliation.
2. **Bank lines ("Allow").** Bank charges, interest and refunds of charges may be recorded from the statement on a closed account, only for lines dated inside the window, only through a reconciliation in progress. Every other entry stays refused.
3. **A late refund is accepted.** A refund of a charge, or a payment to the Fund, that arrives after the closing month is locked cannot be recorded. The account carries the debit. The firm is told to record such items before locking, and otherwise to explain the debit to its auditor.
4. **"Carry forward" (option A).** A closed account whose cashbook is not nil stays in later firm-wide lists and reports (RG-1, section 2).
5. **Wording (RG-d).** The rule 54.16.1 and nil-balance reminder, as proposed in the first version.

### My view (inference)

- **The blockers** are right and go further than the rules ask. Certainty: medium.
- **The final reconciliation** answers the first version's weak point: every month of the account, including the closing month, can now be balanced against the bank's statement (rule 54.10), and the auditor's follow-up on closed accounts has something to look at. Kazi allows it and does not force it. An account whose final months are never reconciled keeps the "Final reconciliation" button, and the firm-wide list for those months stays unstored and says why. Certainty: medium.
- **No end date (rule 54.10).** The rule treats records as in time when written up by the last day of the following month. For the closing month that falls on the last day of the next month. Kazi neither reminds nor refuses after that date. A refusal would leave the month unbalanced for ever, which is worse; a reminder may be worth having. Certainty: medium.
- **Which date is the close date.** Kazi records the day the button is pressed. The bank's closure date may be earlier or later, and it is the bank's date the auditor confirms. A statement line dated after Kazi's close date but inside the closing month can be recorded; a line dated in a later month cannot. So a firm that presses the button before the bank has finished (a last fee or interest sweep the following month) can be left with a line it cannot record. Certainty: medium.
- **Bank lines on a closed account.** These are entries the bank has already made; recording them brings the books into line with the bank, which is what proper records require. Limiting them to four kinds, to statement lines, and to the window is cautious. Certainty: medium.
- **A debit left on the closed account.** "Explain any balance left on it to your auditor" may understate the duty. A trust banking account in debit because of an unrefunded bank charge is, on my reading, a matter for rule 54.14.8 and possibly an immediate report under rule 54.14.10 until the firm refunds it; Kazi's own warning on the reconciliation says so. See RG-1, Question 2(d). Certainty: medium.
- **The rule 54.16.1 reminder.** By the rule's words it is not triggered by closing one of two accounts at the same bank, and it does not cover investment accounts. The reminder is conditional ("if this changes the banks ...") and Kazi shows it for banking accounts only, so it is accurate. "Keep the bank's nil-balance confirmation" rests on rule 54.32.5, written for a firm that stops practising; here it is good practice, not a rule. Certainty: low to medium.

### Question 1

(a) Are the six blockers sufficient? Yes / No.
(b) The founder kept unreconciled months as a warning and allowed a final reconciliation after the close. Is that acceptable, or must an unreconciled month block the close? Please say which.
(c) Does a final reconciliation made after the close, for each unlocked month up to the closing month, satisfy rule 54.10 for those months? Yes / No. Must Kazi do more than offer it (for example, keep reminding the firm until it is done)? Yes / No.
(d) The window has no end date. Given rule 54.10 ("written up by the last day of the following month"), should Kazi remind the firm of that date, or is no time limit needed? Please say.
(e) Kazi's close date is the day the button is pressed, not the bank's closure date. Is that acceptable? Should Kazi also record the bank's closure date, or tell the firm to close in Kazi only after the bank confirms closure? Please say.
(f) Is it consistent with proper accounting records that a bank charge, a refund of a charge, and interest for or paid to the Fund can be recorded on a closed account from its bank statement, inside the window? Yes / No.
(g) A closed account left in debit (for example, a R12,50 bank charge refunded too late) stays visible in later lists and reports, and the firm is told to explain it to its auditor. Is that sufficient, or does rule 54.14.10 require more of the firm, which Kazi should say? Please say.
(h) Do you approve the two reminders in the close dialog as worded? Yes / No each.

## 2. Close-dialog wording, and discarding a draft reconciliation (D-45, D-46)

- **What Kazi now does.** Blocker texts: "{n} clients still hold money on this account: {names} and {k} more. Each client ledger must be zero." · "{n} investments placed from or held in this account haven't been withdrawn: {refs}." · "{n} transactions on this account are awaiting approval. Approve or reject them first." · "A reconciliation for {date} is in progress. Complete or discard it first." · **changed (#1952):** "{n} unidentified deposits totalling {amount} are still open. Allocate them, or pay them to the Fund when section 87(4) allows." · "The cashbook still shows {amount}. It must be zero before the account closes." Observed, the changed sentence: `rg-d/obs/takeon/03-close-dialog-unidentified-blocker.png`; the others: `fu95-2/obs/02-K-close-blocked.png`.
- A draft reconciliation can be discarded. The discard moves no money; it is refused while a statement line of that draft was recorded as a trust entry, until that line is unmatched, which reverses its entry. A completed reconciliation can never be discarded. See `fu95-2/obs/02-D-discard-dialog.png`, `02-D-discard-refused.png`. Unchanged.
- **Corrected since the first version.** The first version said the server still accepted a reconciliation on a closed account and only the screens hid it. Since #1947 the server refuses it outside the window (section 1).
- **The rules.** Rule 54.14.1 and section 87(1): proper accounting records. Nothing forbids abandoning an unfinished working paper, provided no posted entry is lost. Section 87(4)(a): unidentified money goes to the Fund only "after the second annual closing of the accounting records" following its deposit.
- **Founder ruling (2026-12-05, RG-d).** Make every wording change the packs list. The first version proposed "Allocate them, move them to another trust account, or pay them to the Fund when section 87(4) allows", and made the middle part depend on whether Kazi can move such a deposit. **Kazi cannot: an unidentified deposit can only be allocated on its own account.** So the middle part was left out when it was built. The founder has not yet confirmed that omission.
- **What follows from it.** A firm that wants to close an account holding an unidentified deposit that section 87(4) does not yet let it pay to the Fund has no route in Kazi: it must keep the account open until the money is identified or the section allows payment. Whether Kazi should let such a deposit be moved to another trust account is a product decision for the founder.
- **Open wording item (founder to decide).** The two reminders about refunds (close dialog, section 1; and the final-reconciliation notice: "Record the refund of any bank charge, and any payment to the Fund, before you lock {month}. Once it is locked they cannot be recorded on this account; explain any balance left on it to your auditor.", observed in `rg-d/obs/main/03-final-reconciliation-notice.png`) name the *final* month as the deadline. In fact each bank line must be recorded before *its own* month is locked. Where two months are still unlocked, a refund dated in the earlier one must be recorded before that earlier month locks. The reminders should give each line its own month's deadline.
- **My view.** Accept the discard rules and "Complete or discard it first." Certainty: medium to high. Accept the unidentified-deposit sentence as built: it no longer pushes an early payment to the Fund. Certainty: medium.
- **Question 2.** (a) Do you approve the six blocker texts as they now read? Yes / No. (b) Is discarding a draft reconciliation under these rules consistent with keeping proper records? Yes / No. (c) Is it acceptable that an account holding an unidentified deposit cannot be closed until the deposit is allocated or section 87(4) allows payment to the Fund? Yes / No.

## 3. Layout and wording of a statement that covers several accounts (FD-10, D-166)

- **What Kazi now does.** With two or more accounts both documents print a table "Trust accounts" with columns "Account", **"Opening general balance"**, "General balance", "Invested (section 86(4))", "Total held in trust"; then "Total held in trust, all accounts: {amount}"; then the movements with an "Account" column. Accounts are named "{name} · ••••{last four digits}". The Statement of Account summary ends **"Of the total held in trust, held in the trust banking accounts (not invested): {amount}"**. The Client Trust Statement header reads **"Trust accounts: {n}, listed below"**. With one account nothing changed. The words in bold are the three label changes (#1952). Observed on a client with three accounts: `rg-d/obs/main/acme-soa.pdf` (text in `acme-soa.pdf.txt`), `acme-cts.pdf` (text in `acme-cts.pdf.txt`). The layout before the label changes: `fu95-4/obs/S/Dlamini-Client.pdf`.
- **The rules.** Rule 54.12 (as amended by GenN 626 of 2020, GG 43872 p. 272): "within a reasonable time after the performance or earlier termination of any mandate" the firm accounts to the client in writing, with all amounts received "appropriately explained", all payments, all fees, and "the amount owing to or by the client"; a copy is kept seven years. Rule 54.17.2: the client confirms, or is told of, a section 86(4) investment in writing. No rule prescribes a layout or asks for a split by bank account. Rule 1.41: invested money is still trust money.
- **Corrected against primary source on 2026-12-05.** GenN 626 of 2020 was read in the gazette itself. It changes one word in the opening of rule 54.12 ("five" becomes "seven" years); the list of what the account must contain (rules 54.12.1 to 54.12.4) is unchanged from 2018. So "as substituted" now reads "as amended", and the rule's opening words are quoted, because they show the rule is about the account given when a mandate ends. The recommendation and Question 3 are unchanged. *(Note of 2026-12-05, kept as written.)*
- **Founder ruling (2026-12-05, RG-d).** Make the three label changes. Built with the first version's exact text.
- **Known limits.** A firm that has edited its own copy of a statement template keeps its own text; the new labels reach only unedited templates. The one-account line "Opening balance: {amount}" is unchanged.
- **My view.** Accept. Certainty: medium (plain-language judgement, not rule text). "General trust money" appears nowhere in the 2018 Rules or the IRBA guide; the regulator's form labels money by section.
- **Question 3.** Do you approve the layout, "Total held in trust, all accounts", and each of the three labels as now printed? Yes / No each.

## 4. One account, with money invested under section 86(4)

- **What the first version said.** For a client on one account, the summary line "Trust balance held" counted general money only. A client with everything invested read "Trust balance held: R0,00", while the Client Trust Statement showed general plus invested. I called that misleading.
- **Founder ruling (2026-12-05, RG-c): yes.** Print general, invested and total lines when the client has invested money. Statements for clients with no invested money stay exactly as they were.
- **What Kazi now does (#1951; first label changed in #1952).** When a one-account client holds section 86(4) money at the end of the statement period, the summary prints three lines in place of "Trust balance held":
  - "Held in the trust banking account (not invested): {amount}"
  - "Invested on your instruction (section 86(4)): {amount}"
  - "Total held in trust: {amount}"

  The total is the same figure the Client Trust Statement prints as "Held in trust". Observed: a client with R20 000, of which R5 000 is invested, reads R15 000,00 / R5 000,00 / R20 000,00, and the Client Trust Statement reads "Held in trust: R20 000,00" (`rg-d/obs/main/soloinvest-soa.pdf.txt`, `soloinvest-cts.pdf.txt`; before the change: `rg-c/obs/M/SoloInvest-Client.pdf.txt`, "Trust balance held: R15 000,00"). A client with no invested money still reads "Trust balance held: R1 000,00", byte for byte as before (`rg-c/obs/05-compare.txt`).
- **Three things to know.**
  1. *The first line's wording.* The first version proposed "General trust money: {amount}". It was built that way in #1951 and then changed in #1952 to follow section 3's label, because "general trust money" is not a term of the Act. The current text is a draft the founder has not yet confirmed.
  2. *"Has invested money" means still invested at the end of the period.* If the investment was returned within the period, the statement keeps the single line "Trust balance held", which is then the whole amount held. The Client Trust Statement prints its three lines whenever it has an invested section, even at R0,00. The figures agree; the layout differs in that case.
  3. *The two documents are drawn at different dates.* The Statement of Account shows the position at the end of its period. The Client Trust Statement shows the position on the day it is generated. If anything is recorded after the period end, their totals differ. That is by design, and neither document says so in terms.
- **The rules.** Rules 1.39 and 1.41: the client is a trust creditor for invested money, and it is trust money. Rule 54.12.4: the account states "the amount owing to or by the client". The IRBA guide (procedure 8, p. 37) has the auditor check that "the amount owed to or by the client is clearly shown".
- **A caution on rule 54.12.** The rule is about the account given "within a reasonable time after the performance or earlier termination of any mandate". A Statement of Account issued in the middle of a matter is not strictly that account. The case for the three lines does not depend on the rule: a misleading figure is a problem in any client document. But Kazi does not mark which statement is the rule 54.12 account.
- **Known limits.** The firm's own list of statements (a firm screen, not a client document) still labels the general-only figure "Trust balance held" for such a client. A firm-edited template keeps its own text.
- **My view.** Accept. Certainty: medium to high.
- **Question 4.** (a) Do you approve the three lines as now printed, including "Held in the trust banking account (not invested)"? Yes / No. (b) Is it acceptable that the Statement of Account is drawn as at its period end and the Client Trust Statement as at the day it is generated, so their totals can differ? Should either document say so? Please say. (c) Must Kazi distinguish the account given at the end of a mandate (rule 54.12) from a statement issued mid-matter? Yes / No.

## 5. The Client Trust Statement lists every account the client ever used (FD-16)

- **What Kazi now does.** Unchanged. An old account where the client now has nothing still gets a row (all zeros) and its past movements. A closed account carries no "closed" marker; the optional marker from the first version was not built. See `phase95-exit/obs/docs/cts-mlambo.pdf.txt` (second row, all R0,00).
- **The rules.** Rule 54.12.1: all amounts received, appropriately explained. The document says it runs "from the first transaction to the date of this statement"; leaving an account out would hide movements. It is the client's own information, so POPIA raises no concern.
- **My view.** Accept. Certainty: high. Optional: add "(closed)" after a closed account's name.
- **Question 5.** Do you agree that every account the client ever used should be listed? Yes / No. Should a closed account be marked "(closed)"? Yes / No.

## Open wording items (founder to decide; your view is welcome)

1. The refund reminders should give each bank line its own month's deadline (section 2).
2. The unidentified-deposit blocker leaves out "move them to another trust account", because Kazi cannot move one (section 2).
3. "Held in the trust banking account (not invested)" as the first of the three lines (section 4).
4. Two more items sit in RG-1, section 4: the "final reconciliation" label on an earlier month of a closed account, and the printed-report note that still says estates are not in Kazi.

## Sign-off

| | Name | Decision (approve / approve with changes / reject) | Date | Signature |
|---|---|---|---|---|
| Attorney | | | | |
| Founder | | | | |

## Sources

- Legal Practice Act 28 of 2014, s86(2)–(5), s87(1), (3), (4): justice.gov.za/legislation/acts/2014-028.pdf (text read from a record current to 2026-11-04).
- LPC Rules, GenN 401 of 2018 (GG 41781), rules 1.39–1.41, 54.9, 54.10, 54.12, 54.13, 54.14.1, 54.14.8–54.14.10, 54.16, 54.17, 54.31–54.32: justice.gov.za/legislation/notices/2018/20180720-gg41781_gen401_LPArules.pdf (read in full for these rules).
- GenN 626 of 2020 (Government Gazette No. 43872, 6 November 2020, p. 272), amending rule 54.12 (copy kept "seven" years, was "five"): read in the gazette itself on 2026-12-05. Confirmed.
- IRBA, Guide for Registered Auditors: Engagements on Legal Practitioners' Trust Accounts (revised March 2020), procedures 4 (rule 54.10, p. 32), 8 (rule 54.12, pp. 36–37), 18 (rule 54.16, pp. 50–51), 19 (rule 54.17, pp. 51–53) and 27 (rules 54.31–54.33, pp. 64–66), and Appendix 6 (p. 91): read in full for these parts on 2026-12-05; rule 54.10 re-read in the guide's copy on 2026-12-07. The guide is audit guidance, not law, and predates GenN 626 of 2020.
- Full record of the re-check: `qa_cycle/evidence/phase95/legal/RG-e-source-recheck.md` (points A-4 and A-5 are Questions 1(d) and 1(e); C-3 is Question 4(c); D-1 is the rule 54.16.1 reminder).
- Founder rulings: `tasks/handover-2026-12-05b-attorney-pack-batch.md` (table at the top and items 1, 1b, 3, 4), `tasks/phase95-decisions.md` (header paragraphs of 2026-12-05), `tasks/phase95-review-backlog.md` (table "Open founder decisions from the attorney briefing packs").
- What was built: #1947 (final reconciliation of a closed account), #1948 (bank lines inside the window; carry forward), #1951 (three lines on a one-account statement; template pack legal-za v19), #1952 (wording; legal-za v20). Evidence folders: `qa_cycle/evidence/rg-a/`, `rg-a2/`, `rg-c/`, `rg-d/` (each README indexes its screenshots, statement text and check lists).
- Kazi design: `tasks/phase95-multiple-trust-accounts.md` (FD-6, FD-10, FD-16), `architecture/phase95-multiple-trust-accounts.md` §20.3.1.5 and X3, `adr/ADR-407-multi-account-client-statements.md`, `tasks/phase95-decisions.md` (D-45, D-46, D-166, D-172), `qa_cycle/evidence/phase95/678A/obs/README.md`, `681B/obs/round2/README.md`, `qa_cycle/evidence/fu95-2/README.md`, `fu95-4/README.md`.
