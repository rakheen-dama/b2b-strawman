import type React from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { cleanup, fireEvent, render, screen, within } from "@testing-library/react";

// Phase 95 683A: Trust › Reconciliation › Trust creditors, all accounts (firm-wide, no switcher).
// 683B: the month's stored firm-wide list, or why nothing is stored (P-1 (a)).

vi.mock("server-only", () => ({}));

const mockFetch = vi.hoisted(() => vi.fn());
const mockFetchStored = vi.hoisted(() => vi.fn());
vi.mock("@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions", () => ({
  fetchFirmCreditorList: (...args: unknown[]) => mockFetch(...args),
  fetchFirmMonthlyList: (...args: unknown[]) => mockFetchStored(...args),
}));

const mockSettings = vi.hoisted(() => vi.fn());
vi.mock("@/lib/api/settings", () => ({ getOrgSettings: () => mockSettings() }));

// "Today" on the SA calendar: the month picker's max and the page's date checks
const today = vi.hoisted(() => ({ value: "2026-05-15" }));
vi.mock("@b2mash/shared/date", async (importOriginal) => ({
  ...(await importOriginal<typeof import("@b2mash/shared/date")>()),
  todayInSA: () => today.value,
}));

const nav = vi.hoisted(() => ({ replace: vi.fn() }));
vi.mock("next/navigation", () => ({
  redirect: (href: string) => {
    throw new Error(`NEXT_REDIRECT ${href}`);
  },
  notFound: () => {
    throw new Error("NEXT_NOT_FOUND");
  },
  useRouter: () => ({ push: vi.fn(), refresh: vi.fn(), replace: nav.replace, prefetch: vi.fn() }),
  usePathname: () => "/org/acme/trust-accounting/reconciliation/all-accounts",
}));

// What the server page hands the client components (RSC boundary): captured, still rendered
const clientProps = vi.hoisted(() => ({
  rows: [] as Record<string, unknown>[],
  afterLock: [] as Record<string, unknown>[],
  picker: [] as Record<string, unknown>[],
}));
vi.mock("@/components/trust/FirmCreditorListTable", async (importOriginal) => {
  const actual = await importOriginal<typeof import("@/components/trust/FirmCreditorListTable")>();
  return {
    FirmCreditorListTable: (props: React.ComponentProps<typeof actual.FirmCreditorListTable>) => {
      clientProps.rows.push(props as unknown as Record<string, unknown>);
      return <actual.FirmCreditorListTable {...props} />;
    },
  };
});
vi.mock("@/components/trust/FirmCreditorListAfterLockTable", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/FirmCreditorListAfterLockTable")>();
  return {
    FirmCreditorListAfterLockTable: (
      props: React.ComponentProps<typeof actual.FirmCreditorListAfterLockTable>
    ) => {
      clientProps.afterLock.push(props as unknown as Record<string, unknown>);
      return <actual.FirmCreditorListAfterLockTable {...props} />;
    },
  };
});
vi.mock("@/components/trust/FirmCreditorListMonthPicker", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/components/trust/FirmCreditorListMonthPicker")>();
  return {
    FirmCreditorListMonthPicker: (
      props: React.ComponentProps<typeof actual.FirmCreditorListMonthPicker>
    ) => {
      clientProps.picker.push(props as unknown as Record<string, unknown>);
      return <actual.FirmCreditorListMonthPicker {...props} />;
    },
  };
});

import FirmCreditorListPage from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/all-accounts/page";
import { formatCurrency, formatLocalDate } from "@/lib/format";
import type {
  FirmCreditorAccount,
  FirmCreditorAfterLockEntry,
  FirmCreditorList,
  FirmCreditorRow,
  FirmMonthlyList,
  FirmMonthlyListAccount,
  FirmMonthlyListLateEntry,
  FirmMonthlyListSummary,
  TrustAccount,
} from "@/lib/types";
import { unserializableProps } from "../helpers/rsc-props";
import { A, B, I, X } from "../helpers/trust-accounts";

const PAGE = "/org/acme/trust-accounting/reconciliation/all-accounts";
const RECONCILIATION = "/org/acme/trust-accounting/reconciliation";
const LIVE_NOTE = "Not locked — this account's reconciliation for the month is not complete";
const S86_3_NOTE =
  "Section 86(3) placements net to nil across the trust accounts and are not listed as a creditor.";

