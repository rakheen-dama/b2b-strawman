import { test, expect } from "@playwright/test";
import { getPortalJwt, loginAsPortalContact } from "../../helpers/auth";
import { todayInSA } from "@b2mash/shared/date";
import {
  RUN_ID,
  SEED,
  addDaysIso,
  cancelCourtDate,
  interruptPrescription,
  portalApiGet,
  postponeCourtDate,
  scheduleAcmeCourtDate,
  startAcmePrescription,
} from "../../helpers/firm-api";

/**
 * Portal client-POV 90-day lifecycle: Day 45 → Day 75
 * (checkpoints 7–9 of `qa/testplan/demos/portal-client-90day-keycloak.md`).
 *   - Day 45: the client opens the seeded SENT fee note; with no PSP there is no online payment
 *   - Day 60: the client downloads the seeded Statement of Account from the matter page
 *   - Day 75: the firm's court date and prescription reach the client's Diary dates, sanitised
 *     (Phase 89 633C, §5b row 19); no mark-read (decision 7)
 *
 * Phase 88 628G: reads the boot-seed rows only (INV-0001 SENT, the shared Statement of Account on
 * Website Redesign — compose/seed/seed.sh Steps 9 and 11); nothing here changes them. Day 75
 * creates run-unique court dates and a prescription and clears them out of the default Diary dates
 * view again (helpers/firm-api.ts).
 *
 * Day 45 payment (scenario 45.4–45.8, E.9) is the Payments mandate exemption (CLAUDE.md §6): the
 * e2e profile has no PSP — MockPaymentGateway is @Profile({"local","dev","keycloak","test"})
 * (integration/payment/MockPaymentGateway.java:34) and MockPaymentController
 * @Profile({"local","dev","keycloak"}) (:40) — so a SENT fee note has no paymentUrl and the portal
 * asks the client to contact the firm. The test asserts exactly that state.
 *
 * Strict: nothing is soft-asserted or skipped at runtime; SKIP_PORTAL_BASELINES=true is the only
 * opt-out.
 */

const PORTAL_EMAIL = process.env.PORTAL_CONTACT_EMAIL || SEED.contactEmail;
const SKIP = process.env.SKIP_PORTAL_BASELINES === "true";

