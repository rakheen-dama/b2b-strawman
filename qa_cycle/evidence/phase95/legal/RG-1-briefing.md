# RG-1 — firm-wide monthly trust creditors list (attorney briefing, 2026-12-04)

Adviser: Fable legal-adviser agent (sourced). **Status: awaiting attorney sign-off, then founder sign-off. Nothing here is released to a real firm until both sign.**

**Context.** Kazi now lets a firm keep several trust accounts: section 86(2) banking accounts and section 86(3) / 86(4) investment accounts. Each account is reconciled on its own every month, and completing that reconciliation locks that account's list of trust creditors. On top of this Kazi shows one page, "Trust creditors, all accounts", which adds every account's list together and compares the total with the money in all the accounts. When the last account for a month locks, Kazi stores that firm-wide list permanently. The founder ruled this design without legal advice; you are asked to confirm or correct it. Evidence paths are relative to `qa_cycle/evidence/`.

**How to read "certainty".** High = the text of the Act or Rules says it. Medium = my reading of the text, or audit practice. Low = my inference only.

## 1. One firm-wide list each month, or is a list per account enough? (FD-1 / L-1)

- **Kazi today.** Both. A locked list per account, and one firm-wide list (people merged across accounts, general plus invested money) compared with "Trust banking accounts" plus "Investment accounts". See `phase95/683B/obs/05-oct-page-stored.png` and `phase95/683B/obs/06-A-oct-monthly-list.png`.
- **The rules.** Rule 54.15.1: every firm extracts monthly "a list showing all persons on whose account money is held", totals it, and compares the total with "the total of the balance standing to the credit of the firm's trust banking account, trust investment account and amounts held by it as trust cash, in the estates of deceased persons and other trust assets". Rule 54.14.8 sets a firm-wide floor "at any date": the money in the "trust banking account, trust investment account and trust cash" must "not be less than" the trust creditors' credit balances "shown in its accounting records". Rule 1.39 makes a person a trust creditor for invested money too. Rule 54.16.1 speaks of "trust banking account or accounts", so several accounts are allowed. Schedule 8 reports trust creditors and trust funds as firm totals. The IRBA guide (procedure 11, p. 41) has the auditor, at the year-end and one other date, "agree the total of the trust ledger credit balances with the aggregate of" the balances in "trust bank accounts", in "savings accounts, in terms of Sections 86(3) and 86(4)", and "Trust cash on hand".
- **Corrected against primary source on 2026-12-05.** An earlier version of this pack said rule 54.14.8 sets "the same" test as rule 54.15.1. It does not quite. Rule 54.14.8 is a one-way floor (money not less than creditors) over three things: banking accounts, investment accounts and trust cash. Rule 54.15.1 is a monthly comparison over five: those three plus estate money and other trust assets. The recommendation and Question 1 are unchanged. The IRBA quotation is now confirmed from the guide itself.
- **My reading (inference).** The rule describes one list of all persons against the aggregate. No rule mentions a list per bank account. Per-account lists are a sound working paper for each bank reconciliation, but on their own they do not show the rule 54.15.1 comparison.
- **Recommendation: accept.** Certainty: high that the firm-wide comparison is required; medium that a set of per-account lists alone would fall short.
- **One gap to note.** Kazi's comparison leaves out trust cash, estate money and other trust assets. The page says only "Trust cash is not recorded in Kazi". **Change (small):** "Trust cash, estate money and other trust assets are not recorded in Kazi. Add them to this comparison yourself." Certainty: medium.
- **Question 1:** Do you agree that rule 54.15.1 requires one firm-wide list compared with all trust money, and that Kazi's firm-wide list, built from the per-account lists, meets it? Yes / No.

## 2. Which accounts belong in a month? (FD-11, P-11)

- **Kazi today.** An account is in the month unless it closed before the month began, or opened after the month end and has no entries. An account closed during the month stays in. See `phase95/683A/obs/04-page-oct-C-closed-in-month.png` and `04-page-nov-after-C-closed-before.png`.
- **The rules.** Rule 54.15.1 wants all persons and all trust money. Nothing says how to treat an account open for part of a month. The Kazi rule never drops money, which is the safe side. Certainty: medium (inference).
- **Problem A — the month an account closes (my inference, not observed end to end).** Kazi stamps the close with today's date. A reconciliation cannot be made for a month that has not ended, and a closed account offers no new reconciliation (`phase95-exit/obs/shots/679-5-reconciliation-A-closed.png`). So the closing account can never be locked for its closing month, and the firm-wide list for that month is never stored. Rule 54.10 requires the records to be balanced monthly; the closing month is a month. **Change:** allow a final reconciliation of a closed account up to its closing month, or treat an account closed at nil with no later entries as locked at nil. Engineering should confirm the gap first. Certainty: medium.
- **Problem B — an account taken over from another system (P-11).** For months before the cut-over, Kazi lists the account as "Not locked — this account's reconciliation for the month is not complete" with no money, and never stores a firm list. Not storing is right: Kazi does not hold that month. The sentence is wrong: the reconciliation was done in the old system. The page total for such a month also looks firm-wide but is not. **Change:** for those months show "Before take-on: this account's records for this month are in the firm's previous system. The totals below do not include it." Certainty: medium (inference; rule 54.9 keeps the old records for seven years wherever they sit).
- **Question 2:** (a) Is the in-scope rule acceptable? (b) Must an account that closes mid-month still get a final reconciliation and appear in a locked firm list for that month? (c) Do you accept the proposed "Before take-on" sentence? Yes / No each.

## 3. No stored firm list when an entry lands between two accounts' locks (P-1)