/** The API's account for a fixture account: its name and last four only, never the number. */
function account(
  a: TrustAccount,
  overrides: Partial<FirmCreditorAccount> = {}
): FirmCreditorAccount {
  return {
    trustAccountId: a.id,
    accountName: a.accountName,
    accountNumberLast4: a.accountNumberLast4 ?? null,
    accountType: a.accountType,
    investmentBasis: a.investmentBasis,
    status: a.status,
    source: "LIVE",
    note: LIVE_NOTE,
    monthlyListId: null,
    lockedOn: null,
    moneySide: 0,
    bankKnown: false,
    creditorTotal: 0,
    ...overrides,
  };
}

function row(overrides: Partial<FirmCreditorRow> = {}): FirmCreditorRow {
  return {
    kind: "CLIENT",
    name: "Thandi Mokoena",
    clientId: "client-1",
    trustAccountId: "acc-a",
    accountCount: 1,
    generalBalance: 1000,
    investedBalance: 0,
    total: 1000,
    receivedDate: null,
    bankDescription: null,
    source: "LOCKED",
    ...overrides,
  };
}

function afterLockEntry(
  overrides: Partial<FirmCreditorAfterLockEntry> = {}
): FirmCreditorAfterLockEntry {
  return {
    trustAccountId: "acc-a",
    periodEnd: "2026-03-31",
    transactionId: "tx-late",
    transactionDate: "2026-03-20",
    postedAt: "2026-04-03T09:00:00Z",
    typeLabel: "Deposit",
    clientName: "Late Client",
    reference: "DEP-LATE",
    cashbookEffect: 250,
    ...overrides,
  };
}

function firmList(overrides: Partial<FirmCreditorList> = {}): FirmCreditorList {
  return {
    periodEnd: "2026-03-31",
    fullyLocked: false,
    accounts: [
      account(A, {
        source: "LOCKED",
        note: "Locked 2 April 2026 by Alice Ndlovu",
        monthlyListId: "list-a",
        lockedOn: "2026-04-02",
        moneySide: 1000,
        bankKnown: true,
        creditorTotal: 1000,
      }),
      account(B, { moneySide: 300, creditorTotal: 350 }),
      account(I, { moneySide: 500 }),
      account(X),
    ],
    comparison: {
      creditorTotal: 1850,
      bankTotal: 1300,
      investmentAccountTotal: 500,
      difference: 50,
      trustCashNote: TRUST_CASH,
    },
    rows: {
      content: [
        row(),
        row({
          name: "Sipho Dlamini",
          clientId: "client-2",
          trustAccountId: null,
          accountCount: 2,
          generalBalance: 300,
          investedBalance: 500,
          total: 800,
          source: "LIVE",
        }),
        row({
          kind: "FUND",
          name: "Legal Practitioners' Fidelity Fund — interest and charges",
          clientId: null,
          trustAccountId: "acc-b",
          generalBalance: 0,
          total: 50,
          source: "LIVE",
        }),
      ],
      page: { size: 50, number: 0, totalElements: 3, totalPages: 1 },
    },
    afterLock: [],
    interAccountNote: null,
    storedList: null,
    notStoredReason: null,
    ...overrides,
  };
}

// RG-d: the server's sentences since the attorney-pack wording (RG-1 §1 and §4; RG-e D-2)
const TRUST_CASH =
  "Trust cash, estate money and other trust assets held outside the trust accounts are not recorded in Kazi. Add them to this comparison yourself.";
const NOT_TIED =
  "No locked firm-wide list for this month. The accounts' locked lists do not add up to the trust money held. Investigate now: a shortfall must be reported to the Legal Practice Council (rule 54.14.10).";
// RG-b: the stored list's sentence beside the position with the late entries counted
const TIMING =
  "An entry dated in or before this month was recorded after an account's list was locked. The difference shown comes from that timing, not from a shortfall. See 'Entered after a list was locked'.";
// RG-d (from #1950 review A): with the late entries counted, more money than trust creditors
const SURPLUS =
  "An entry dated in or before this month was recorded after an account's list was locked. With those entries counted, the trust money held is more than the trust creditors: the figures do not add up, but this is not a shortfall. Find the cause of the difference. See 'Entered after a list was locked'.";
