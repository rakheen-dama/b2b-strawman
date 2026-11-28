import React from "react";
import { describe, it, expect, vi, afterEach } from "vitest";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";

// The matter's Court dates list shows what was recorded on a court date: the outcome of a HEARD
// hearing, the reason a POSTPONED one was moved, and the reason a CANCELLED one was cancelled. All
// three live in `CourtDate.outcome` (the backend stores "Postponed: <reason>" on postpone and the
// bare reason on cancel — CourtCalendarService.postponeCourtDate / cancelCourtDate).

import { CourtDateListView } from "@/components/legal/court-date-list-view";
import type { CourtDate } from "@/lib/types";

afterEach(() => cleanup());

function courtDate(overrides: Partial<CourtDate> = {}): CourtDate {
  return {
    id: "cd-1",
    matterId: "proj-1",
    matterName: "Dlamini v Standard Bank",
    clientId: "cust-1",
    clientName: "Sipho Dlamini",
    dateType: "HEARING",
    scheduledDate: "2026-11-20",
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
    updatedAt: "2026-11-20T00:00:00Z",
    ...overrides,
  };
}

function renderList(courtDates: CourtDate[]) {
  render(
    <CourtDateListView
      courtDates={courtDates}
      onEdit={vi.fn()}
      onPostpone={vi.fn()}
      onCancel={vi.fn()}
      onRecordOutcome={vi.fn()}
      onEditOutcome={vi.fn()}
      onReopen={vi.fn()}
      onSelect={vi.fn()}
    />
  );
}

describe("CourtDateListView shows the recorded outcome", () => {
  it("shows a HEARD court date's outcome, labelled Outcome", () => {
    renderList([
      courtDate({
        id: "cd-heard",
        status: "HEARD",
        outcome: "Judgment reserved, costs in the cause",
        statusBeforeOutcome: "SCHEDULED",
      }),
    ]);

    const line = screen.getByTestId("court-date-outcome-cd-heard");
    expect(line).toHaveTextContent(/^Outcome: Judgment reserved, costs in the cause$/);
  });

  it("shows a POSTPONED court date's reason once, without repeating 'Postponed:'", () => {
    renderList([
      courtDate({ id: "cd-post", status: "POSTPONED", outcome: "Postponed: Counsel unavailable" }),
    ]);

    const line = screen.getByTestId("court-date-outcome-cd-post");
    expect(line).toHaveTextContent(/^Postponement reason: Counsel unavailable$/);
  });

  it("shows a POSTPONED court date's stored text as is when it lacks the 'Postponed:' prefix", () => {
    renderList([courtDate({ id: "cd-post", status: "POSTPONED", outcome: "Court roll full" })]);

    expect(screen.getByTestId("court-date-outcome-cd-post")).toHaveTextContent(
      /^Postponement reason: Court roll full$/
    );
  });

  it("shows a CANCELLED court date's reason, labelled Cancellation reason", () => {
    renderList([
      courtDate({ id: "cd-cancel", status: "CANCELLED", outcome: "Matter settled out of court" }),
    ]);

    expect(screen.getByTestId("court-date-outcome-cd-cancel")).toHaveTextContent(
      /^Cancellation reason: Matter settled out of court$/
    );
  });

  it("shows no outcome line when the outcome is null, empty or blank", () => {
    renderList([
      courtDate({ id: "cd-sched", status: "SCHEDULED", outcome: null }),
      courtDate({ id: "cd-post-no-reason", status: "POSTPONED", outcome: null }),
      courtDate({ id: "cd-cancel-empty", status: "CANCELLED", outcome: "" }),
      courtDate({ id: "cd-heard-blank", status: "HEARD", outcome: "   " }),
    ]);

    expect(screen.queryByTestId(/^court-date-outcome-/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Outcome:|reason:/)).not.toBeInTheDocument();
  });

  it("wraps a long outcome instead of widening the table", () => {
    const long =
      "Judgment reserved. The court directed the parties to file supplementary heads of argument " +
      "within ten court days, with costs in the cause, and postponed the matter sine die.";
    renderList([courtDate({ id: "cd-long", status: "HEARD", outcome: long })]);

    const line = screen.getByTestId("court-date-outcome-cd-long");
    expect(line).toHaveTextContent(long);
    // pre-line wraps like normal text but keeps typed line breaks; wrap-anywhere lets an unbroken
    // token shrink the table's min width; max-w-prose bounds the line length.
    expect(line).toHaveClass("whitespace-pre-line", "wrap-anywhere", "max-w-prose");
  });

  it("keeps the line breaks of an outcome typed over several lines", () => {
    const multiLine = "Judgment reserved.\nCosts in the cause.\nFile heads within 10 days.";
    renderList([courtDate({ id: "cd-multi", status: "HEARD", outcome: multiLine })]);

    const line = screen.getByTestId("court-date-outcome-cd-multi");
    // The text node keeps its "\n"s (toHaveTextContent would collapse them) …
    expect(line.textContent).toBe(`Outcome: ${multiLine}`);
    // … and white-space: pre-line renders them as line breaks.
    expect(line).toHaveClass("whitespace-pre-line");
    expect(line).not.toHaveClass("whitespace-normal");
  });

  it("shows a HEARD outcome that starts with 'Postponed:' unchanged", () => {
    renderList([
      courtDate({
        id: "cd-heard-p",
        status: "HEARD",
        outcome: "Postponed: by the court to 3 March; costs reserved",
      }),
    ]);

    expect(screen.getByTestId("court-date-outcome-cd-heard-p")).toHaveTextContent(
      /^Outcome: Postponed: by the court to 3 March; costs reserved$/
    );
  });

  it("selects the court date when its outcome line is clicked, as the row does", () => {
    const cd = courtDate({ id: "cd-click", status: "HEARD", outcome: "Order granted" });
    const onSelect = vi.fn();
    render(
      <CourtDateListView
        courtDates={[cd]}
        onEdit={vi.fn()}
        onPostpone={vi.fn()}
        onCancel={vi.fn()}
        onRecordOutcome={vi.fn()}
        onEditOutcome={vi.fn()}
        onReopen={vi.fn()}
        onSelect={onSelect}
      />
    );

    fireEvent.click(screen.getByTestId("court-date-outcome-cd-click"));
    expect(onSelect).toHaveBeenCalledTimes(1);
    expect(onSelect).toHaveBeenCalledWith(cd);

    fireEvent.click(screen.getByText("Gauteng Division, Pretoria"));
    expect(onSelect).toHaveBeenCalledTimes(2);
    expect(onSelect).toHaveBeenLastCalledWith(cd);
  });

  it("keeps one row per court date that carries its status, so row filters still find it", () => {
    renderList([
      courtDate({ id: "cd-heard", status: "HEARD", outcome: "Order granted" }),
      courtDate({ id: "cd-sched", status: "SCHEDULED", scheduledDate: "2026-12-01" }),
    ]);

    const list = screen.getByTestId("court-date-list");
    const withMatter = within(list)
      .getAllByRole("row")
      .filter((row) => row.textContent?.includes("Dlamini v Standard Bank"));
    expect(withMatter).toHaveLength(2);
    // The outcome sits with its own court date, not with the other one.
    const heardRow = withMatter.find((row) => row.textContent?.includes("Heard"));
    expect(heardRow?.closest("tbody")).toContainElement(
      screen.getByTestId("court-date-outcome-cd-heard")
    );
    const scheduledRow = withMatter.find((row) => row.textContent?.includes("Scheduled"));
    expect(scheduledRow?.closest("tbody")).not.toContainElement(
      screen.getByTestId("court-date-outcome-cd-heard")
    );
  });
});
