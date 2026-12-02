import { defineConfig, devices } from "@playwright/test";

const authMode = process.env.E2E_AUTH_MODE || "mock";
if (authMode !== "mock") {
  throw new Error(
    `Legal lifecycle suite only supports mock auth (E2E_AUTH_MODE="${authMode}" is unsupported)`
  );
}

/**
 * The Phase 92 exit month (652E, ruling D-12): its own project, not part of the default
 * lifecycle run. It posts back-dated entries on the seeded primary trust account and is single-shot
 * per stack, so it runs alone on a fresh stack: `pnpm test:e2e:exit-month` (= `--project exit-month`).
 * `pnpm test:e2e:legal-lifecycle` runs `--project chromium`, which ignores it.
 */
const EXIT_MONTH_SPEC = "**/trust-balanced-month.spec.ts";

/**
 * The Phase 93 take-on capstone (660A, P-14): its own project, not part of the default lifecycle
 * run. It takes a whole fictional firm on (clients, matters, the trust position, debtors) and
 * reconciles the first post-cutover month — all committed, so it is single-shot per stack and runs
 * alone on a fresh stack: `pnpm test:e2e:take-on` (= `--project take-on`). `chromium` ignores it.
 */
const TAKE_ON_SPEC = "**/take-on.spec.ts";

/**
 * The Phase 95 capstone (684A, P-16): its own project, not part of the default lifecycle run. One
 * firm with two banking accounts and one s86(4) investment account, a month posted, reconciled and
 * locked on all three, the firm list stored, then B made primary and A closed — all committed, so it
 * is single-shot per stack and runs alone on a fresh stack: `pnpm test:e2e:two-accounts`
 * (= `--project two-accounts`). `chromium` ignores it, so the default seed stays single-account for
 * every other suite.
 */
const TWO_ACCOUNTS_SPEC = "**/trust-two-accounts.spec.ts";

export default defineConfig({
  testDir: "./tests/legal-lifecycle",
  snapshotPathTemplate: "{testDir}/../../screenshots/legal-lifecycle/{arg}{ext}",
  // 10 min per run. The take-on project (660A) measured ~2 min end to end on a fresh stack, so it
  // fits without raising this.
  globalTimeout: 600_000,
  timeout: 30_000,
  // No retries: the lifecycle is one serial chain whose records are named per run, not per
  // attempt (helpers/legal-lifecycle.ts run state). A retried group would re-create the same
  // clients/matters and break the "No Conflict" checks and exact-name lookups (628E).
  retries: 0,
  workers: 1,
  expect: {
    toHaveScreenshot: {
      maxDiffPixelRatio: 0.01,
      animations: "disabled",
    },
  },
  use: {
    baseURL: process.env.PLAYWRIGHT_BASE_URL || "http://localhost:3000",
    // Product "today" is South African time (G88-F49); PW_TIMEZONE overrides for boundary runs.
    timezoneId: process.env.PW_TIMEZONE ?? "Africa/Johannesburg",
    screenshot: "only-on-failure",
    trace: "on-first-retry",
  },
  projects: [
    {
      name: "chromium",
      testIgnore: [EXIT_MONTH_SPEC, TAKE_ON_SPEC, TWO_ACCOUNTS_SPEC],
      use: {
        ...devices["Desktop Chrome"],
        deviceScaleFactor: 2,
      },
    },
    {
      name: "exit-month",
      testMatch: EXIT_MONTH_SPEC,
      use: {
        ...devices["Desktop Chrome"],
        deviceScaleFactor: 2,
      },
    },
    {
      name: "take-on",
      testMatch: TAKE_ON_SPEC,
      use: {
        ...devices["Desktop Chrome"],
        deviceScaleFactor: 2,
      },
    },
    {
      name: "two-accounts",
      testMatch: TWO_ACCOUNTS_SPEC,
      use: {
        ...devices["Desktop Chrome"],
        deviceScaleFactor: 2,
      },
    },
  ],
});
