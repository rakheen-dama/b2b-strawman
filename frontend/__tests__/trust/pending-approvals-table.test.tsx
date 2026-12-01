import { afterEach, describe, expect, it, vi } from "vitest";
import { cleanup, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";

// Phase 95 680A: what awaits approval on every trust account, and who may approve which row.

vi.mock("server-only", () => ({}));

const actions = vi.hoisted(() => ({ approveTransaction: vi.fn(), rejectTransaction: vi.fn() }));
vi.mock("@/app/(app)/org/[slug]/trust-accounting/transactions/actions", () => actions);

const nav = vi.hoisted(() => ({ refresh: vi.fn() }));
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: nav.refresh, replace: vi.fn(), prefetch: vi.fn() }),
}));
const toasts = vi.hoisted(() => ({ success: vi.fn(), error: vi.fn() }));
vi.mock("sonner", () => ({ toast: toasts }));

import { PendingApprovalsTable } from "@/components/trust/PendingApprovalsTable";
import { PendingApprovalsPanel } from "@/components/trust/PendingApprovalsPanel";
import { ApprovalBadge } from "@/components/trust/approval-badge";
import type { PendingApproval } from "@/lib/types/trust";
import { pendingApproval, pendingPage } from "../helpers/pending-approvals";
import { A, B, X, trustAccount } from "../helpers/trust-accounts";

const ME = "member-me";
const SECOND = "A different member must give the second approval";
const RECORDER = "A different member must approve this transaction.";
const CLOSED_ACCOUNT = "Trust account is closed";
const CLOSED_MATTER = "This matter is closed. Reopen it to post trust money to it.";

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

function renderTable(
  rows: PendingApproval[],
  props: Partial<React.ComponentProps<typeof PendingApprovalsTable>> = {}
) {
  return render(
    <PendingApprovalsTable
      rows={rows}
      currency="ZAR"
      slug="acme"
      canApprove
      currentMemberId={ME}
      empty={<p>none</p>}
      {...props}
    />
  );
}

const row = (id: string) => within(screen.getByTestId(`pending-approval-row-${id}`));
const approveIn = (id: string) => row(id).getByTestId("approve-button");
const rejectIn = (id: string) => row(id).getByTestId("reject-button");