const SHORTFALL =
  "An entry dated in or before this month was recorded after an account's list was locked. With those entries counted, the trust money held is less than the trust creditors: this may be a shortfall. Investigate now: a shortfall must be reported to the Legal Practice Council (rule 54.14.10). See 'Entered after a list was locked'.";

/** A late entry as stored with the list (RG-b): the after-lock entry plus its ledger effect. */
function lateEntry(overrides: Partial<FirmMonthlyListLateEntry> = {}): FirmMonthlyListLateEntry {
  return {
    ...afterLockEntry({ cashbookEffect: -100, clientName: null, typeLabel: "Section 86(3)" }),
    ledger: "INTER_ACCOUNT",
    ledgerEffect: -100,
    ...overrides,
  };
}

/** A frozen account of the stored list, as frozen (its name and last four only). */
function frozenAccount(
  a: TrustAccount,
  overrides: Partial<FirmMonthlyListAccount> = {}
): FirmMonthlyListAccount {
  return {
    trustAccountId: a.id,
    accountName: a.accountName,
    accountNumberLast4: a.accountNumberLast4 ?? null,
    accountType: a.accountType,
    investmentBasis: a.investmentBasis,
    monthlyListId: `list-${a.id}`,
    lockedOn: "2026-04-02",
    moneySide: 1000,
    creditorTotal: 1000,
    ...overrides,
  };
}

const STORED_REF: FirmMonthlyListSummary = {
  id: "firm-list-1",
  periodEnd: "2026-03-31",
  accountCount: 2,
  creditorTotal: 1500,
  lockedBy: "member-1",
  lockedByName: "Alice Ndlovu",
  lockedAt: "2026-04-05T08:00:00Z",
  lockedOn: "2026-04-05",
};

function storedList(overrides: Partial<FirmMonthlyList> = {}): FirmMonthlyList {
  return {
    id: "firm-list-1",
    periodEnd: "2026-03-31",
    accounts: [
      frozenAccount(A, { accountName: "Main Trust (as frozen)" }),
      frozenAccount(I, { lockedOn: "2026-04-05", moneySide: 500, creditorTotal: 500 }),
    ],
    comparison: {
      creditorTotal: 1500,
      bankTotal: 1000,
      investmentAccountTotal: 500,
      difference: 0,
      trustCashNote: TRUST_CASH,
    },
    rows: {
      content: [
        row({ name: "Frozen Client", clientId: "client-frozen", total: 1500 }),
        row({
          kind: "FUND",
          name: "Legal Practitioners' Fidelity Fund — interest and charges",
          clientId: null,
          trustAccountId: "acc-i",
          generalBalance: 0,
          total: 0,
        }),
      ],
      page: { size: 50, number: 0, totalElements: 2, totalPages: 1 },
    },
    lockedBy: "member-1",
    lockedByName: "Alice Ndlovu",
    lockedAt: "2026-04-05T08:00:00Z",
    lockedOn: "2026-04-05",
    lateEntries: [],
    withLateEntries: null,
    ...overrides,
  };
}

/** Text with every kind of space as one plain space (formatCurrency groups with a narrow NBSP). */
const plain = (text: string | null | undefined) => (text ?? "").replace(/\s+/g, " ");

async function renderPage(search: Record<string, string | string[]> = {}) {
  return render(
    await FirmCreditorListPage({
      params: Promise.resolve({ slug: "acme" }),
      searchParams: Promise.resolve(search),
    })
  );
}

