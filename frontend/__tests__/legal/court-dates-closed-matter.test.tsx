import React from "react";
import { describe, it, expect, vi, afterEach, beforeEach } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";

// D-135(b) (founder, 2026-11-28): a closed matter's court dates cannot be changed — the backend
// refuses every write with "This matter is closed. Reopen it to change court dates." On a CLOSED
// or ARCHIVED matter the Court dates tab therefore offers no "New Court Date" and no row actions,
// and says why. ACTIVE and COMPLETED matters keep both.

const { mockFetchCourtDates } = vi.hoisted(() => ({ mockFetchCourtDates: vi.fn() }));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn() }),
  usePathname: () => "/org/acme/matters/proj-1",
}));

vi.mock("@/lib/actions/court-dates", () => ({
  fetchCourtDates: mockFetchCourtDates,
  createCourtDate: vi.fn().mockResolvedValue({ success: true }),
  updateCourtDate: vi.fn().mockResolvedValue({ success: true }),
  postponeCourtDate: vi.fn().mockResolvedValue({ success: true }),
  cancelCourtDate: vi.fn().mockResolvedValue({ success: true }),
  recordOutcome: vi.fn().mockResolvedValue({ success: true }),
  editOutcome: vi.fn().mockResolvedValue({ success: true }),
  reopenCourtDate: vi.fn().mockResolvedValue({ success: true }),
  fetchPrescriptionTrackers: vi.fn().mockResolvedValue({ content: [], page: { totalElements: 0 } }),
  createPrescriptionTracker: vi.fn().mockResolvedValue({ success: true }),
  interruptPrescription: vi.fn().mockResolvedValue({ success: true }),
  fetchProjects: vi.fn().mockResolvedValue([]),
}));

import { ProjectCourtDatesTab } from "@/components/legal/project-court-dates-tab";
import type { CourtDate, MatterStatus } from "@/lib/types";

afterEach(() => cleanup());

function courtDate(id: string, overrides: Partial<CourtDate> = {}): CourtDate {
  return {
    id,
    matterId: "proj-1",
    matterName: "Dlamini v Standard Bank",
    clientId: "cust-1",
    clientName: "Sipho Dlamini",
    dateType: "HEARING",
    scheduledDate: "2026-12-10",
    scheduledTime: "10:00",
    courtName: "Gauteng Division, Pretoria",
    courtReference: "2026/4411",
    judgeMagistrate: null,
    description: null,
    status: "SCHEDULED",
    outcome: null,
    statusBeforeOutcome: null,
    reminderDays: 7,
    createdBy: "member-1",
    createdAt: "2026-11-01T00:00:00Z",
    updatedAt: "2026-11-01T00:00:00Z",
    ...overrides,
  };
}

beforeEach(() => {
  vi.clearAllMocks();
  // One court date in each state that has actions: SCHEDULED, POSTPONED and HEARD.
  mockFetchCourtDates.mockResolvedValue({
    content: [
      courtDate("cd-scheduled"),
      courtDate("cd-postponed", { status: "POSTPONED", scheduledDate: "2026-12-01" }),
      courtDate("cd-heard", {
        status: "HEARD",
        scheduledDate: "2026-11-20",
        outcome: "Judgment for the plaintiff",
        statusBeforeOutcome: "SCHEDULED",
      }),
    ],
    page: { totalElements: 3 },
  });
});

function renderTab(projectStatus: MatterStatus) {
  render(
    <ProjectCourtDatesTab
      projectId={`proj-${projectStatus}`}
      slug="acme"
      canManageLegal
      projectStatus={projectStatus}
    />
  );
}

describe("Court dates tab on a closed matter (D-135(b))", () => {
  it("on a CLOSED matter: no New Court Date, no row actions, and the note says to reopen", async () => {
    renderTab("CLOSED");

    await waitFor(() => expect(screen.getByTestId("court-date-list")).toBeInTheDocument());
    // The court dates are still listed (reads stay allowed), with the recorded outcome...
    const list = screen.getByTestId("court-date-list");
    expect(within(list).getAllByText("Gauteng Division, Pretoria")).toHaveLength(3);
    expect(screen.getByTestId("court-date-outcome-cd-heard")).toHaveTextContent(
      "Judgment for the plaintiff"
    );
    // ...but nothing on the tab can change them.
    expect(screen.queryByTestId("create-court-date-trigger")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Actions" })).not.toBeInTheDocument();
    expect(screen.getByTestId("court-dates-matter-closed-note")).toHaveTextContent(
      "This matter is closed. Reopen it to change court dates."
    );
  });

  it("on an ARCHIVED matter: no write actions, and the note says to restore it", async () => {
    renderTab("ARCHIVED");

    await waitFor(() => expect(screen.getByTestId("court-date-list")).toBeInTheDocument());
    expect(screen.queryByTestId("create-court-date-trigger")).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Actions" })).not.toBeInTheDocument();
    expect(screen.getByTestId("court-dates-matter-closed-note")).toHaveTextContent(
      "This matter is archived. Restore it to change court dates."
    );
  });

  it.each<MatterStatus>(["ACTIVE", "COMPLETED"])(
    "on a %s matter: New Court Date and the row actions are offered, and there is no note",
    async (status) => {
      renderTab(status);

      await waitFor(() => expect(screen.getByTestId("court-date-list")).toBeInTheDocument());
      expect(screen.getByTestId("create-court-date-trigger")).toBeInTheDocument();
      expect(screen.getAllByRole("button", { name: "Actions" })).toHaveLength(3);
      expect(screen.queryByTestId("court-dates-matter-closed-note")).not.toBeInTheDocument();
    }
  );

  it("on a CLOSED matter there is no empty Actions column, and the outcome line spans the row", async () => {
    renderTab("CLOSED");

    await waitFor(() => expect(screen.getByTestId("court-date-list")).toBeInTheDocument());
    const headers = screen.getAllByRole("columnheader");
    expect(headers.map((h) => h.textContent?.trim())).not.toContain("Actions");
    // Every court-date row has one cell per header; the outcome line spans all of them.
    const row = screen.getByText("2026-12-10").closest("tr")!;
    expect(row.querySelectorAll("td")).toHaveLength(headers.length);
    const outcome = screen.getByTestId("court-date-outcome-cd-heard").closest("td")!;
    expect(outcome).toHaveAttribute("colspan", String(headers.length));
  });

  it("on an ACTIVE matter the Actions column is there and the outcome line spans it too", async () => {
    renderTab("ACTIVE");

    await waitFor(() => expect(screen.getByTestId("court-date-list")).toBeInTheDocument());
    const headers = screen.getAllByRole("columnheader");
    expect(headers.map((h) => h.textContent?.trim())).toContain("Actions");
    const outcome = screen.getByTestId("court-date-outcome-cd-heard").closest("td")!;
    expect(outcome).toHaveAttribute("colspan", String(headers.length));
  });
});
