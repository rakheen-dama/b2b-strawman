# Phase 95 ideation — more than one trust account (2026-11-28)

**Lighthouse:** SA small/medium law firms (legal-za only). Trigger: D-134. #1902 showed the firm UI is primary-account-only, while money on a second account is counted on the dashboard.

## Decision rationale
- Options were (a) block a second general trust account (~2 h) or (b) support it properly. **Founder: (b), with switching.**
- The scout showed the backend is already per account (every write takes an explicit id). The gap is the firm UI, plus:
  - account management (no edit/close/set-primary UI; a closed primary holds the index slot forever; 500 on duplicate primary);
  - statements that print one account;
  - approvals on a second account that nobody can see.
- **Estimate revised from "1–2 days" to roughly a week (7 epics, 10–13 slices).** The first guess counted only the account picker.
- A GENERAL + SECTION_86 pair already counts as two banking accounts, so existing firms can hit this today.

## Founder preferences
- **Client-facing views aggregate:** total across accounts plus a per-account breakdown on the client tile, Trust tabs, SoA and CTS. Bank-side screens switch account.
- **The A→B client transfer between trust accounts is deferred** to a later phase.
- **The small fixes ship first, as separate PRs:**
  - D-135: Diary Edit/Reopen, block court-date writes on closed matters, restore the postpone reason;
  - portal 14-day card.

## Domain notes (LPC Rule 54, via Perplexity; L-1 still with the legal advisor)
- Rule 54.16.1: "trust banking account or accounts". Multiple s86(2) accounts are allowed; the Council is notified of the banks.
- Bank reconciliation is **per account**. The monthly trust-creditor list (54.15.1) is compared with the **aggregate** trust funds. The annual audit is firm-level.
- Kazi keeps monthly lists per account (V25). **L-1:** is a firm-wide list required? Phase 95 builds a derived firm-wide view either way.
- No reliable data on how common multiple accounts are (conveyancers and multi-bank firms are the likely users).

## Corrections made during the conversation
- "Closed accounts can't hold balances" was wrong. Close checks the **sum** of client ledgers, so offsetting balances can remain. Phase 95 E1 tightens the check to every ledger at zero.

## Roadmap
- Phase 94 (AI egress guard) is architected and ready to build. Phase 95 is this one.
- Later candidates: an inter-account trust transfer; account labels in the portal; branch/office modelling; POPIA s22 breach register (still open from the Phase 93 ideation).
