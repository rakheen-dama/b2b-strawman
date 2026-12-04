import { describe, it, expect, vi, afterEach, beforeEach } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";

vi.mock("server-only", () => ({}));

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: vi.fn(), prefetch: vi.fn() }),
  usePathname: () => "/org/acme/settings/matters",
  useSearchParams: () => new URLSearchParams(),
}));

const { mockGet, MockApiError } = vi.hoisted(() => {
  class MockApiError extends Error {
    constructor(
      public status: number,
      message: string
    ) {
      super(message);
      this.name = "ApiError";
    }
  }
  return { mockGet: vi.fn(), MockApiError };
});
vi.mock("@/lib/api", () => ({ api: { get: mockGet }, ApiError: MockApiError }));

const mockFetchMyCapabilities = vi.hoisted(() => vi.fn());
const mockGetTakeOnReport = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/capabilities", () => ({
  fetchMyCapabilities: (...args: unknown[]) => mockFetchMyCapabilities(...args),
}));

vi.mock("@/app/(app)/org/[slug]/settings/matters/take-on-actions", () => ({
  uploadTakeOnFile: vi.fn(),
  addTakeOnSource: vi.fn(),
  removeTakeOnSource: vi.fn(),
  setSheet: vi.fn(),
  saveMapping: vi.fn(),
  savePosition: vi.fn(),
  validateBatch: vi.fn(),
  cancelBatch: vi.fn(),
  fetchTakeOnBatch: vi.fn(),
  fetchTakeOnPreview: vi.fn().mockResolvedValue({ success: false, error: "not used" }),
  fetchTakeOnRows: vi.fn().mockResolvedValue({
    success: true,
    data: { content: [], page: { totalElements: 0, totalPages: 0, size: 50, number: 0 } },
  }),
  fetchTakeOnCustomFields: vi.fn().mockResolvedValue({ success: true, data: [] }),
  fetchTakeOnBankingAccounts: vi.fn().mockResolvedValue({ success: true, data: [] }),
  downloadTakeOnTemplate: vi.fn(),
  getTakeOnReport: mockGetTakeOnReport,
  attest: vi.fn(),
  revokeSignOff: vi.fn(),
  commitBatch: vi.fn(),
  createPortalContacts: vi.fn(),
  downloadTakeOnResult: vi.fn(),
  acknowledgeGoLiveItem: vi.fn(),
  withdrawGoLiveItem: vi.fn(),
}));

import { renderTakeOnTab } from "@/app/(app)/org/[slug]/settings/matters/_tabs/take-on-tab";
import type { TakeOnBatch, TakeOnBatchSummary, TakeOnDatasetCatalogue } from "@/lib/types";
import { TAKE_ON_REPORT_NEEDS_MANAGE_TRUST } from "@/components/take-on/results-step";
import {
  GO_LIVE_TEXT,
  TAKE_ON_REPORT_17313,
  TRUST_SIGN_OFF,
  goLiveItems,
  trustBatch,
} from "./fixtures";

const BATCH_ID = "0b6a2f4e-1c3d-4e5f-8a9b-0c1d2e3f4a5b";

function catalogue(
  dataset: TakeOnDatasetCatalogue["dataset"],
  completedBatches: number,
  sections: TakeOnDatasetCatalogue["sections"] = [{ section: "MAIN", label: "File", fields: [] }]
): TakeOnDatasetCatalogue {
  return {
    dataset,
    label: dataset,
    requiresCutoverDate: dataset === "TRUST_POSITION" || dataset === "DEBTOR_BALANCES",
    requiresTrustAccount: dataset === "TRUST_POSITION",
    customFieldEntityType: null,
    sections,
    completedBatches,
  };
}

// Deliberately out of order: the picker orders clients → matters → trust → debtors itself.
const DATASETS: TakeOnDatasetCatalogue[] = [
  catalogue("DEBTOR_BALANCES", 0),
  catalogue("TRUST_POSITION", 0, [
    { section: "CLIENT_LEDGER", label: "", fields: [] },
    { section: "UNIDENTIFIED_DEPOSITS", label: "", fields: [] },
    { section: "INVESTMENTS", label: "", fields: [] },
    { section: "OUTSTANDING_ITEMS", label: "", fields: [] },
  ]),
  catalogue("CLIENTS", 2),
  catalogue("MATTERS", 1),
];

const SUMMARY: TakeOnBatchSummary = {
  id: BATCH_ID,
  dataset: "CLIENTS",
  status: "VALIDATED",
  name: "Clients from the previous system",
  cutoverDate: null,
  totalRows: 12,
  validRows: 10,
  errorRows: 2,
  createdByName: "Alice Owner",
  createdAt: "2026-11-23T08:00:00Z",
};