describe("PendingApprovalsTable — the rows", () => {
  it("shows the columns in order, the account masked, and the closed badge", () => {
    renderTable([pendingApproval("p-b"), pendingApproval("p-x", { account: X })]);

    expect(screen.getAllByRole("columnheader").map((h) => h.textContent)).toEqual([
      "Date",
      "Account",
      "Type",
      "Client",
      "Matter",
      "Reference",
      "Amount",
      "Recorded by",
      "Approval",
      "Actions",
    ]);
    expect(row("p-b").getByText("Second Trust · ••••2222")).toBeInTheDocument();
    expect(row("p-b").queryByText("Closed")).not.toBeInTheDocument();
    expect(row("p-x").getByText("Old Trust · ••••5555")).toBeInTheDocument();
    expect(row("p-x").getByText("Closed")).toBeInTheDocument();
    for (const text of ["Payment", "Dlamini Holdings", "Erf 1182 Sandton transfer", "Bob Pillay"]) {
      expect(row("p-b").getByText(text)).toBeInTheDocument();
    }
    expect(document.body.textContent).toMatch(/R\s?18\s?500/);
    // A payment's description is not where the money goes (A-5)
    expect(screen.queryByText("Transfer duty")).not.toBeInTheDocument();
  });

  it("an allocation says where the money goes; its client and matter are empty", () => {
    renderTable([
      pendingApproval("alloc", {
        transaction: {
          transactionType: "UNIDENT_ALLOC_OUT",
          typeLabel: "Unidentified deposit allocated",
          description: "To Dlamini Holdings — Erf 1182: deposit",
        },
        clientName: null,
        matterName: null,
        recordedByName: null,
      }),
      // A member without a name: the resolver answers ""
      pendingApproval("noname", { recordedByName: "" }),
    ]);
    const noname = screen.getByTestId("pending-approval-row-noname").querySelectorAll("td");
    expect(noname[7]).toHaveTextContent(/^—$/);
    expect(row("alloc").getByText("To Dlamini Holdings — Erf 1182: deposit")).toBeInTheDocument();
    const cells = screen.getByTestId("pending-approval-row-alloc").querySelectorAll("td");
    expect(cells[3]).toHaveTextContent(/^—/);
    expect(cells[4]).toHaveTextContent(/^—/);
    expect(cells[7]).toHaveTextContent(/^—/);
  });

  it("the reference opens the row's own account, filtered to what awaits approval", () => {
    renderTable([pendingApproval("p-b", { account: B }), pendingApproval("p-a", { account: A })]);
    expect(row("p-b").getByRole("link", { name: "P-B" })).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/transactions?account=acc-b&status=AWAITING_APPROVAL"
    );
    expect(row("p-a").getByRole("link", { name: "P-A" })).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/transactions?account=acc-a&status=AWAITING_APPROVAL"
    );
  });

  // OBS F-1: Amount was cut under the sticky Actions column. jsdom has no layout: the widths were
  // measured in a browser (`qa_cycle/evidence/phase95/680A/obs/13-*`); this pins what carries them.
  it("the columns are low enough for a 918 px frame, and Actions never lies over an amount", () => {
    renderTable([pendingApproval("p")]);
    const heads = screen.getAllByRole("columnheader");
    const cells = [...screen.getByTestId("pending-approval-row-p").querySelectorAll("td")];
    const floors = ["3.75rem", "6rem", "6rem", "5rem", "5rem", "5rem", "", "5rem", "5rem", ""];
    expect(heads.map((h) => h.style.minWidth)).toEqual(floors);
    expect(cells.map((c) => c.style.minWidth)).toEqual(floors);
    cells.forEach((cell, i) => {
      // Amount alone never wraps, and no column is hidden at any width (X3)
      expect(cell).toHaveClass(i === 6 ? "whitespace-nowrap" : "whitespace-normal");
      expect(cell).not.toHaveClass("hidden");
    });
    for (const actions of [heads[9], cells[9]]) {
      expect(actions).toHaveClass("sticky", "@min-[36rem]:@max-[49rem]:static");
    }
    expect(heads[7]).toHaveClass("whitespace-normal");
    expect(screen.getByTestId("approval-actions-p")).toHaveClass(
      "[&>div]:flex-wrap",
      "[&_button]:whitespace-normal",
      "@max-[62rem]:[&_button]:px-2"
    );
    expect(
      screen.getByRole("table").closest('[data-slot="data-table"]')!.parentElement
    ).toHaveClass("@max-[62rem]:[&_td]:px-1", "@max-[62rem]:[&_th]:px-1");
  });

  it("the pager's links keep the query", () => {
    renderTable([pendingApproval("p-b")], {
      pager: { pageIndex: 1, pageCount: 3, basePath: "/x/approvals", query: { q: "1", page: "1" } },
    });
    expect(screen.getAllByRole("link").map((a) => a.getAttribute("href"))).toEqual(
      expect.arrayContaining(["/x/approvals?q=1&page=0", "/x/approvals?q=1&page=2"])
    );
  });

  it("nothing pending: the empty slot instead of a table", () => {
    renderTable([]);
    expect(screen.getByText("none")).toBeInTheDocument();
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });
});

describe("PendingApprovalsTable — who may approve", () => {
  it("without the capability: no Actions column, no button", () => {
    renderTable([pendingApproval("p-b")], { canApprove: false });
    expect(screen.queryByRole("columnheader", { name: "Actions" })).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(row("p-b").getByText("Needs approval")).toBeInTheDocument();
  });

  it.each<[string, Parameters<typeof pendingApproval>[1], string, string | null, string]>([
    ["single, recorded by another", {}, "Needs approval", null, "Approve"],
    [
      "single, recorded by me",
      { transaction: { recordedBy: ME } },
      "Needs approval",
      RECORDER,
      "Approve",
    ],
    [
      "dual, none given yet, recorded by me",
      { approvalMode: "DUAL", transaction: { recordedBy: ME } },
      "Needs approval",
      null,
      "Approve",
    ],
    [
      "dual, the first one mine",
      { approvalMode: "DUAL", firstApprovedBy: ME },
      "Needs a second approval",
      SECOND,
      "Approved by you",
    ],
    [
      "dual, the first one another's, recorded by me",
      { approvalMode: "DUAL", firstApprovedBy: "member-x", transaction: { recordedBy: ME } },
      "Needs a second approval",
      null,
      "Approve",
    ],
    // The account was dual when I gave the first approval, and is single now (A-3)
    [
      "single, a first approval of mine left over",
      { firstApprovedBy: ME },
      "Needs approval",
      null,
      "Approve",
    ],
    ["a closed account", { account: X }, "Needs approval", CLOSED_ACCOUNT, "Approve"],
    [
      "a closed account, the first approval mine",
      { account: X, approvalMode: "DUAL", firstApprovedBy: ME },
      "Needs a second approval",
      CLOSED_ACCOUNT,
      "Approved by you",
    ],
  ])("%s", (_case, overrides, status, reason, label) => {
    renderTable([pendingApproval("p", overrides)]);

    expect(row("p").getByText(status)).toBeInTheDocument();
    const approve = approveIn("p");
    expect(approve).toHaveTextContent(new RegExp(`^${label}$`));
    expect(rejectIn("p")).toBeEnabled();
    if (reason === null) {
      expect(approve).toBeEnabled();
      expect(approve).not.toHaveAttribute("title");
      expect(approve).not.toHaveAttribute("aria-describedby");
    } else {
      expect(approve).toBeDisabled();
      expect(approve).toHaveAttribute("title", reason);
      expect(approve).toHaveAccessibleDescription(reason);
      expect(row("p").getByText(reason)).toBeVisible();
    }
  });

  it("an unresolved viewer is never disabled: the server decides", () => {
    renderTable([pendingApproval("p", { transaction: { recordedBy: "" } })], {
      currentMemberId: "",
    });
    expect(approveIn("p")).toBeEnabled();
  });
});

