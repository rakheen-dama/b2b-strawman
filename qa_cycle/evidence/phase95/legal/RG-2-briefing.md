# RG-2 — closing a trust account, and client statements across accounts (attorney briefing, 2026-12-04)

Adviser: Fable legal-adviser agent (sourced). **Status: awaiting attorney sign-off, then founder sign-off. Nothing here is released to a real firm until both sign.**

**Context.** Kazi now lets a firm keep several trust accounts and close one it no longer uses. A closed account takes no new entries; its history stays readable. Two client documents now cover every account a client's money sits on: the Statement of Account (fees, disbursements and trust activity for a matter and period) and the Client Trust Statement (the client's whole trust history). The founder ruled the design without legal advice; you are asked to confirm or correct it. Evidence paths are relative to `qa_cycle/evidence/`.

**How to read "certainty".** High = the text of the Act or Rules says it. Medium = my reading of the text, or audit practice. Low = my inference only.

## 1. What must be true before an account closes? (FD-6)

- **Kazi today.** The close is refused while any of these holds: a client ledger on the account is not zero (each client, not the net); an investment placed from or held in it is not withdrawn; a transaction awaits approval; a reconciliation is in draft; an unidentified deposit is open; the cashbook is not zero. If the last month is not reconciled, Kazi only warns: "The account's last reconciliation is for {date}. Reconcile the final month before you close it." See `phase95/678A/obs/05-close-blocked.png`, `13-close-warning.png`, `14-closed-row.png`.
- **The rules.** No rule covers closing one trust account while the firm keeps practising. The nearest text is for a firm that stops: rule 54.32 asks for a final list of trust creditors, confirmation that all are paid or taken over, and "a certificate of nil balance from the ... bank confirming that the trust banking account has been closed". Rule 54.14.9: no trust creditor's account may be in debit. Rule 54.10: records are balanced monthly. Rule 54.16.1: the firm tells the Council at once "the name and address of the bank or banks at which its trust banking account or accounts are kept", and then "any change in the name and address of such bank or banks". Section 86(5): interest on the account belongs to the Fund, so the last interest must be paid over. The IRBA guide (procedure 18, pp. 50–51) has the auditor compare the number and types of bank accounts held this year with last year and "follow up on bank accounts closed (completeness)".
- **Corrected against primary source on 2026-12-05.** Rule 54.16.1 was paraphrased too widely before ("any change in the bank or banks holding trust accounts"). Its words cover the name and address of the bank or banks where the trust banking account or accounts are kept. It does not mention the closing of one account, and it does not mention investment accounts. The IRBA quotation was missing the word "bank"; it is now exact. The recommendation and Question 1 are unchanged.
- **My view (inference).** The six blockers are right and go further than the rules ask. The weak point is the warning. After the close Kazi offers no new reconciliation on that account (`phase95-exit/obs/shots/679-5-reconciliation-A-closed.png`), so a final month left unreconciled stays unreconciled, and the firm-wide list for that month never locks (see RG-1, question 2). A zero cashbook also does not prove a zero bank balance: only the final bank statement does.
- **Recommendation: change one thing.** Certainty: medium. Either make an unreconciled month before the closing month a blocker, and allow one final reconciliation of the closed account against the bank's last statement; or keep the warning but allow that final reconciliation. Also add a reminder in the dialog: "Tell the Legal Practice Council if this changes the banks where you keep trust accounts (rule 54.16.1), and keep the bank's nil-balance confirmation." Certainty for the reminder: low to medium (rule 54.16.1 speaks of the name and address of the bank or banks, not of each account, and only of trust banking accounts).
- **Question 1:** (a) Are the six blockers sufficient? (b) Should an unreconciled final month block the close instead of warning? (c) Must the closed account get a final reconciliation to nil? Yes / No each.

## 2. Close-dialog wording, and discarding a draft reconciliation (D-45, D-46)