const BATCH: TakeOnBatch = {
  id: BATCH_ID,
  dataset: "CLIENTS",
  status: "VALIDATED",
  name: "Clients from the previous system",
  cutoverDate: null,
  trustAccountId: null,
  sources: [],
  counts: {
    total: 12,
    valid: 10,
    error: 2,
    duplicate: 0,
    blocks: 0,
    created: 0,
    skipped: 0,
    failed: 0,
  },
  validationHash: "h",
  validatedAt: "2026-11-23T09:00:00Z",
  allowedActions: ["ADD_SOURCE", "CANCEL"],
  createdAt: "2026-11-23T08:00:00Z",
  cancelledAt: null,
  commitStartedAt: null,
  completedAt: null,
  lastError: null,
  signOffs: [],
  attestationStatement: null,
  summary: null,
  midMonthAcknowledged: false,
  position: null,
  trustAccountName: null,
  reportId: null,
};

function routeGets(batch: () => Promise<unknown>) {
  mockGet.mockImplementation(async (endpoint: string) => {
    if (endpoint === "/api/take-on/datasets") return DATASETS;
    if (endpoint.startsWith("/api/take-on/batches?")) {
      return {
        content: [SUMMARY],
        page: { totalElements: 1, totalPages: 1, size: 20, number: 0 },
      };
    }
    if (endpoint.startsWith("/api/take-on/batches/")) return batch();
    if (endpoint === "/api/take-on/go-live-checklist") {
      return goLiveItems({
        TRUST_RECORDS_RETAINED: { name: "Alice Owner", at: "2026-11-24T08:00:00Z" },
      });
    }
    throw new Error(`unexpected GET ${endpoint}`);
  });
}

async function renderTab(searchParams: Record<string, string> = { tab: "take-on" }) {
  render(await renderTakeOnTab({ slug: "acme", searchParams }));
}

