import React from "react";
import { describe, it, expect, vi, afterEach, beforeEach } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import { SWRTestProvider } from "@/lib/swr/test-utils";

// Founder ruling 2026-11-29: closing a matter locks new work and billing until it is reopened (the
// backend refuses those writes on a CLOSED or ARCHIVED matter). The matter page says so with a
// banner on a CLOSED matter, and hides the main create actions on a CLOSED or ARCHIVED one: add
// task (and the row Log Time / Claim / Done / Reopen actions), add disbursement, add prescription
// tracker and edit the fee estimate. ACTIVE and COMPLETED matters keep them all.

const mocks = vi.hoisted(() => ({
  fetchDisbursements: vi.fn(),
  fetchUnbilled: vi.fn(),
  fetchCourtDates: vi.fn(),
  fetchPrescriptionTrackers: vi.fn(),
}));

vi.mock("server-only", () => ({}));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), replace: vi.fn(), refresh: vi.fn(), prefetch: vi.fn() }),
  useSearchParams: () => new URLSearchParams("tab=tasks"),
  usePathname: () => "/org/acme/matters/p1",
}));
vi.mock("sonner", () => ({ toast: { success: vi.fn(), error: vi.fn() } }));
vi.mock("@/app/(app)/org/[slug]/matters/[id]/task-actions", () => ({
  claimTask: vi.fn(),
  releaseTask: vi.fn(),
  updateTask: vi.fn(),
  fetchTasks: vi.fn().mockResolvedValue([]),
  fetchTask: vi.fn().mockResolvedValue(null),
  completeTask: vi.fn(),
  cancelTask: vi.fn(),
  reopenTask: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/matters/[id]/time-entry-actions", () => ({
  fetchTimeEntries: vi.fn().mockResolvedValue([]),
  updateTimeEntry: vi.fn(),
  deleteTimeEntry: vi.fn(),
}));
vi.mock("@/lib/actions/comments", () => ({
  fetchComments: vi.fn().mockResolvedValue([]),
  createComment: vi.fn(),
  updateComment: vi.fn(),
  deleteComment: vi.fn(),
}));
vi.mock("@/app/(app)/org/[slug]/legal/disbursements/actions", () => ({
  fetchDisbursements: (...args: unknown[]) => mocks.fetchDisbursements(...args),
  fetchUnbilledDisbursementsAction: (...args: unknown[]) => mocks.fetchUnbilled(...args),
  restoreDisbursementAction: vi.fn(),
  writeOffDisbursementAction: vi.fn(),
  updateDisbursementAction: vi.fn(),
  createDisbursementAction: vi.fn(),
  fetchProjects: vi.fn().mockResolvedValue([]),
  fetchCustomers: vi.fn().mockResolvedValue([]),
  fetchApprovedTrustDisbursementPayments: vi.fn().mockResolvedValue([]),
}));
vi.mock("@/app/(app)/org/[slug]/matters/[id]/actions", () => ({
  initiateUpload: vi.fn(),
  confirmUpload: vi.fn(),
  cancelUpload: vi.fn(),
}));
vi.mock("@/lib/org-profile", () => ({
  useOrgProfile: () => ({
    verticalProfile: "legal-za",
    enabledModules: ["disbursements", "court_calendar"],
    terminologyNamespace: null,
    isModuleEnabled: () => true,
  }),
}));
vi.mock("@/lib/actions/court-dates", () => ({
  fetchCourtDates: (...args: unknown[]) => mocks.fetchCourtDates(...args),
  fetchPrescriptionTrackers: (...args: unknown[]) => mocks.fetchPrescriptionTrackers(...args),
  createCourtDate: vi.fn(),
  updateCourtDate: vi.fn(),
  postponeCourtDate: vi.fn(),
  cancelCourtDate: vi.fn(),
  recordOutcome: vi.fn(),
  editOutcome: vi.fn(),
  reopenCourtDate: vi.fn(),
  createPrescriptionTracker: vi.fn(),
  interruptPrescription: vi.fn(),
  fetchProjects: vi.fn().mockResolvedValue([]),
}));
vi.mock("@/app/(app)/org/[slug]/matters/[id]/budget-actions", () => ({
  upsertBudget: vi.fn(),
  deleteBudget: vi.fn(),
}));

import { ClosedMatterBanner } from "@/components/projects/closed-matter-banner";
import { isMatterLockedForWork } from "@/lib/matter-lock";
import { TaskListPanel } from "@/components/tasks/task-list-panel";
import { TaskListTableRow } from "@/components/tasks/task-list-table-row";
import { Table, TableBody } from "@/components/ui/table";
import { TooltipProvider } from "@/components/ui/tooltip";
import { ProjectDisbursementsTab } from "@/components/legal/project-disbursements-tab";
import { ProjectCourtDatesTab } from "@/components/legal/project-court-dates-tab";
import { BudgetPanel } from "@/components/budget/budget-panel";
import { CapabilityProvider } from "@/lib/capabilities";
import type { BudgetStatusResponse, MatterStatus, Task } from "@/lib/types";