test.describe
  .serial("Day 45–75 — Portal Client Lifecycle (Checkpoints 7–9)", () => {
  test.beforeAll(() => {
    test.skip(
      SKIP,
      "SKIP_PORTAL_BASELINES=true — portal e2e disabled (no seeded stack).",
    );
  });

  test.beforeEach(async ({ page }) => {
    const jwt = await getPortalJwt(PORTAL_EMAIL);
    expect(
      jwt,
      `portal JWT for ${PORTAL_EMAIL}: stack up, contact seeded, and neither magic-link cap hit ` +
        `(3 tokens per contact per 5 min, DB; 3 request-link calls per email per 15 min, in-memory)`,
    ).toBeTruthy();
    await loginAsPortalContact(page, jwt!);
  });

  // ── Checkpoint 7 — Day 45: fee note ────────────────────────────────────
  test("Day 45: Client opens the seeded SENT fee note", async ({ page }) => {
    await page.goto("/invoices");
    await expect(
      page.getByRole("heading", { level: 1, name: "Fee notes" }),
    ).toBeVisible();
    await page
      .getByRole("table", { name: "Fee Note list" })
      .getByRole("link", { name: SEED.feeNoteSentNumber, exact: true })
      .click();

    await expect(
      page.getByRole("heading", {
        level: 1,
        name: SEED.feeNoteSentNumber,
        exact: true,
      }),
    ).toBeVisible();
    await expect(
      page.getByRole("heading", { level: 2, name: "Line Items" }),
    ).toBeVisible();
    await expect(
      page.getByRole("button", {
        name: `Download ${SEED.feeNoteSentNumber} as PDF`,
      }),
    ).toBeVisible();

    await expect(page).toHaveScreenshot("day-45-invoice-detail.png", {
      fullPage: true,
      animations: "disabled",
    });
  });

  test("Day 45: SENT fee note offers no online payment without a PSP", async ({
    page,
  }) => {
    // Payments mandate exemption — see the file header.
    await page.goto("/invoices");
    await page
      .getByRole("table", { name: "Fee Note list" })
      .getByRole("link", { name: SEED.feeNoteSentNumber, exact: true })
      .click();
    await expect(
      page.getByRole("heading", {
        level: 1,
        name: SEED.feeNoteSentNumber,
        exact: true,
      }),
    ).toBeVisible();

    await expect(
      page.getByText(`Contact ${SEED.orgName} to arrange payment`),
    ).toBeVisible();
    await expect(page.getByRole("link", { name: "Pay Now" })).toHaveCount(0);
    await expect(page.getByTestId("invoice-payment-inline-banner")).toHaveCount(
      0,
    );

    await expect(page).toHaveScreenshot("day-45-invoice-no-psp.png", {
      fullPage: true,
      animations: "disabled",
    });
  });

  // ── Checkpoint 8 — Day 60: Statement of Account ────────────────────────
  test("Day 60 [legal-za]: Client downloads the Statement of Account from the matter page", async ({
    page,
    request,
  }) => {
    await page.goto("/matters");
    await expect(
      page.getByRole("heading", { level: 1, name: "Your matters" }),
    ).toBeVisible();
    // By name, not `.first()`: the default-config specs create more matters for Acme Corp.
    await page
      .locator("main")
      .locator('a[href^="/matters/"]')
      .filter({ has: page.getByText(SEED.matter, { exact: true }) })
      .click();
    await expect(
      page.getByRole("heading", { level: 1, name: SEED.matter, exact: true }),
    ).toBeVisible();
    // The matter page renders sections, not tabs (scenario 60.2's "Documents tab").
    await expect(
      page.getByRole("heading", { level: 2, name: "Documents" }),
    ).toBeVisible();

    // The button is "Download <file name>"; SEED.statementFile is anchored at both ends.
    const download = page.getByRole("button", {
      name: new RegExp(`^Download ${SEED.statementFile.source.slice(1)}`),
    });
    // `.first()`: a reseeded stack may carry an older statement too; the newest is listed first.
    await expect(download.first()).toBeVisible();

    // The button presigns the download (audited as portal.document.downloaded, which Day 90
    // reads) and opens the presigned URL in a new tab.
    const presigned = page.waitForResponse(
      (r) => r.url().includes("/presign-download") && r.ok(),
    );
    const popup = page.waitForEvent("popup");
    await download.first().click();
    const { presignedUrl } = (await (await presigned).json()) as {
      presignedUrl: string;
    };
    await (await popup).close();
    const pdf = await request.get(presignedUrl);
    expect(pdf.ok()).toBe(true);
    expect((await pdf.body()).subarray(0, 5).toString("latin1")).toBe("%PDF-");

    await expect(page).toHaveScreenshot("day-60-document-downloaded.png", {
      fullPage: true,
      animations: "disabled",
    });
  });

  // ── Checkpoint 9 — Day 75: court date + prescription on Diary dates ────
  // Phase 89 633C closes §5b row 19 (633B built the sync — ADR-363). The firm schedules a hearing
  // and starts a prescription on Website Redesign (owned by Acme) with firm-only judge / notes text;
  // the client sees the sanitised rows on /deadlines and never that text. There is no mark-read
  // control (Phase 89 decision 7). The default window is today..+60 days on the SA calendar (the
  // backend default), so both dates sit inside. D-130: a cancelled hearing stays on the client's
  // Diary dates marked Cancelled (a past one, under the Cancelled filter — no lower bound, D-127).
  // Postpone (original row) / interrupt DELETE the portal rows (B4); the live hearing is postponed
  // to +90 and that new row cancelled, outside the default window, and the cleanup after the try
  // guarantees the same, so the default view is empty again for Day 7 and the responsive suite.
  test("Day 75 [legal-za]: Client sees the court date and the prescription on Diary dates, sanitised, and a cancelled hearing marked Cancelled", async ({
    page,
  }) => {
    const jwt = (await getPortalJwt(PORTAL_EMAIL))!;
    const today = todayInSA();
    const courtName = `Johannesburg High Court ${RUN_ID}`;
    const courtReference = `JHB-633C-${RUN_ID}`;
    const hearingLabel = `Hearing — ${courtName}`;
    const FIRM_ONLY_JUDGE = `Judge FIRM-ONLY-${RUN_ID}`;
    const FIRM_ONLY_NOTES = `FIRM-ONLY-NOTES ${RUN_ID}`;
    const FIRM_ONLY_CANCEL_REASON = `FIRM-ONLY-CANCEL-REASON ${RUN_ID}`;
    const pastCourtName = `Pretoria High Court ${RUN_ID}`;
    const pastCourtReference = `PTA-D130-${RUN_ID}`;
    const pastHearingLabel = `Hearing — ${pastCourtName}`;
    // Past the default today..+60 window: neither "All" nor the Cancelled filter lists it.
    const outOfWindow = addDaysIso(today, 90);

    const hearing = await scheduleAcmeCourtDate({
      courtName,
      courtReference,
      scheduledDate: addDaysIso(today, 14),
      judgeMagistrate: FIRM_ONLY_JUDGE,
      description: FIRM_ONLY_NOTES,
    });
    let hearingLive = true;
    let movedId: string | null = null;
    let pastHearingId: string | null = null;
    let pastHearingLive = false;
    let tracker: { id: string } | null = null;
    let primaryError: unknown = undefined;
    try {
      tracker = await startAcmePrescription({
        due: addDaysIso(today, 21),
        notes: FIRM_ONLY_NOTES,
      });
      const trackerId = tracker.id;
      const ids = [hearing.id, trackerId].sort();
      const liveIds = async () =>
        (await portalApiGet<{ id: string }[]>("/portal/deadlines", jwt))
          .map((d) => d.id)
          .filter((id) => ids.includes(id))
          .sort();
      await expect.poll(liveIds).toEqual(ids);

      await page.goto("/deadlines");
      await expect(
        page.getByRole("heading", { level: 1, name: "Diary dates" }),
      ).toBeVisible();

      // 75.2–75.3 — the hearing: "Hearing — <court>", the court reference, no judge / notes.
      const hearingRow = page.getByTestId(
        `deadline-row-COURT_DATE-${hearing.id}`,
      );
      await expect(hearingRow).toHaveAccessibleName(
        `View details for ${hearingLabel}`,
      );
      await expect(hearingRow).toContainText("Court date");
      await hearingRow.click();
      const hearingPanel = page.getByRole("dialog", { name: hearingLabel });
      await expect(hearingPanel).toBeVisible();
      await expect(hearingPanel).toContainText(courtReference);
      await expect(hearingPanel).toContainText("From: Court date");
      await expect(hearingPanel).not.toContainText(FIRM_ONLY_JUDGE);
      await expect(hearingPanel).not.toContainText(FIRM_ONLY_NOTES);
      // Phase 89 decision 7: the portal has no mark-read control.
      await expect(
        hearingPanel.getByRole("button", { name: /mark (as )?read/i }),
      ).toHaveCount(0);
      // A captured frame for the walker, not a committed baseline (run-unique court name and
      // today-relative dates — decision 7 / P-E.2b).
      await page.screenshot({
        path: test.info().outputPath("day-75-deadline-detail.png"),
        fullPage: true,
      });
      await hearingPanel.getByRole("button", { name: "Close panel" }).click();

      // The prescription: fixed label, humanised type, no notes.
      const trackerRow = page.getByTestId(
        `deadline-row-PRESCRIPTION_TRACKER-${trackerId}`,
      );
      await expect(trackerRow).toHaveAccessibleName(
        "View details for Prescription deadline",
      );
      await expect(trackerRow).toContainText("Prescription");
      await trackerRow.click();
      const trackerPanel = page.getByRole("dialog", {
        name: "Prescription deadline",
      });
      await expect(trackerPanel).toBeVisible();
      await expect(trackerPanel).toContainText("General 3 years");
      await expect(trackerPanel).toContainText("From: Prescription");
      await expect(trackerPanel).not.toContainText(FIRM_ONLY_NOTES);
      await trackerPanel.getByRole("button", { name: "Close panel" }).click();

      // D-130 — a cancelled hearing stays on the client's Diary dates, marked Cancelled, with the
      // sanitised copy only (never the firm's cancel reason). A past one, so the default "All"
      // view (today..+60) stays empty; it is listed under the Cancelled filter (D-127).
      const pastHearing = await scheduleAcmeCourtDate({
        courtName: pastCourtName,
        courtReference: pastCourtReference,
        scheduledDate: addDaysIso(today, -3),
        judgeMagistrate: FIRM_ONLY_JUDGE,
        description: FIRM_ONLY_NOTES,
      });
      pastHearingId = pastHearing.id;
      pastHearingLive = true;
      await cancelCourtDate(pastHearing.id, FIRM_ONLY_CANCEL_REASON);
      pastHearingLive = false;

      // The live hearing is postponed out of the window (its original row is deleted, B4) and the
      // prescription interrupted (deleted, B4) → gone from the default view.
      const moved = await postponeCourtDate(
        hearing.id,
        outOfWindow,
        `633C e2e ${RUN_ID}`,
      );
      hearingLive = false;
      movedId = moved.id;
      await interruptPrescription(trackerId, today, `633C e2e ${RUN_ID}`);
      tracker = null;
      await expect.poll(liveIds).toEqual([]);
      await expect
        .poll(async () =>
          (
            await portalApiGet<{ id: string; status: string }[]>(
              "/portal/deadlines?status=CANCELLED",
              jwt,
            )
          )
            .filter((d) => d.id === pastHearing.id)
            .map((d) => d.status),
        )
        .toEqual(["CANCELLED"]);
      await page.reload();
      await expect(
        page.getByRole("heading", { level: 1, name: "Diary dates" }),
      ).toBeVisible();
      for (const id of [
        `COURT_DATE-${hearing.id}`,
        `COURT_DATE-${moved.id}`,
        `COURT_DATE-${pastHearing.id}`,
        `PRESCRIPTION_TRACKER-${trackerId}`,
      ]) {
        await expect(page.getByTestId(`deadline-row-${id}`)).toHaveCount(0);
      }

      await page.locator("#deadline-status-filter").selectOption("CANCELLED");
      const cancelledRow = page.getByTestId(
        `deadline-row-COURT_DATE-${pastHearing.id}`,
      );
      await expect(cancelledRow).toHaveAccessibleName(
        `View details for ${pastHearingLabel}`,
      );
      await expect(cancelledRow).toContainText("Cancelled");
      await expect(cancelledRow).toHaveAttribute("data-tone", "grey");
      await cancelledRow.click();
      const cancelledPanel = page.getByRole("dialog", {
        name: pastHearingLabel,
      });
      await expect(cancelledPanel).toBeVisible();
      await expect(cancelledPanel).toContainText("Cancelled");
      await expect(cancelledPanel).toContainText(pastCourtReference);
      await expect(cancelledPanel).not.toContainText(FIRM_ONLY_JUDGE);
      await expect(cancelledPanel).not.toContainText(FIRM_ONLY_NOTES);
      await expect(cancelledPanel).not.toContainText(FIRM_ONLY_CANCEL_REASON);
      await cancelledPanel.getByRole("button", { name: "Close panel" }).click();

      await cancelCourtDate(moved.id, `633C e2e ${RUN_ID}`);
      movedId = null;
    } catch (error) {
      primaryError = error;
    }
    // Cleanup, not an assertion: never leave a row in the default view behind for Day 7 /
    // responsive. A cancel keeps its row (D-130), so a live in-window hearing is postponed out of
    // the window before its new row is cancelled. Each step runs independently; a cleanup failure
    // never masks the primary error, but still fails an otherwise-green test so leaked state is
    // visible.
    const cleanup = await Promise.allSettled([
      hearingLive
        ? postponeCourtDate(
            hearing.id,
            outOfWindow,
            `633C e2e cleanup ${RUN_ID}`,
          ).then((m) => cancelCourtDate(m.id, `633C e2e cleanup ${RUN_ID}`))
        : Promise.resolve(),
      movedId
        ? cancelCourtDate(movedId, `633C e2e cleanup ${RUN_ID}`)
        : Promise.resolve(),
      pastHearingLive && pastHearingId
        ? cancelCourtDate(pastHearingId, `633C e2e cleanup ${RUN_ID}`)
        : Promise.resolve(),
      tracker
        ? interruptPrescription(tracker.id, today, `633C e2e cleanup ${RUN_ID}`)
        : Promise.resolve(),
    ]);
    const cleanupErrors = cleanup
      .filter((r): r is PromiseRejectedResult => r.status === "rejected")
      .map((r) => r.reason as unknown);
    for (const e of cleanupErrors) console.error("Day 75 cleanup failed:", e);
    if (primaryError !== undefined) throw primaryError;
    if (cleanupErrors.length > 0) throw cleanupErrors[0];
  });
});
