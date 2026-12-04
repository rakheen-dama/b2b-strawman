# FU-95-9 — uncleared flash timers (F-682A-8)

Branch `fix/frontend-uncleared-flash-timers`, code head `eeace203a`.

## Red (code at main `0f730550e`, new test only)

`pnpm exec vitest run __tests__/components/invoices/use-invoice-detail-copy-timer.test.ts`

```
 FAIL  ... > leaves no timer running once the page unmounts before the 2 s are up
AssertionError: expected 1 to be +0 // Object.is equality
 ❯ use-invoice-detail-copy-timer.test.ts:81:32
     79|     unmount();
     81|     expect(vi.getTimerCount()).toBe(0);

 FAIL  ... > restarts the 2 s on a second copy instead of stacking timers
AssertionError: expected 2 to be 1 // Object.is equality
 ❯ use-invoice-detail-copy-timer.test.ts:90:32
     89|     await act(async () => result.current.handleCopyPaymentLink());
     90|     expect(vi.getTimerCount()).toBe(1);

 Test Files  1 failed (1)
      Tests  2 failed | 1 passed (3)
```

Why a timer count and not "state update after unmount": React 19 drops a `setState` on an
unmounted component silently, so there is nothing to observe in-process. The CI failure
(`ReferenceError: window is not defined`, run 46793747046) needs the environment torn down
while the timer is pending, which is timing-dependent. "No timer outlives the component" is
the deterministic precondition: with it, the CI failure cannot occur.

## Green (`eeace203a`)

```
 Test Files  2 passed (2)      # copy-timer test + hooks/use-flash-timer.test.ts
      Tests  8 passed (8)
```

## FE-GATE at `eeace203a` (node v20.11.1, /opt/homebrew/bin/pnpm, `rm -rf .next` first)

| Step | Result |
|---|---|
| `pnpm lint` | exit 0 — 0 errors, 74 warnings (main baseline; the one on a changed file, `CustomFieldSection.tsx` unused `ValidationError`, is on main too) |
| `pnpm typecheck` | exit 0 |
| `pnpm format:check` | exit 0 |
| `pnpm test` | exit 0 — 595 files, 6452 passed + 2 skipped (main 6444 + 2; +8 new) |
| `pnpm build` | exit 0 |

## Round 2 — CodeRabbit Minor (`hooks/use-flash-timer.ts:24`), code head `70d37ad44`

An awaited action resolving after unmount (e.g. a failed download in `documents-panel`) called
`flash` after the unmount cleanup had run and left a new timer. The hook now tracks mounted state
(set true on every effect run, false in cleanup — StrictMode-safe) and `flash` is a no-op once
unmounted.

Red (round-1 hook, new test):

```
 × starts no timer when called after unmount (an async action that resolved late) 4ms
AssertionError: expected 1 to be +0 // Object.is equality
 ❯ __tests__/hooks/use-flash-timer.test.ts:46:32
      Tests  1 failed | 6 passed (7)
```

A second new test ("still works after a StrictMode mount, cleanup and re-mount") fails on the naive
variant (`useRef(true)`, never set true in the effect body): checked by swapping it in temporarily,
`1 failed | 6 passed`. Green with the fix: both files 10/10.

Gate at `70d37ad44`: lint exit 0 (0 errors, 74 warnings, baseline), typecheck 0, format:check 0,
test exit 0 — 595 files, **6454 passed + 2 skipped** (main 6444 + 2; +10), build 0.

Portal/packages: no file changed, no gate run. E2E: not run — no user-visible behaviour change
(same messages, same durations; see the PR for the one edge: a repeat save/copy now keeps its full window).
