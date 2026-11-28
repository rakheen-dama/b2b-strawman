import React from "react";
import { describe, it, expect, vi, afterEach, beforeEach } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// D-132: a court date with a recorded outcome (HEARD) offers "Edit Outcome" and "Reopen" on the
// matter's Court dates tab. Edit opens the outcome dialog prefilled with the recorded text; Reopen
// asks for confirmation first and names the status the court date goes back to.

const { mockEditOutcome, mockReopen, mockRecordOutcome, mockFetchCourtDates } = vi.hoisted(() => ({
  mockEditOutcome: vi.fn(),
  mockReopen: vi.fn(),
  mockRecordOutcome: vi.fn(),
  mockFetchCourtDates: vi.fn(),
}));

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
  recordOutcome: mockRecordOutcome,
  editOutcome: mockEditOutcome,
  reopenCourtDate: mockReopen,
  fetchPrescriptionTrackers: vi.fn().mockResolvedValue({ content: [], page: { totalElements: 0 } }),
  createPrescriptionTracker: vi.fn().mockResolvedValue({ success: true }),
  interruptPrescription: vi.fn().mockResolvedValue({ success: true }),
  fetchProjects: vi.fn().mockResolvedValue([]),
}));

import { CourtDateListView } from "@/components/legal/court-date-list-view";
import { OutcomeDialog } from "@/components/legal/outcome-dialog";
import { ReopenCourtDateDialog } from "@/components/legal/reopen-court-date-dialog";
import { ProjectCourtDatesTab } from "@/components/legal/project-court-dates-tab";
import type { CourtDate } from "@/lib/types";

afterEach(() => cleanup());
beforeEach(() => {
  vi.clearAllMocks();
  mockEditOutcome.mockResolvedValue({ success: true });
  mockReopen.mockResolvedValue({ success: true });
  mockRecordOutcome.mockResolvedValue({ success: true });
});

function heard(overrides: Partial<CourtDate> = {}): CourtDate {
  return {
    id: "cd-heard",
    matterId: "proj-1",
    matterName: "Dlamini v Standard Bank",
    clientId: "cust-1",
    clientName: "Sipho Dlamini",
    dateType: "HEARING",
    scheduledDate: "2026-11-20",
    scheduledTime: "10:00",
    courtName: "Gauteng Division, Pretoria",
    courtReference: "2026/4411",
    judgeMagistrate: "Judge Mokgoro",
    description: null,
    status: "HEARD",
    outcome: "Judgment for the plaintiff",
    statusBeforeOutcome: "SCHEDULED",
    reminderDays: 7,
    createdBy: "member-1",
    createdAt: "2026-11-01T00:00:00Z",
    updatedAt: "2026-11-20T00:00:00Z",
    ...overrides,
  };
}

function renderList(courtDates: CourtDate[]) {
  const handlers = {
    onEdit: vi.fn(),
    onPostpone: vi.fn(),
    onCancel: vi.fn(),
    onRecordOutcome: vi.fn(),
    onEditOutcome: vi.fn(),
    onReopen: vi.fn(),
    onSelect: vi.fn(),
  };
  render(<CourtDateListView courtDates={courtDates} {...handlers} />);
  return handlers;
}

async function menuItems(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("button", { name: "Actions" }));
  return screen.getAllByRole("menuitem").map((item) => item.textContent);
}