afterEach(() => cleanup());

beforeEach(() => {
  vi.clearAllMocks();
  mocks.fetchDisbursements.mockResolvedValue({
    content: [
      {
        id: "d1",
        matterId: "p1",
        clientId: "c1",
        category: "SHERIFF_FEES",
        description: "Sheriff fee",
        amount: 750,
        vatTreatment: "ZERO_RATED_PASS_THROUGH",
        vatAmount: 0,
        paymentSource: "OFFICE_ACCOUNT",
        trustTransactionId: null,
        incurredDate: "2026-10-01",
        supplierName: "Sheriff Pretoria",
        supplierReference: null,
        receiptDocumentId: null,
        approvalStatus: "DRAFT",
        approvedBy: null,
        approvedAt: null,
        approvalNotes: null,
        billingStatus: "UNBILLED",
        invoiceLineId: null,
        writeOffReason: null,
        createdBy: "u1",
        createdAt: "2026-10-01T10:00:00Z",
        updatedAt: "2026-10-01T10:00:00Z",
      },
    ],
    page: { totalElements: 1, totalPages: 1, size: 100, number: 0 },
  });
  mocks.fetchUnbilled.mockResolvedValue({
    matterId: "p1",
    currency: "ZAR",
    items: [],
    totalAmount: 0,
    totalVat: 0,
  });
  mocks.fetchCourtDates.mockResolvedValue({ content: [], page: { totalElements: 0 } });
  mocks.fetchPrescriptionTrackers.mockResolvedValue({ content: [], page: { totalElements: 0 } });
});

function task(id: string, overrides: Partial<Task>): Task {
  return {
    id,
    matterId: "p1",
    title: `Task ${id}`,
    description: null,
    status: "OPEN",
    priority: "MEDIUM",
    type: null,
    assigneeId: null,
    assigneeName: null,
    createdBy: "m1",
    createdByName: "Alice",
    dueDate: null,
    estimatedHours: null,
    version: 0,
    createdAt: "2026-06-01T00:00:00Z",
    updatedAt: "2026-06-01T00:00:00Z",
    completedAt: null,
    completedBy: null,
    completedByName: null,
    cancelledAt: null,
    recurrenceRule: null,
    recurrenceEndDate: null,
    parentTaskId: null,
    isRecurring: false,
    ...overrides,
  };
}

const TASKS = [
  task("open", { title: "Draft the plea" }),
  task("mine", {
    title: "Brief counsel",
    status: "IN_PROGRESS",
    assigneeId: "me",
    assigneeName: "Me",
  }),
];

const BUDGET: BudgetStatusResponse = {
  matterId: "p1",
  budgetHours: 20,
  budgetAmount: null,
  budgetCurrency: null,
  alertThresholdPct: 80,
  notes: null,
  hoursConsumed: 5,
  hoursRemaining: 15,
  hoursConsumedPct: 25,
  amountConsumed: 0,
  amountRemaining: 0,
  amountConsumedPct: 0,
  hoursStatus: "ON_TRACK",
  amountStatus: "ON_TRACK",
  overallStatus: "ON_TRACK",
};

function renderTasks(readOnly: boolean) {
  render(
    <TaskListPanel
      tasks={TASKS}
      slug="acme"
      projectId="p1"
      canManage
      currentMemberId="me"
      isAdmin
      readOnly={readOnly}
    />
  );
}

function renderDisbursements(readOnly: boolean) {
  render(
    <SWRTestProvider>
      <CapabilityProvider
        capabilities={["MANAGE_DISBURSEMENTS"]}
        role="admin"
        isAdmin={true}
        isOwner={false}
      >
        <ProjectDisbursementsTab projectId="p1" slug="acme" canManage readOnly={readOnly} />
      </CapabilityProvider>
    </SWRTestProvider>
  );
}

function renderCourtDates(status: MatterStatus) {
  render(
    <SWRTestProvider>
      <ProjectCourtDatesTab
        projectId={`p-${status}`}
        slug="acme"
        canManageLegal
        projectStatus={status}
      />
    </SWRTestProvider>
  );
}

describe("isMatterLockedForWork", () => {
  it.each<[MatterStatus, boolean]>([
    ["ACTIVE", false],
    ["COMPLETED", false],
    ["CLOSED", true],
    ["ARCHIVED", true],
  ])("%s → %s", (status, locked) => {
    expect(isMatterLockedForWork(status)).toBe(locked);
  });
});

describe("ClosedMatterBanner", () => {
  it("says the matter is closed and how to unlock it", () => {
    render(<ClosedMatterBanner />);
    expect(screen.getByTestId("closed-matter-banner")).toHaveTextContent(
      "This matter is closed. Reopen it to add work or bill it."
    );
    expect(screen.getByRole("status")).toBeInTheDocument();
  });
});