describe("Matters › Take-on tab", () => {
  beforeEach(() => routeGets(async () => BATCH));

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
  });

  it("shows the four dataset cards in take-on order with the guidance line and completed counts", async () => {
    await renderTab();
    expect(screen.getByTestId("take-on-header")).toHaveTextContent("Take-on");
    expect(screen.getByTestId("take-on-guidance")).toHaveTextContent(
      "Take on clients first, then matters, then the trust position, then debtors."
    );
    const cards = screen
      .getAllByTestId(/^take-on-dataset-(?!picker)/)
      .map((card) => card.getAttribute("data-testid"));
    expect(cards).toEqual([
      "take-on-dataset-clients",
      "take-on-dataset-matters",
      "take-on-dataset-trust-position",
      "take-on-dataset-debtor-balances",
    ]);
    expect(
      within(screen.getByTestId("take-on-dataset-trust-position")).getByText(
        "Trust opening position"
      )
    ).toBeInTheDocument();
    expect(screen.getByTestId("take-on-completed-clients")).toHaveTextContent("2 completed");
    expect(screen.getByTestId("take-on-completed-matters")).toHaveTextContent("1 completed");
    expect(screen.getByTestId("take-on-start-debtor-balances")).toBeInTheDocument();
    // The trust position has one template per section.
    expect(
      screen.getByTestId("take-on-template-trust-position-unidentified-deposits")
    ).toHaveTextContent("Template: Unidentified deposits");
  });

  it("shows the go-live checklist beside the dataset picker, fetched with it (656A)", async () => {
    await renderTab();
    const card = screen.getByTestId("take-on-go-live-card");
    // Beside the picker: both in the same two-column row, the checklist second.
    expect(card.parentElement).toBe(screen.getByTestId("take-on-dataset-picker").parentElement);
    expect(
      within(card).getByTestId("take-on-go-live-text-trust-records-retained")
    ).toHaveTextContent(GO_LIVE_TEXT.TRUST_RECORDS_RETAINED);
    expect(
      screen.getByTestId("take-on-go-live-acknowledged-trust-records-retained")
    ).toHaveTextContent("Acknowledged by Alice Owner on 24 Nov 2026");
    expect(screen.getByTestId("take-on-go-live-acknowledge-auditor-informed")).toBeInTheDocument();
    expect(mockGet).toHaveBeenCalledWith("/api/take-on/go-live-checklist");
  });

  it("lists the history with a link to each batch's wizard", async () => {
    await renderTab();
    const link = screen.getByTestId(`take-on-history-link-${BATCH_ID}`);
    expect(link).toHaveTextContent("Clients from the previous system");
    expect(link).toHaveAttribute(
      "href",
      `/org/acme/settings/matters?tab=take-on&batch=${BATCH_ID}`
    );
    expect(screen.getByTestId(`take-on-history-status-${BATCH_ID}`)).toHaveTextContent("Validated");
  });

  it("opens the wizard for ?batch= with a way back", async () => {
    await renderTab({ tab: "take-on", batch: BATCH_ID });
    expect(screen.getByTestId("take-on-wizard")).toBeInTheDocument();
    expect(screen.getByTestId("take-on-back")).toHaveAttribute(
      "href",
      "/org/acme/settings/matters?tab=take-on"
    );
    expect(screen.queryByTestId("take-on-dataset-picker")).not.toBeInTheDocument();
    // only a trust take-on has a report, so only it asks for the caller's capabilities
    expect(mockFetchMyCapabilities).not.toHaveBeenCalled();
  });

  // FU-95-7c: the trust take-on report needs VIEW_TRUST + MANAGE_TRUST
  describe("a completed trust take-on's report", () => {
    const COMPLETED_TRUST = trustBatch({
      status: "COMPLETED",
      signOffs: [TRUST_SIGN_OFF],
      allowedActions: ["DOWNLOAD_RESULT"],
      completedAt: "2026-11-24T10:00:00Z",
      reportId: "report-1",
    });
    const member = (capabilities: string[]) => ({
      capabilities,
      role: "Trust take-on",
      isAdmin: false,
      isOwner: false,
      memberId: "m-1",
    });

    beforeEach(() => routeGets(async () => COMPLETED_TRUST));

    it("is not read for a take-on reader without MANAGE_TRUST, who is told why", async () => {
      mockFetchMyCapabilities.mockResolvedValue(member(["MANAGE_TAKE_ON", "VIEW_TRUST"]));
      await renderTab({ tab: "take-on", batch: BATCH_ID });

      expect(screen.getByTestId("take-on-report-needs-manage-trust")).toHaveTextContent(
        TAKE_ON_REPORT_NEEDS_MANAGE_TRUST
      );
      expect(mockGetTakeOnReport).not.toHaveBeenCalled();
      expect(screen.queryByTestId("take-on-report-summary")).not.toBeInTheDocument();
      expect(screen.queryByTestId("take-on-report-downloads")).not.toBeInTheDocument();
    });

    it("is read for a member holding MANAGE_TRUST and VIEW_TRUST, and for the owner", async () => {
      mockGetTakeOnReport.mockResolvedValue({ success: true, data: TAKE_ON_REPORT_17313 });
      for (const caps of [
        member(["MANAGE_TAKE_ON", "VIEW_TRUST", "MANAGE_TRUST"]),
        { ...member([]), isOwner: true },
      ]) {
        mockFetchMyCapabilities.mockResolvedValue(caps);
        await renderTab({ tab: "take-on", batch: BATCH_ID });
        expect(await screen.findByTestId("take-on-report-summary")).toBeInTheDocument();
        expect(screen.queryByTestId("take-on-report-needs-manage-trust")).not.toBeInTheDocument();
        cleanup();
      }
      expect(mockGetTakeOnReport).toHaveBeenCalledWith("report-1");
    });

    it("leaves the decision to the backend when the capabilities cannot be read", async () => {
      mockFetchMyCapabilities.mockRejectedValue(new Error("down"));
      mockGetTakeOnReport.mockResolvedValue({ success: true, data: TAKE_ON_REPORT_17313 });
      await renderTab({ tab: "take-on", batch: BATCH_ID });
      expect(await screen.findByTestId("take-on-report-summary")).toBeInTheDocument();
    });
  });

  it("falls back to the picker with a notice when the batch is not available", async () => {
    routeGets(async () => {
      throw new MockApiError(404, "Take-on batch not found");
    });
    await renderTab({ tab: "take-on", batch: BATCH_ID });
    expect(screen.getByTestId("take-on-batch-notice")).toHaveTextContent(
      "That take-on batch is not available."
    );
    expect(screen.getByTestId("take-on-dataset-picker")).toBeInTheDocument();
    expect(screen.queryByTestId("take-on-wizard")).not.toBeInTheDocument();
  });

  it("treats a malformed ?batch= as not available without calling the backend", async () => {
    await renderTab({ tab: "take-on", batch: "not-a-uuid" });
    expect(screen.getByTestId("take-on-batch-notice")).toBeInTheDocument();
    expect(mockGet).not.toHaveBeenCalledWith(expect.stringMatching(/batches\/not-a-uuid/));
  });

  it("renders a one-line notice instead of throwing on a 403", async () => {
    mockGet.mockRejectedValue(new MockApiError(403, "Access denied"));
    await renderTab();
    expect(screen.getByTestId("take-on-load-notice")).toHaveTextContent(
      "You don't have access to take-on."
    );
    expect(screen.queryByTestId("take-on-dataset-picker")).not.toBeInTheDocument();
    expect(screen.queryByTestId("take-on-go-live-card")).not.toBeInTheDocument();
  });
});