- **Kazi today.** Blocker texts: "{n} clients still hold money on this account: {names} and {k} more. Each client ledger must be zero." · "{n} investments placed from or held in this account haven't been withdrawn: {refs}." · "{n} transactions on this account are awaiting approval. Approve or reject them first." · "A reconciliation for {date} is in progress. Complete or discard it first." · "{n} unidentified deposits totalling {amount} are still open. Allocate them or pay them to the Fund first." · "The cashbook still shows {amount}. It must be zero before the account closes." A draft can now be discarded (added after the phase). The discard moves no money; it is refused while a statement line of that draft was recorded as a trust entry, until that line is unmatched, which reverses its entry. A completed reconciliation can never be discarded. See `fu95-2/obs/02-K-close-blocked.png`, `02-D-discard-dialog.png`, `02-D-discard-refused.png`. The server still accepts a reconciliation on a closed account; only the screens hide it (D-45).
- **The rules.** Rule 54.14.1 and section 87(1): proper accounting records. Nothing forbids abandoning an unfinished working paper, provided no posted entry is lost. Section 87(4)(a): unidentified money goes to the Fund only "after the second annual closing of the accounting records" following its deposit.
- **Recommendation.** Accept the discard rules and "Complete or discard it first." Certainty: medium to high. **Change (small)** the unidentified-deposit sentence so it does not push an early payment to the Fund: "Allocate them, move them to another trust account, or pay them to the Fund when section 87(4) allows." Certainty: low; this depends on whether Kazi can move such a deposit, which the founder should confirm.
- **Question 2:** (a) Do you approve the six blocker texts, with the change above? (b) Is discarding a draft reconciliation under these rules consistent with keeping proper records? Yes / No each.

## 3. Layout and wording of a statement that covers several accounts (FD-10, D-166)

- **Kazi today.** With two or more accounts both documents print a table "Trust accounts" with columns "Account", "Opening balance", "General balance", "Invested (section 86(4))", "Total held in trust"; then "Total held in trust, all accounts: {amount}"; then the movements with an "Account" column. Accounts are named "{name} · ••••{last four digits}". The Statement of Account summary ends "Of the total held in trust, general trust money: {amount}". With one account nothing changed. See `fu95-4/obs/S/Dlamini-Client.pdf` (and `.pdf.txt`), `phase95-exit/obs/docs/cts-mlambo.pdf`.
- **The rules.** Rule 54.12 (as amended by GenN 626 of 2020, GG 43872 p. 272): "within a reasonable time after the performance or earlier termination of any mandate" the firm accounts to the client in writing, with all amounts received "appropriately explained", all payments, all fees, and "the amount owing to or by the client"; a copy is kept seven years. Rule 54.17.2: the client confirms, or is told of, a section 86(4) investment in writing. No rule prescribes a layout or asks for a split by bank account. Rule 1.41: invested money is still trust money.
- **Corrected against primary source on 2026-12-05.** GenN 626 of 2020 was read in the gazette itself. It changes one word in the opening of rule 54.12 ("five" becomes "seven" years); the list of what the account must contain (rules 54.12.1 to 54.12.4) is unchanged from 2018. So "as substituted" now reads "as amended", and the rule's opening words are quoted, because they show the rule is about the account given when a mandate ends. The recommendation and Question 3 are unchanged.
- **Recommendation: accept the layout; change three labels.** Certainty: medium (plain-language judgement, not rule text).
  1. "Opening balance" is general money only, while the last column includes invested money, so a row does not add up for a client with money already invested. Rename it "Opening general balance".
  2. "general trust money" is not a term of the Act. Proposed: "Of the total held in trust, held in the trust banking accounts (not invested): {amount}".
  3. The Client Trust Statement header reads "Trust Account: {firm} — Section 86(2) trust account" even when several accounts and invested money follow. Proposed with two or more accounts: "Trust accounts: {n}, listed below".
- **Question 3:** Do you approve the layout, "Total held in trust, all accounts", and each of the three label changes? Yes / No each.

## 4. One account: "Trust balance held: R0,00" beside money invested under section 86(4) (open point)