describe("Tasks on a locked matter", () => {
  it("read-only: no New Task, and no Log Time / Claim / Done / Release on the rows", () => {
    renderTasks(true);
    expect(screen.getByText("Draft the plea")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /New Task/ })).not.toBeInTheDocument();
    // Row actions (the status filter chips above the table are not actions).
    const table = within(screen.getByRole("table"));
    expect(table.queryByRole("button", { name: /Log Time/ })).not.toBeInTheDocument();
    expect(table.queryByRole("button", { name: /Claim/ })).not.toBeInTheDocument();
    expect(table.queryByRole("button", { name: /^Done$/ })).not.toBeInTheDocument();
    expect(table.queryByRole("button", { name: /Release/ })).not.toBeInTheDocument();
    // The task title still opens the task.
    expect(
      table.getByRole("button", { name: /Open task detail for Draft the plea/ })
    ).toBeEnabled();
  });

  it("open matter: New Task and the row actions are offered", () => {
    renderTasks(false);
    expect(screen.getByRole("button", { name: /New Task/ })).toBeInTheDocument();
    const table = within(screen.getByRole("table"));
    expect(table.getAllByRole("button", { name: /Log Time/ })).toHaveLength(2);
    expect(table.getByRole("button", { name: /Claim/ })).toBeInTheDocument();
    expect(table.getByRole("button", { name: /^Done$/ })).toBeInTheDocument();
    expect(table.getByRole("button", { name: /Release/ })).toBeInTheDocument();
  });
});

describe("A done task's row on a locked matter", () => {
  function renderRow(readOnly: boolean) {
    render(
      <TooltipProvider>
        <Table>
          <TableBody>
            <TaskListTableRow
              task={task("done", { title: "Filed the plea", status: "DONE" })}
              slug="acme"
              projectId="p1"
              currentMemberId="me"
              canManage
              readOnly={readOnly}
              isActioning={false}
              onOpenTask={vi.fn()}
              onClaim={vi.fn()}
              onRelease={vi.fn()}
              onComplete={vi.fn()}
              onReopen={vi.fn()}
            />
          </TableBody>
        </Table>
      </TooltipProvider>
    );
  }

  it("read-only: no Reopen", () => {
    renderRow(true);
    expect(screen.getByText("Filed the plea")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Reopen/ })).not.toBeInTheDocument();
  });

  it("open matter: Reopen is offered", () => {
    renderRow(false);
    expect(screen.getByRole("button", { name: /Reopen/ })).toBeInTheDocument();
  });
});

describe("Disbursements on a locked matter", () => {
  it("read-only: no New Disbursement, and the list is still shown", async () => {
    renderDisbursements(true);
    await waitFor(() => expect(screen.getByText("Sheriff fee")).toBeInTheDocument());
    expect(screen.queryByTestId("create-disbursement-trigger")).not.toBeInTheDocument();
    // No row actions either: no Edit, no Write off (an UNBILLED disbursement).
    expect(screen.queryByTestId("disbursement-actions-d1")).not.toBeInTheDocument();
  });

  it("open matter: New Disbursement is offered", async () => {
    renderDisbursements(false);
    await waitFor(() => expect(screen.getByText("Sheriff fee")).toBeInTheDocument());
    expect(screen.getByTestId("create-disbursement-trigger")).toBeInTheDocument();
    expect(screen.getByTestId("disbursement-actions-d1")).toBeInTheDocument();
  });
});

describe("Prescription trackers on a locked matter", () => {
  it.each<MatterStatus>(["CLOSED", "ARCHIVED"])(
    "%s: no New prescription tracker",
    async (status) => {
      renderCourtDates(status);
      await waitFor(() =>
        expect(screen.getByTestId("prescription-tracker-list")).toBeInTheDocument()
      );
      expect(screen.queryByTestId("create-prescription-trigger")).not.toBeInTheDocument();
    }
  );

  it.each<MatterStatus>(["ACTIVE", "COMPLETED"])(
    "%s: New prescription tracker is offered",
    async (status) => {
      renderCourtDates(status);
      await waitFor(() =>
        expect(screen.getByTestId("prescription-tracker-list")).toBeInTheDocument()
      );
      expect(screen.getByTestId("create-prescription-trigger")).toBeInTheDocument();
    }
  );
});

describe("Fee estimate on a locked matter", () => {
  it("read-only: no Edit on an existing estimate, and no Set on an empty one", () => {
    render(
      <BudgetPanel
        slug="acme"
        projectId="p1"
        budget={BUDGET}
        canManage
        defaultCurrency="ZAR"
        readOnly
      />
    );
    expect(screen.getByText("Fee estimate status")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Edit/ })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /Delete/ })).not.toBeInTheDocument();
    cleanup();

    render(
      <BudgetPanel
        slug="acme"
        projectId="p1"
        budget={null}
        canManage
        defaultCurrency="ZAR"
        readOnly
      />
    );
    expect(screen.getByText("No fee estimate set")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("open matter: Edit is offered", () => {
    render(
      <BudgetPanel slug="acme" projectId="p1" budget={BUDGET} canManage defaultCurrency="ZAR" />
    );
    expect(screen.getByRole("button", { name: /Edit/ })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: /Delete/ })).toBeInTheDocument();
  });
});