describe("PendingApprovalsTable — acting on a row", () => {
  it("a refusal is a toast with the server's text, and the list is read again (P-7)", async () => {
    actions.approveTransaction.mockResolvedValue({ success: false, error: CLOSED_MATTER });
    const user = userEvent.setup();
    renderTable([pendingApproval("p")]);

    await user.click(approveIn("p"));

    await waitFor(() => expect(toasts.error.mock.calls).toEqual([[CLOSED_MATTER]]));
    expect(nav.refresh).toHaveBeenCalledTimes(1);
    expect(screen.queryByText(CLOSED_MATTER)).not.toBeInTheDocument();
    expect(approveIn("p")).toBeEnabled();
  });

  it("a call that fails is a toast too", async () => {
    actions.approveTransaction.mockRejectedValue(new Error("boom"));
    const user = userEvent.setup();
    renderTable([pendingApproval("p")]);
    await user.click(approveIn("p"));
    await waitFor(() =>
      expect(toasts.error.mock.calls).toEqual([["An unexpected error occurred"]])
    );
  });

  it.each([
    ["APPROVED", "Transaction approved"],
    ["AWAITING_APPROVAL", "Approval recorded — 1 of 2 approvals. A second approver is required."],
  ])("approved, now %s: says so and reads the list again", async (status, message) => {
    actions.approveTransaction.mockResolvedValue({ success: true, transaction: { status } });
    const user = userEvent.setup();
    renderTable([pendingApproval("p"), pendingApproval("q")]);

    await user.click(approveIn("q"));

    await waitFor(() => expect(toasts.success.mock.calls).toEqual([[message]]));
    expect(actions.approveTransaction.mock.calls).toEqual([["q", expect.any(String)]]);
    expect(nav.refresh).toHaveBeenCalledTimes(1);
    expect(toasts.error).not.toHaveBeenCalled();
  });

  it("rejecting needs a reason; a refusal stays in its dialog", async () => {
    actions.rejectTransaction.mockResolvedValue({ success: false, error: "No longer pending" });
    const user = userEvent.setup();
    // Reject is offered where Approve is not
    renderTable([pendingApproval("p", { account: X, transaction: { recordedBy: ME } })]);

    await user.click(rejectIn("p"));
    await user.click(await screen.findByTestId("confirm-reject-button"));
    expect(await screen.findByText("Reason is required")).toBeInTheDocument();
    expect(actions.rejectTransaction).not.toHaveBeenCalled();

    await user.type(screen.getByTestId("rejection-reason-input"), "Account closed");
    await user.click(screen.getByTestId("confirm-reject-button"));
    await waitFor(() =>
      expect(actions.rejectTransaction.mock.calls).toEqual([
        ["p", "Account closed", expect.any(String)],
      ])
    );
    const dialog = await screen.findByRole("dialog");
    expect(await within(dialog).findByText("No longer pending")).toBeInTheDocument();
    expect(toasts.error).not.toHaveBeenCalled();
  });

  it("a refresh with new rows keeps an open reject dialog", async () => {
    const user = userEvent.setup();
    const { rerender } = renderTable([pendingApproval("p")]);
    await user.click(rejectIn("p"));
    await user.type(await screen.findByTestId("rejection-reason-input"), "Wrong");
    rerender(
      <PendingApprovalsTable
        rows={[pendingApproval("p"), pendingApproval("q")]}
        currency="ZAR"
        slug="acme"
        canApprove
        currentMemberId={ME}
        empty={<p>none</p>}
      />
    );
    expect(screen.getByTestId("rejection-reason-input")).toHaveValue("Wrong");
  });
});

