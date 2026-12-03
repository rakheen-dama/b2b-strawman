# G95-1 — full or masked account numbers in the Section 35 auditor export (legal opinion, 2026-12-03)

Adviser: Fable legal-adviser agent (sourced). **Status: orchestrator applied the safe default (no change); founder sign-off pending.**

**Recommendation (a):** full trust banking and s86(4) investment account numbers in the auditor export; `name · ••••last4` everywhere else. Restrict who can generate the export rather than producing a masked variant.

**Certainty:** high that full numbers are appropriate and lawful; medium that the text strictly requires them (no rule says the audit pack must show the full number — inference from the prescribed forms and audit practice).

**Reasons**
1. LPC Rules Schedule 8 (Annual Statement on Trust Accounts, as amended GenN 70 of 2021) heads the s86(2)/(3) schedules "Trust Banking Account at <Bank>, Branch Code No. <code> and Account No. <no>", one schedule per trust bank account.
2. Schedule 7B item 14.3 (Fidelity Fund certificate application) requires bank, branch, branch code and account number; item 14.5 authorises banks to certify it.
3. Rule 54.22: the firm gives the auditor access to the records the auditor "may deem necessary"; rule 54.6.3 and LPA s87(1): records hold particulars of all s86(3)/(4) investments.
4. Inference: last four digits cannot support bank confirmations or matching each s86(4) investment (collisions across many investment accounts at one bank).
5. Soft spot: the s86(4) interest schedule in Schedule 8 names only the bank, not the account number.

**POPIA (adviser's analysis):** disclosure to the appointed auditor rests on s11(1)(c) (legal obligation: LPA s87, rules 54.20–54.24) and s15 compatibility; s10 minimality is met for this purpose; the exposure is s19 security of the exported file.

**Residual risk / follow-up:** gate the export behind trust-management permission, audit-log each generation, mark the file confidential (backlog). IRBA guide read only in extract; a one-line check with an LPC trust auditor would close the s86(4) point.

**Sources:** LPA 28 of 2014 s86–s87, s91(4) (justice.gov.za/legislation/acts/2014-028.pdf); LPC Rules GenN 401 of 2018 rules 54.6.3, 54.14–54.24, Schedule 7B (justice.gov.za/legislation/notices/2018/20180720-gg41781_gen401_LPArules.pdf); Schedule 8 as amended GenN 70 of 2021 (gov.za/sites/default/files/gcis_document/202103/44190gen70.pdf); IRBA Guide for RAs, Appendix 6 (extracts); POPIA ss10, 11(1)(c), 15, 19.