- **Kazi today.** For a client on one account, the Statement of Account summary line "Trust balance held" counts general money only. Invested money appears higher up as "Invested on your instruction (section 86(4)): {amount}". A client with R20 000 of which R5 000 is invested reads "Trust balance held: R15 000,00"; with all of it invested the line reads R0,00. The Client Trust Statement shows general plus invested. See `fu95-4/obs/S/SoloInvest-Client.pdf.txt`.
- **The rules.** Rules 1.39 and 1.41: the client is a trust creditor for invested money, and it is trust money. Rule 54.12.4: the account states the amount owing to the client.
- **My view (inference).** Every figure is on the page, so the document is not false. The summary is what a client reads, and "Trust balance held: R0,00" tells a client with invested money that the firm holds nothing. The two documents also disagree. That is misleading enough to fix.
- **Recommendation: change.** Certainty: medium to high. When the client has invested money, print three summary lines: "General trust money: {amount}", "Invested on your instruction (section 86(4)): {amount}", "Total held in trust: {amount}". Statements for clients with no invested money stay exactly as they are.
- **Question 4:** Is "Trust balance held: R0,00" beside invested money acceptable as it stands? Yes / No. If no, do you approve the three lines? Yes / No.

## 5. The Client Trust Statement lists every account the client ever used (FD-16)

- **Kazi today.** An old account where the client now has nothing still gets a row (all zeros) and its past movements. A closed account carries no "closed" marker. See `phase95-exit/obs/docs/cts-mlambo.pdf.txt` (second row, all R0,00).
- **The rules.** Rule 54.12.1: all amounts received, appropriately explained. The document says it runs "from the first transaction to the date of this statement"; leaving an account out would hide movements. It is the client's own information, so POPIA raises no concern.
- **Recommendation: accept.** Certainty: high. Optional: add "(closed)" after a closed account's name.
- **Question 5:** Do you agree that every account the client ever used should be listed? Yes / No.

## Sign-off

| | Name | Decision (approve / approve with changes / reject) | Date | Signature |
|---|---|---|---|---|
| Attorney | | | | |
| Founder | | | | |

## Sources

- Legal Practice Act 28 of 2014, s86(2)–(5), s87(1), (3), (4): justice.gov.za/legislation/acts/2014-028.pdf (text read from a record current to 2026-11-04).
- LPC Rules, GenN 401 of 2018 (GG 41781), rules 1.39–1.41, 54.9, 54.10, 54.12, 54.13, 54.14.1, 54.14.8–54.14.9, 54.16, 54.17, 54.31–54.32: justice.gov.za/legislation/notices/2018/20180720-gg41781_gen401_LPArules.pdf (read in full for these rules).
- GenN 626 of 2020 (Government Gazette No. 43872, 6 November 2020, p. 272), amending rule 54.12 (copy kept "seven" years, was "five"): read in the gazette itself on 2026-12-05. Confirmed.
- IRBA, Guide for Registered Auditors: Engagements on Legal Practitioners' Trust Accounts (revised March 2020), procedures 8 (rule 54.12, pp. 36–37), 18 (rule 54.16, pp. 50–51), 19 (rule 54.17, pp. 51–53) and 27 (rules 54.31–54.33, pp. 64–66): read in full for these parts on 2026-12-05. The guide is audit guidance, not law, and predates GenN 626 of 2020.
- Full record of the re-check: `qa_cycle/evidence/phase95/legal/RG-e-source-recheck.md`.
- Kazi: `tasks/phase95-multiple-trust-accounts.md` (FD-6, FD-10, FD-16), `architecture/phase95-multiple-trust-accounts.md` §20.3.1.5 and X3, `adr/ADR-407-multi-account-client-statements.md`, `tasks/phase95-decisions.md` (D-45, D-46, D-166, D-172), `tasks/phase95-review-backlog.md` (#1930 review rows), `qa_cycle/evidence/phase95/678A/obs/README.md`, `681B/obs/round2/README.md`, `qa_cycle/evidence/fu95-2/README.md`, `fu95-4/README.md`.