describe("ApprovalBadge — the two props are additive (680A)", () => {
  it("without them a refusal stays under the buttons and nothing is refreshed", async () => {
    actions.approveTransaction.mockResolvedValue({ success: false, error: CLOSED_MATTER });
    const user = userEvent.setup();
    render(<ApprovalBadge transactionId="t" status="AWAITING_APPROVAL" />);

    const approve = screen.getByTestId("approve-button");
    expect(approve).not.toHaveAttribute("title");
    expect(approve).not.toHaveAttribute("aria-describedby");
    await user.click(approve);

    expect(await screen.findByText(CLOSED_MATTER)).toBeInTheDocument();
    expect(toasts.error).not.toHaveBeenCalled();
    expect(nav.refresh).not.toHaveBeenCalled();
  });

  it("the first approver's title is as before, with no second line", () => {
    render(
      <ApprovalBadge
        transactionId="t"
        status="AWAITING_APPROVAL"
        firstApprovedBy={ME}
        currentMemberId={ME}
      />
    );
    expect(screen.getByTestId("approve-button")).toHaveAttribute("title", SECOND);
    expect(screen.queryByText(SECOND)).not.toBeInTheDocument();
  });
});

describe("PendingApprovalsPanel", () => {
  type PanelProps = React.ComponentProps<typeof PendingApprovalsPanel>;
  function renderPanel(result: PanelProps["result"], props: Partial<PanelProps> = {}) {
    return render(
      <PendingApprovalsPanel
        slug="acme"
        result={result}
        currency="ZAR"
        canApprove
        currentMemberId={ME}
        accountInView
        {...props}
      />
    );
  }
  const ok = (
    rows: PendingApproval[],
    page: Parameters<typeof pendingPage>[1] = { size: 100 }
  ): PanelProps["result"] => ({ state: "ok", data: pendingPage(rows, page) });
  const panel = () => within(screen.getByTestId("pending-approvals-panel"));

  it.each([
    ["3 across 2 accounts", [A, B, A], undefined],
    ["1 across 1 account", [B], undefined],
    ["2 across 1 account", [A, A], undefined],
    // Not every row was read, so the accounts cannot be counted (A-8)
    ["120 awaiting approval", [A, B], 120],
  ])("%s", (subtitle, accounts, totalElements) => {
    renderPanel(
      ok(
        accounts.map((account, i) => pendingApproval(`p${i}`, { account })),
        { size: 100, ...(totalElements && { totalElements }) }
      )
    );
    expect(
      panel().getByText("Awaiting approval", { selector: "[data-slot='card-title']" })
    ).toBeInTheDocument();
    expect(panel().getByText(subtitle)).toBeInTheDocument();
  });

  it("shows five of seven rows, counts the accounts of them all, and links to the rest", () => {
    const C = trustAccount("acc-c", { accountName: "Third Trust" });
    renderPanel(
      ok([1, 2, 3, 4, 5, 6, 7].map((n) => pendingApproval(`p${n}`, { account: n === 7 ? C : B })))
    );
    expect(panel().getAllByTestId(/^pending-approval-row-/)).toHaveLength(5);
    expect(panel().getByText("7 across 2 accounts")).toBeInTheDocument();
    expect(panel().getByRole("link", { name: "View all awaiting approval" })).toHaveAttribute(
      "href",
      "/org/acme/trust-accounting/approvals"
    );
    expect(panel().queryByText(/^Page /)).not.toBeInTheDocument();
  });

  it("acts on a row as the page does", () => {
    renderPanel(ok([pendingApproval("p", { transaction: { recordedBy: ME } })]));
    expect(approveIn("p")).toBeDisabled();
    expect(rejectIn("p")).toBeEnabled();
    cleanup();
    renderPanel(ok([pendingApproval("p")]), { canApprove: false });
    expect(panel().queryByRole("button")).not.toBeInTheDocument();
  });

  it("nothing pending, a failed read, and one that is not allowed", () => {
    renderPanel(ok([]));
    expect(panel().getByText("Nothing is awaiting approval.")).toBeInTheDocument();
    expect(panel().queryByText(/across/)).not.toBeInTheDocument();
    cleanup();

    renderPanel({ state: "error" });
    expect(
      panel().getByText("Awaiting approval could not be loaded. Please try again later.")
    ).toBeInTheDocument();
    cleanup();

    renderPanel({ state: "absent" });
    expect(screen.queryByTestId("pending-approvals-panel")).not.toBeInTheDocument();
  });

  it("with no account in view: only when something is pending", () => {
    renderPanel(ok([]), { accountInView: false });
    expect(screen.queryByTestId("pending-approvals-panel")).not.toBeInTheDocument();
    renderPanel(ok([pendingApproval("p", { account: X })]), { accountInView: false });
    expect(panel().getByText("Old Trust · ••••5555")).toBeInTheDocument();
  });
});
