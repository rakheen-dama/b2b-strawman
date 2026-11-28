import React from "react";
import { describe, it, expect, vi, afterEach } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// D-135(b): the Diary lists open court dates across matters, including one left on a matter that
// was closed with an override. Its row actions (Postpone, Record Outcome, Cancel) stay — the Diary
// does not know the matter's status — and the backend refuses them on a closed matter. The dialog
// must then show the backend's explanation, not a generic failure.

const CLOSED = "This matter is closed. Reopen it to change court dates.";

const { mockPostpone, mockCancel, mockRecordOutcome } = vi.hoisted(() => ({
  mockPostpone: vi.fn(),
  mockCancel: vi.fn(),
  mockRecordOutcome: vi.fn(),
}));

vi.mock("@/lib/actions/court-dates", () => ({
  postponeCourtDate: mockPostpone,
  cancelCourtDate: mockCancel,
  recordOutcome: mockRecordOutcome,
  editOutcome: vi.fn(),
}));

import { PostponeDialog } from "@/components/legal/postpone-dialog";
import { CancelCourtDateDialog } from "@/components/legal/cancel-court-date-dialog";
import { OutcomeDialog } from "@/components/legal/outcome-dialog";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const refused = { success: false, error: CLOSED };

describe("Diary court-date dialogs on a closed matter (D-135(b))", () => {
  it("Postpone shows the backend's closed-matter message and stays open", async () => {
    mockPostpone.mockResolvedValue(refused);
    const onSuccess = vi.fn();
    const user = userEvent.setup();
    render(
      <PostponeDialog
        slug="acme"
        courtDateId="cd-1"
        open
        onOpenChange={vi.fn()}
        onSuccess={onSuccess}
      />
    );

    fireEvent.change(screen.getByLabelText("New Date"), { target: { value: "2027-01-15" } });
    await user.type(screen.getByLabelText("Reason"), "Judge unavailable");
    await user.click(screen.getByRole("button", { name: "Postpone" }));

    expect(await screen.findByText(CLOSED)).toBeInTheDocument();
    expect(onSuccess).not.toHaveBeenCalled();
  });

  it("Cancel shows the backend's closed-matter message and stays open", async () => {
    mockCancel.mockResolvedValue(refused);
    const onSuccess = vi.fn();
    const user = userEvent.setup();
    render(
      <CancelCourtDateDialog
        slug="acme"
        courtDateId="cd-1"
        open
        onOpenChange={vi.fn()}
        onSuccess={onSuccess}
      />
    );

    await user.type(screen.getByLabelText("Reason"), "Settled");
    await user.click(screen.getByRole("button", { name: "Cancel Court Date" }));

    expect(await screen.findByText(CLOSED)).toBeInTheDocument();
    expect(onSuccess).not.toHaveBeenCalled();
  });

  it("Record Outcome shows the backend's closed-matter message and stays open", async () => {
    mockRecordOutcome.mockResolvedValue(refused);
    const onSuccess = vi.fn();
    const user = userEvent.setup();
    render(
      <OutcomeDialog
        slug="acme"
        courtDateId="cd-1"
        open
        onOpenChange={vi.fn()}
        onSuccess={onSuccess}
      />
    );

    await user.type(screen.getByLabelText("Outcome"), "Struck from the roll");
    await user.click(screen.getByRole("button", { name: "Record Outcome" }));

    expect(await screen.findByText(CLOSED)).toBeInTheDocument();
    expect(onSuccess).not.toHaveBeenCalled();
  });
});