describe("CourtDateListView actions on a HEARD court date (D-132)", () => {
  it("offers Edit Outcome and Reopen, and nothing that needs an open court date", async () => {
    const user = userEvent.setup();
    renderList([heard()]);

    expect(await menuItems(user)).toEqual(["Edit Outcome", "Reopen"]);
  });

  it("hands the row to the edit and reopen handlers", async () => {
    const user = userEvent.setup();
    const row = heard();
    const handlers = renderList([row]);

    await user.click(screen.getByRole("button", { name: "Actions" }));
    await user.click(screen.getByRole("menuitem", { name: "Edit Outcome" }));
    expect(handlers.onEditOutcome).toHaveBeenCalledWith(row);
    expect(handlers.onSelect).not.toHaveBeenCalled();

    await user.click(screen.getByRole("button", { name: "Actions" }));
    await user.click(screen.getByRole("menuitem", { name: "Reopen" }));
    expect(handlers.onReopen).toHaveBeenCalledWith(row);
  });

  it("offers only Edit Outcome when the status before the outcome is unknown", async () => {
    const user = userEvent.setup();
    renderList([heard({ statusBeforeOutcome: null })]);

    expect(await menuItems(user)).toEqual(["Edit Outcome"]);
  });

  it("keeps the open-date actions off HEARD rows and the HEARD actions off open rows", async () => {
    const user = userEvent.setup();
    renderList([heard({ status: "SCHEDULED", outcome: null, statusBeforeOutcome: null })]);

    expect(await menuItems(user)).toEqual(["Edit", "Postpone", "Cancel", "Record Outcome"]);
  });

  it("still offers no actions on a cancelled court date", () => {
    renderList([heard({ status: "CANCELLED", outcome: "Settled", statusBeforeOutcome: null })]);

    expect(screen.queryByRole("button", { name: "Actions" })).not.toBeInTheDocument();
  });
});

describe("OutcomeDialog in edit mode", () => {
  it("opens prefilled with the recorded outcome and saves the corrected text", async () => {
    const user = userEvent.setup();
    const onSuccess = vi.fn();
    render(
      <OutcomeDialog
        slug="acme"
        courtDateId="cd-heard"
        mode="edit"
        currentOutcome="Judgment for the plaintiff"
        open
        onOpenChange={vi.fn()}
        onSuccess={onSuccess}
      />
    );

    const dialog = screen.getByRole("dialog", { name: "Edit Outcome" });
    const field = within(dialog).getByLabelText("Outcome");
    expect(field).toHaveValue("Judgment for the plaintiff");

    await user.clear(field);
    await user.type(field, "Judgment for the defendant");
    await user.click(within(dialog).getByRole("button", { name: "Save Outcome" }));

    await waitFor(() =>
      expect(mockEditOutcome).toHaveBeenCalledWith("acme", "cd-heard", {
        outcome: "Judgment for the defendant",
      })
    );
    expect(mockRecordOutcome).not.toHaveBeenCalled();
    expect(onSuccess).toHaveBeenCalled();
  });

  it("shows the backend's refusal and stays open", async () => {
    const user = userEvent.setup();
    mockEditOutcome.mockResolvedValue({
      success: false,
      error: "Court date has no recorded outcome",
    });
    const onOpenChange = vi.fn();
    render(
      <OutcomeDialog
        slug="acme"
        courtDateId="cd-heard"
        mode="edit"
        currentOutcome="Judgment for the plaintiff"
        open
        onOpenChange={onOpenChange}
      />
    );

    await user.click(screen.getByRole("button", { name: "Save Outcome" }));

    expect(await screen.findByText("Court date has no recorded outcome")).toBeInTheDocument();
    expect(onOpenChange).not.toHaveBeenCalledWith(false);
  });

  it("keeps the record mode as it was", () => {
    render(<OutcomeDialog slug="acme" courtDateId="cd-1" open onOpenChange={vi.fn()} />);

    const dialog = screen.getByRole("dialog", { name: "Record Outcome" });
    expect(within(dialog).getByLabelText("Outcome")).toHaveValue("");
    expect(within(dialog).getByRole("button", { name: "Record Outcome" })).toBeInTheDocument();
  });
});