describe("Trust creditors, all accounts page (683A)", () => {
  beforeEach(() => {
    mockSettings.mockResolvedValue({
      enabledModules: ["trust_accounting"],
      defaultCurrency: "ZAR",
    });
    mockFetch.mockResolvedValue({ state: "ok", data: firmList() });
    mockFetchStored.mockResolvedValue({ state: "ok", data: storedList() });
  });

  afterEach(() => {
    cleanup();
    vi.clearAllMocks();
    today.value = "2026-05-15";
    for (const props of Object.values(clientProps)) props.length = 0;
  });

  it("is firm-wide under its title: the server's default month end, no account in view", async () => {
    await renderPage();

    expect(screen.getByRole("heading", { level: 1 })).toHaveTextContent(
      /^Trust creditors, all accounts$/
    );
    expect(mockFetch.mock.calls).toEqual([[{ periodEnd: null, page: 0, size: 50 }]]);
    expect(
      screen.getByText(`As at ${formatLocalDate("2026-03-31")} · Rule 54.15`)
    ).toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-chip")).not.toBeInTheDocument();
    expect(screen.queryByTestId("trust-account-switcher")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Reconciliation" })).toHaveAttribute(
      "href",
      RECONCILIATION
    );
    // the picker shows the list's month, up to the last month end's
    expect(clientProps.picker[0]).toEqual({ value: "2026-03", max: "2026-04" });
  });

  it("on a month end, that month can be chosen and read (it is today, not the future)", async () => {
    today.value = "2026-05-31";
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ periodEnd: "2026-05-31" }) });
    await renderPage({ periodEnd: "2026-05-31" });

    expect(mockFetch.mock.calls).toEqual([[{ periodEnd: "2026-05-31", page: 0, size: 50 }]]);
    expect(clientProps.picker[0]).toEqual({ value: "2026-05", max: "2026-05" });
  });

  it("choosing a month opens the list as at its last day, from the first page", async () => {
    await renderPage({ periodEnd: "2026-03-31" });
    fireEvent.change(screen.getByLabelText("Month end"), { target: { value: "2026-02" } });
    expect(nav.replace.mock.calls).toEqual([[`${PAGE}?periodEnd=2026-02-28`]]);
  });

  it("the strip names every account, its lock or the API's sentence, and links to its reconciliation", async () => {
    await renderPage();
    const strip = screen.getByTestId("firm-creditor-status-strip");

    for (const [a, label] of [
      [A, "Main Trust · ••••7890"],
      [B, "Second Trust · ••••2222"],
      [I, "Fixed Deposit · ••••4444"],
      [X, "Old Trust · ••••5555"],
    ] as const) {
      const item = within(screen.getByTestId(`firm-creditor-account-${a.id}`));
      expect(item.getByRole("link", { name: label })).toHaveAttribute(
        "href",
        `${RECONCILIATION}?account=${a.id}`
      );
    }
    const locked = within(screen.getByTestId("firm-creditor-account-acc-a"));
    expect(
      locked.getByText(`Reconciled and locked ${formatLocalDate("2026-04-02")}`)
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("firm-creditor-account-acc-b")).getByText(LIVE_NOTE)
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("firm-creditor-account-acc-x")).getByText("Closed")
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("firm-creditor-account-acc-i")).getByText(
        "Section 86(4) investment"
      )
    ).toBeInTheDocument();
    expect(within(strip).getAllByRole("listitem")).toHaveLength(4);
  });

  it("no account in scope for the month: the strip says so", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ accounts: [] }) });
    await renderPage();
    expect(screen.getByTestId("firm-creditor-status-strip-empty")).toHaveTextContent(
      /^No trust account was open in this month\.$/
    );
    expect(screen.queryByTestId("firm-creditor-status-strip")).not.toBeInTheDocument();
  });

  it("the comparison in X3's words, then the trust cash note", async () => {
    await renderPage();
    const comparison = within(screen.getByTestId("firm-creditor-comparison"));
    for (const [label, amount] of [
      ["Trust creditors", 1850],
      ["Trust banking accounts", 1300],
      ["Investment accounts", 500],
      ["Difference", 50],
    ] as const) {
      const term = comparison.getByText(label);
      expect(plain(term.nextElementSibling?.textContent)).toBe(
        plain(formatCurrency(amount, "ZAR"))
      );
    }
    expect(comparison.getByText(TRUST_CASH)).toBeInTheDocument();
    expect(screen.queryByTestId("firm-creditor-inter-account-note")).not.toBeInTheDocument();
  });

  it("the section 86(3) note, when the API sends it", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({ interAccountNote: S86_3_NOTE }),
    });
    await renderPage();
    expect(screen.getByTestId("firm-creditor-inter-account-note")).toHaveTextContent(S86_3_NOTE);
  });

  it("the rows: the kind, the account label, a client on several accounts by their number", async () => {
    await renderPage();
    const table = within(screen.getByTestId("firm-creditor-rows"));
    for (const heading of [
      "Trust creditor",
      "Kind",
      "Account",
      "General balance",
      "Invested (section 86(4))",
      "Total held in trust",
    ]) {
      expect(table.getByRole("columnheader", { name: heading })).toBeInTheDocument();
    }
    const one = within(screen.getByTestId("firm-creditor-row-client-1"));
    expect(one.getByText("Thandi Mokoena")).toBeInTheDocument();
    expect(one.getByText("Main Trust · ••••7890")).toBeInTheDocument();
    const several = within(screen.getByTestId("firm-creditor-row-client-2"));
    expect(several.getByText("2 accounts")).toBeInTheDocument();
    expect(plain(screen.getByTestId("firm-creditor-row-client-2").textContent)).toContain(
      plain(formatCurrency(800, "ZAR"))
    );
    expect(table.getByText("Legal Practitioners' Fidelity Fund")).toBeInTheDocument();
    expect(table.getByText("Second Trust · ••••2222")).toBeInTheDocument();
  });

  it("no rows: the empty text", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({
        rows: { content: [], page: { size: 50, number: 0, totalElements: 0, totalPages: 0 } },
      }),
    });
    await renderPage({ page: "4" });
    expect(screen.getByText("No trust creditors for this month.")).toBeInTheDocument();
  });

  it("paged on the server; the pager keeps the month end", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({
        rows: {
          content: [row()],
          page: { size: 50, number: 1, totalElements: 120, totalPages: 3 },
        },
      }),
    });
    await renderPage({ periodEnd: "2026-03-31", page: "1" });

    expect(mockFetch.mock.calls).toEqual([[{ periodEnd: "2026-03-31", page: 1, size: 50 }]]);
    const hrefs = screen.getAllByRole("link").map((a) => a.getAttribute("href"));
    expect(hrefs).toContain(`${PAGE}?periodEnd=2026-03-31&page=2`);
    expect(hrefs).toContain(`${PAGE}?periodEnd=2026-03-31&page=0`);
  });

  it("no month end in the URL: the pager carries the month end the server chose", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({
        rows: {
          content: [row()],
          page: { size: 50, number: 1, totalElements: 120, totalPages: 3 },
        },
      }),
    });
    await renderPage({ page: "1" });

    expect(mockFetch.mock.calls).toEqual([[{ periodEnd: null, page: 1, size: 50 }]]);
    const hrefs = screen.getAllByRole("link").map((a) => a.getAttribute("href"));
    expect(hrefs).toContain(`${PAGE}?periodEnd=2026-03-31&page=2`);
    expect(hrefs).toContain(`${PAGE}?periodEnd=2026-03-31&page=0`);
  });

  it("past the end: the last page, the month end kept", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({
        rows: { content: [], page: { size: 50, number: 5, totalElements: 60, totalPages: 2 } },
      }),
    });
    await expect(renderPage({ periodEnd: "2026-03-31", page: "5" })).rejects.toThrow(
      `NEXT_REDIRECT ${PAGE}?periodEnd=2026-03-31&page=1`
    );
  });

  it.each([["2026-03-15"], ["2026-05-31"], ["2027-01-31"], ["nonsense"], [["2026-02-30", "x"]]])(
    "?periodEnd=%s is not a past month end: the server's default is read",
    async (periodEnd) => {
      await renderPage({ periodEnd });
      expect(mockFetch.mock.calls).toEqual([[{ periodEnd: null, page: 0, size: 50 }]]);
    }
  );

  it("the entries after a lock, with their account, only when there are some", async () => {
    await renderPage();
    expect(screen.queryByTestId("firm-creditor-after-lock-card")).not.toBeInTheDocument();
    cleanup();

    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ afterLock: [afterLockEntry()] }) });
    await renderPage();
    const card = within(screen.getByTestId("firm-creditor-after-lock-card"));
    expect(card.getAllByText("Entered after a list was locked").length).toBeGreaterThan(0);
    const entry = within(screen.getByTestId("firm-after-lock-entry-tx-late"));
    expect(entry.getByText("Main Trust · ••••7890")).toBeInTheDocument();
    expect(entry.getByText("Deposit")).toBeInTheDocument();
    expect(entry.getByText("Late Client")).toBeInTheDocument();
    expect(plain(screen.getByTestId("firm-after-lock-entry-tx-late").textContent)).toContain(
      plain(formatCurrency(250, "ZAR"))
    );
  });

  it("a read the server does not allow: not found", async () => {
    mockFetch.mockResolvedValue({ state: "absent" });
    await expect(renderPage()).rejects.toThrow("NEXT_NOT_FOUND");
  });

  it("settings that cannot be read: not found, nothing read", async () => {
    mockSettings.mockRejectedValue(new Error("boom"));
    await expect(renderPage()).rejects.toThrow("NEXT_NOT_FOUND");
    expect(mockFetch).not.toHaveBeenCalled();
  });

  it("a read that fails: says so", async () => {
    mockFetch.mockResolvedValue({ state: "error" });
    await renderPage();
    expect(
      screen.getByText("Unable to load the trust creditors. Please try again later.")
    ).toBeInTheDocument();
    expect(screen.queryByTestId("firm-creditor-status-strip")).not.toBeInTheDocument();
  });

  it("hands the client components plain data and no full account number (HB-10)", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ afterLock: [afterLockEntry()] }) });
    const { container } = await renderPage();
    for (const props of [clientProps.rows[0], clientProps.afterLock[0], clientProps.picker[0]]) {
      expect(unserializableProps(props, new Set(["empty"]))).toEqual([]);
      const payload = JSON.stringify({ ...props, empty: undefined });
      expect(payload).not.toContain('accountNumber"');
      for (const { accountNumber } of [A, B, I, X]) expect(payload).not.toContain(accountNumber);
    }
    for (const { accountNumber } of [A, B, I, X]) {
      expect(container.innerHTML).not.toContain(accountNumber);
    }
  });
  // --- 683B: the stored firm-wide list (§20.3.9.3, P-1 (a)) ---

  it("no stored list and no reason: 683A's page, the stored list not read", async () => {
    await renderPage();
    expect(screen.queryByTestId("firm-list-stored")).not.toBeInTheDocument();
    expect(screen.queryByTestId("firm-list-not-stored")).not.toBeInTheDocument();
    expect(screen.queryByText("Not in the locked list")).not.toBeInTheDocument();
    expect(mockFetchStored).not.toHaveBeenCalled();
  });

  // RG-b: a late entry no longer stops the list being stored; only totals that do not tie do
  it.each([[NOT_TIED]])(
    "every account locked, nothing stored: the API's sentence, as sent (%s)",
    async (reason) => {
      mockFetch.mockResolvedValue({
        state: "ok",
        data: firmList({ fullyLocked: true, notStoredReason: reason }),
      });
      await renderPage();
      expect(screen.getByTestId("firm-list-not-stored")).toHaveTextContent(
        new RegExp(`^${reason.replace(/[.()]/g, "\\$&")}$`)
      );
      expect(screen.queryByTestId("firm-list-stored")).not.toBeInTheDocument();
      // the live view as today
      expect(screen.getByTestId("firm-creditor-row-client-1")).toBeInTheDocument();
      expect(mockFetchStored).not.toHaveBeenCalled();
    }
  );

  it("a stored list: Locked {date}, the frozen accounts, later ones not in the locked list", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ storedList: STORED_REF }) });
    await renderPage();

    expect(mockFetchStored.mock.calls).toEqual([["firm-list-1", { page: 0, size: 50 }]]);
    expect(screen.getByTestId("firm-list-stored")).toHaveTextContent(
      new RegExp(`^Locked ${formatLocalDate("2026-04-05")}$`)
    );
    expect(screen.queryByTestId("firm-list-not-stored")).not.toBeInTheDocument();

    const strip = within(screen.getByTestId("firm-creditor-status-strip"));
    expect(strip.getAllByRole("listitem").map((li) => li.getAttribute("data-testid"))).toEqual([
      "firm-creditor-account-acc-a",
      "firm-creditor-account-acc-i",
      "firm-creditor-account-acc-b",
      "firm-creditor-account-acc-x",
    ]);
    const a = within(screen.getByTestId("firm-creditor-account-acc-a"));
    expect(a.getByRole("link", { name: "Main Trust (as frozen) · ••••7890" })).toHaveAttribute(
      "href",
      `${RECONCILIATION}?account=acc-a`
    );
    expect(
      a.getByText(`Reconciled and locked ${formatLocalDate("2026-04-02")}`)
    ).toBeInTheDocument();
    expect(
      within(screen.getByTestId("firm-creditor-account-acc-i")).getByText(
        `Reconciled and locked ${formatLocalDate("2026-04-05")}`
      )
    ).toBeInTheDocument();
    for (const id of ["acc-b", "acc-x"]) {
      expect(
        within(screen.getByTestId(`firm-creditor-account-${id}`)).getByText(
          "Not in the locked list"
        )
      ).toBeInTheDocument();
    }
    expect(screen.queryByText(LIVE_NOTE)).not.toBeInTheDocument();
  });

  it("a stored list: the frozen comparison and rows, the entries after a lock live beside it", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({ storedList: STORED_REF, afterLock: [afterLockEntry()] }),
    });
    await renderPage();

    const comparison = within(screen.getByTestId("firm-creditor-comparison"));
    for (const [label, amount] of [
      ["Trust creditors", 1500],
      ["Trust banking accounts", 1000],
      ["Investment accounts", 500],
      ["Difference", 0],
    ] as const) {
      expect(plain(comparison.getByText(label).nextElementSibling?.textContent)).toBe(
        plain(formatCurrency(amount, "ZAR"))
      );
    }
    expect(screen.getByTestId("firm-creditor-row-client-frozen")).toBeInTheDocument();
    expect(screen.queryByTestId("firm-creditor-row-client-1")).not.toBeInTheDocument();
    // the frozen name labels the frozen account's rows
    expect(
      within(screen.getByTestId("firm-creditor-row-client-frozen")).getByText(
        "Main Trust (as frozen) · ••••7890"
      )
    ).toBeInTheDocument();
    const entry = within(screen.getByTestId("firm-after-lock-entry-tx-late"));
    expect(entry.getByText("Late Client")).toBeInTheDocument();
    // no late entry stored with the list: no position with them, no sentence, no marker column
    expect(screen.queryByTestId("firm-list-late-position")).not.toBeInTheDocument();
    expect(screen.queryByTestId("firm-list-late-note")).not.toBeInTheDocument();
    expect(screen.queryByText("Stored with the list")).not.toBeInTheDocument();
  });

  // --- RG-b: the stored list with the entries recorded between the accounts' locks ---

  const WITH_LATE = {
    creditorTotal: 1500,
    bankTotal: 900,
    investmentAccountTotal: 600,
    difference: 0,
    trustCashNote: TRUST_CASH,
  };
  const STORED_WITH_LATE = storedList({
    comparison: {
      creditorTotal: 1500,
      bankTotal: 1000,
      investmentAccountTotal: 600,
      difference: -100,
      trustCashNote: TRUST_CASH,
    },
    lateEntries: [lateEntry()],
    withLateEntries: { comparison: WITH_LATE, possibleShortfall: false, note: TIMING },
  });

  it("a stored list with late entries: the locked figures, the position with them counted, the timing sentence", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({
        fullyLocked: true,
        storedList: STORED_REF,
        // the live schedule: the stored late entry, and one recorded after the list was stored
        afterLock: [
          afterLockEntry({ cashbookEffect: -100, clientName: null, typeLabel: "Section 86(3)" }),
          afterLockEntry({ transactionId: "tx-after", clientName: "After Client" }),
        ],
      }),
    });
    mockFetchStored.mockResolvedValue({ state: "ok", data: STORED_WITH_LATE });
    await renderPage();

    // the locked figures, as frozen
    const locked = within(screen.getByTestId("firm-creditor-comparison"));
    expect(plain(locked.getByText("Difference").nextElementSibling?.textContent)).toBe(
      plain(formatCurrency(-100, "ZAR"))
    );
    // the position with the late entries counted, beside them
    const position = within(screen.getByTestId("firm-list-late-position"));
    expect(position.getByText("With the late entries counted")).toBeInTheDocument();
    for (const [label, amount] of [
      ["Trust creditors", 1500],
      ["Trust banking accounts", 900],
      ["Investment accounts", 600],
      ["Difference", 0],
    ] as const) {
      expect(plain(position.getByText(label).nextElementSibling?.textContent)).toBe(
        plain(formatCurrency(amount, "ZAR"))
      );
    }
    const note = screen.getByTestId("firm-list-late-note");
    expect(note).toHaveTextContent(TIMING);
    expect(note).not.toHaveAttribute("role", "alert");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();

    // one schedule: the stored entry marked, the later one not; nothing listed twice
    const card = within(screen.getByTestId("firm-creditor-after-lock-card"));
    expect(card.getAllByText("Entered after a list was locked").length).toBeGreaterThan(0);
    expect(card.getByText("Stored with the list")).toBeInTheDocument();
    expect(screen.getAllByTestId("firm-after-lock-entry-tx-late")).toHaveLength(1);
    expect(
      within(screen.getByTestId("firm-after-lock-entry-tx-late")).getByText("Yes")
    ).toBeInTheDocument();
    const after = within(screen.getByTestId("firm-after-lock-entry-tx-after"));
    expect(after.getByText("After Client")).toBeInTheDocument();
    expect(after.queryByText("Yes")).not.toBeInTheDocument();
  });

  it("a stored list whose position with the late entries is a deficit: a plain shortfall warning", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({ fullyLocked: true, storedList: STORED_REF, afterLock: [] }),
    });
    mockFetchStored.mockResolvedValue({
      state: "ok",
      data: {
        ...STORED_WITH_LATE,
        withLateEntries: {
          comparison: { ...WITH_LATE, difference: 50 },
          possibleShortfall: true,
          note: SHORTFALL,
        },
      },
    });
    await renderPage();

    expect(screen.getByRole("alert")).toHaveTextContent(SHORTFALL);
    expect(screen.getByTestId("firm-list-late-note")).toHaveTextContent(SHORTFALL);
    expect(screen.queryByText(TIMING)).not.toBeInTheDocument();
    // the stored late entry is listed even when the live schedule is empty
    expect(screen.getByTestId("firm-after-lock-entry-tx-late")).toBeInTheDocument();
  });

  it("a stored list whose position with the late entries is a surplus: the server's sentence, not a warning", async () => {
    mockFetch.mockResolvedValue({
      state: "ok",
      data: firmList({ fullyLocked: true, storedList: STORED_REF, afterLock: [] }),
    });
    mockFetchStored.mockResolvedValue({
      state: "ok",
      data: {
        ...STORED_WITH_LATE,
        withLateEntries: {
          comparison: { ...WITH_LATE, difference: -30 },
          possibleShortfall: false,
          note: SURPLUS,
        },
      },
    });
    await renderPage();

    expect(screen.getByTestId("firm-list-late-note")).toHaveTextContent(SURPLUS);
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(screen.queryByText(TIMING)).not.toBeInTheDocument();
  });

  it("a stored list: paged on the server from its frozen rows; past the end, the last page", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ storedList: STORED_REF }) });
    mockFetchStored.mockResolvedValue({
      state: "ok",
      data: storedList({
        rows: { content: [], page: { size: 50, number: 5, totalElements: 60, totalPages: 2 } },
      }),
    });
    await expect(renderPage({ periodEnd: "2026-03-31", page: "5" })).rejects.toThrow(
      `NEXT_REDIRECT ${PAGE}?periodEnd=2026-03-31&page=1`
    );
    expect(mockFetchStored.mock.calls).toEqual([["firm-list-1", { page: 5, size: 50 }]]);
  });

  it("a stored list the server does not allow: not found; one that fails: says so", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ storedList: STORED_REF }) });
    mockFetchStored.mockResolvedValue({ state: "absent" });
    await expect(renderPage()).rejects.toThrow("NEXT_NOT_FOUND");

    mockFetchStored.mockResolvedValue({ state: "error" });
    await renderPage();
    expect(
      screen.getByText("Unable to load the trust creditors. Please try again later.")
    ).toBeInTheDocument();
    expect(screen.queryByTestId("firm-creditor-status-strip")).not.toBeInTheDocument();
  });

  it("a stored list: plain data to the client and no full account number (HB-10)", async () => {
    mockFetch.mockResolvedValue({ state: "ok", data: firmList({ storedList: STORED_REF }) });
    const { container } = await renderPage();
    const props = clientProps.rows[0];
    expect(unserializableProps(props, new Set(["empty"]))).toEqual([]);
    const payload = JSON.stringify({ ...props, empty: undefined });
    expect(payload).not.toContain('accountNumber"');
    for (const { accountNumber } of [A, B, I, X]) {
      expect(payload).not.toContain(accountNumber);
      expect(container.innerHTML).not.toContain(accountNumber);
    }
  });
});
