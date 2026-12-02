# 683B found, not fixed

| # | What | Where | Severity |
|---|---|---|---|
| (ref) | Carried by reference from 683A, not touched: F-683A-1 (lenient `LocalDate` binding, `?periodEnd=2026-02-29` → 200 for 02-28) | Spring MVC (global) | LOW |
| (none) | No new defect found outside the slice while building 683B | — | — |
| F-683B-1 | Deferred follow-up (CodeRabbit PR #1923 nitpick): `FirmMonthlyListService.list()` / `storedSummary()` load full `TrustFirmMonthlyList` entities, including the `accounts`/`lines` jsonb, to build summaries; a summary projection would avoid that. Perf only — one row per month (~12/year/tenant) | `books/TrustFirmMonthlyListRepository.java:13`, `FirmMonthlyListService.list/storedSummary` | LOW |