describe("ReopenCourtDateDialog", () => {
  it("names the status the court date goes back to and reopens only on confirm", async () => {
    const user = userEvent.setup();
    const onSuccess = vi.fn();
    const onOpenChange = vi.fn();
    render(
      <ReopenCourtDateDialog
        slug="acme"
        courtDateId="cd-heard"
        reopensTo="SCHEDULED"
        open
        onOpenChange={onOpenChange}
        onSuccess={onSuccess}
      />
    );

    const dialog = screen.getByRole("alertdialog", { name: "Reopen Court Date" });
    expect(dialog).toHaveTextContent("goes back to Scheduled");
    expect(dialog).toHaveTextContent("stays in the audit log");
    expect(mockReopen).not.toHaveBeenCalled();

    await user.click(within(dialog).getByRole("button", { name: "Reopen" }));

    await waitFor(() => expect(mockReopen).toHaveBeenCalledWith("acme", "cd-heard"));
    expect(onSuccess).toHaveBeenCalled();
  });

  it("says a postponed original goes back to Postponed with its note, new date unchanged", () => {
    render(
      <ReopenCourtDateDialog
        slug="acme"
        courtDateId="cd-heard"
        reopensTo="POSTPONED"
        open
        onOpenChange={vi.fn()}
      />
    );

    const dialog = screen.getByRole("alertdialog", { name: "Reopen Court Date" });
    // PR #1906 (D-135c): the reopen restores the "Postponed: <reason>" note — when there was one
    // (a postponement without a reason, or a row the V39 backfill left NULL, has none).
    expect(dialog).toHaveTextContent(
      "goes back to Postponed, with its postponement note if it had one."
    );
    expect(dialog).toHaveTextContent("rescheduled date is not changed");
  });

  it("does nothing when the user cancels", async () => {
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    render(
      <ReopenCourtDateDialog
        slug="acme"
        courtDateId="cd-heard"
        reopensTo="SCHEDULED"
        open
        onOpenChange={onOpenChange}
      />
    );

    await user.click(screen.getByRole("button", { name: "Cancel" }));

    expect(mockReopen).not.toHaveBeenCalled();
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });

  it("shows the backend's refusal and stays open", async () => {
    const user = userEvent.setup();
    mockReopen.mockResolvedValue({ success: false, error: "Cannot reopen this court date" });
    const onOpenChange = vi.fn();
    render(
      <ReopenCourtDateDialog
        slug="acme"
        courtDateId="cd-heard"
        reopensTo="SCHEDULED"
        open
        onOpenChange={onOpenChange}
      />
    );

    await user.click(screen.getByRole("button", { name: "Reopen" }));

    expect(await screen.findByText("Cannot reopen this court date")).toBeInTheDocument();
    expect(onOpenChange).not.toHaveBeenCalledWith(false);
  });
});

describe("ProjectCourtDatesTab wiring", () => {
  it("opens the edit dialog with the recorded outcome and the reopen confirmation", async () => {
    const user = userEvent.setup();
    mockFetchCourtDates.mockResolvedValue({
      content: [heard()],
      page: { totalElements: 1, totalPages: 1, size: 100, number: 0 },
    });
    render(<ProjectCourtDatesTab projectId="proj-1" slug="acme" />);

    await screen.findByText("Gauteng Division, Pretoria");
    await user.click(screen.getByRole("button", { name: "Actions" }));
    await user.click(screen.getByRole("menuitem", { name: "Edit Outcome" }));
    const editDialog = await screen.findByRole("dialog", { name: "Edit Outcome" });
    expect(within(editDialog).getByLabelText("Outcome")).toHaveValue("Judgment for the plaintiff");
    await user.click(within(editDialog).getByRole("button", { name: "Cancel" }));
    await waitFor(() =>
      expect(screen.queryByRole("dialog", { name: "Edit Outcome" })).not.toBeInTheDocument()
    );

    await user.click(screen.getByRole("button", { name: "Actions" }));
    await user.click(screen.getByRole("menuitem", { name: "Reopen" }));
    const confirm = await screen.findByRole("alertdialog", { name: "Reopen Court Date" });
    await user.click(within(confirm).getByRole("button", { name: "Reopen" }));
    await waitFor(() => expect(mockReopen).toHaveBeenCalledWith("acme", "cd-heard"));
  });
});