- **Kazi today.** Example: account A's November list locks; then a section 86(3) placement dated in November moves money from A to investment account I; then I locks. A's frozen list still holds the money and so does I's. Kazi stores no firm list for November, ever. The page keeps showing the figures with a non-zero "Difference" (−R1 500,00 in the test) and the sentence "Not stored: an entry dated in or before this month was recorded after one of the accounts was locked." The late entry is listed under "Entered after a list was locked". See `phase95/683B/obs/14-nov-page-not-stored.png`. The founder chose this over "always store, with the late entries beside it".
- **The rules.** Rule 54.15.1: a list is extracted monthly. Rule 54.15.2: the balance listed for each person is also noted "in some permanent, prominent and clear manner in the ledger account from which the balance was extracted". Rule 54.15.3 (as amended by GenN 626 of 2020, GG 43872 p. 272): each list is "part of the accounting records of the firm to be retained for the ... seven-year period referred to in accounting rule 54.9". Rule 54.14.8: money must not be less than the credit balances "shown in its accounting records". Rule 54.14.10: if the money is less, the firm must "immediately report in writing to the Council", with a written explanation and proof that it was put right. Rule 54.10: records are in time if written up by the last day of the following month, so late entries dated in the month are expected. The IRBA guide (procedure 16, p. 48) has the auditor check that "all trust creditor lists that should have been extracted for the period under review are available", that lists were extracted "at least monthly", and that each list shows "evidence of having been agreed or reconciled to the total of trust funds".
- **Corrected against primary source on 2026-12-05.** GenN 626 of 2020 was read in the gazette itself. It changes one word in rule 54.15.3 ("five" becomes "seven"); it is an amendment, not a new rule, so "as substituted" now reads "as amended". Rule 54.15.2, the wording of rule 54.14.8 and the IRBA procedure were added because they bear on this question; they were not in the earlier version. The IRBA guide was written before the amendment and still says five years; the gazette governs. The recommendation and Question 3 are unchanged.
- **My view (inference).** Two risks. First, the firm has no retained firm-wide list for that month, only per-account lists that do not add up to the trust money. Second, the page shows a "Difference" that is a timing artefact, not a shortfall; an inspector or auditor may read it as a rule 54.14.8 breach.
- **Recommendation: change.** Certainty: medium. Store a firm list for every month once all accounts are locked. Where late entries exist, store the locked figures, the late entries, and the resulting true position with a nil difference, labelled as such. If the founder keeps the current design, then at least (i) say plainly that the difference is not a shortfall, and (ii) give the firm a way to save or print the month's list.
- **Question 3:** Is it acceptable that a month has no retained firm-wide list in this case? Yes / No. If no: is a stored list that shows the late entries beside the locked figures acceptable? Yes / No.

## 4. Wording

| Text on screen | View | Proposed |
|---|---|---|
| "Trust creditors, all accounts" (title; "As at {date} · Rule 54.15") | Accept. "Trust creditor" is the rules' own term (rule 1.39). High | — |
| "No trust account was open in this month." | Accept. Medium | — |
| "Not stored: an entry dated in or before this month was recorded after one of the accounts was locked." | Change. "Not stored" does not say what, or what to do. Medium | "No locked firm-wide list for this month. An entry dated in or before this month was recorded after an account's list was locked. The difference shown comes from that timing, not from a shortfall. See 'Entered after a list was locked'." |
| "Not stored: the accounts' locked lists do not add up to the trust money held." | Change. This one may be a real shortfall and should say so. Medium | "No locked firm-wide list for this month. The accounts' locked lists do not add up to the trust money held. Investigate now: a shortfall must be reported to the Legal Practice Council (rule 54.14.10)." |
| "Not locked — this account's reconciliation for the month is not complete" | Accept, except for take-on months (question 2). Medium | — |

- **Question 4:** Do you approve each row as proposed? Yes / No per row.

## Sign-off

| | Name | Decision (approve / approve with changes / reject) | Date | Signature |
|---|---|---|---|---|
| Attorney | | | | |
| Founder | | | | |

## Sources

- Legal Practice Act 28 of 2014, s86(2)–(5), s87(1), (3), (4): justice.gov.za/legislation/acts/2014-028.pdf (text read from a record current to 2026-11-04).
- LPC Rules, GenN 401 of 2018 (GG 41781), rules 1.37–1.41, 54.9, 54.10, 54.14.8–54.14.11, 54.15, 54.16, Schedule 8: justice.gov.za/legislation/notices/2018/20180720-gg41781_gen401_LPArules.pdf (read in full for these rules).
- GenN 626 of 2020 (Government Gazette No. 43872, 6 November 2020, p. 272), amending rule 54.15.3 ("five" to "seven" years): read in the gazette itself on 2026-12-05. Confirmed.
- IRBA, Guide for Registered Auditors: Engagements on Legal Practitioners' Trust Accounts (revised March 2020), procedures 11 (rule 54.14.8, pp. 40–43), 12 (rule 54.14.10, p. 44) and 16 (rule 54.15, pp. 47–49), and Appendix 6 (pp. 91–100): read in full for these parts on 2026-12-05. The guide is audit guidance, not law, and predates GenN 626 of 2020.
- Full record of the re-check: `qa_cycle/evidence/phase95/legal/RG-e-source-recheck.md`.
- Kazi: `tasks/phase95-multiple-trust-accounts.md` (FD-1, FD-11, P-1, P-11), `adr/ADR-408-firm-wide-monthly-trust-creditor-position.md`, `tasks/phase95-decisions.md` (D-214, D-215, D-218), `qa_cycle/evidence/phase95/683A/obs/README.md`, `683B/obs/README.md`.
