import { Fragment } from "react";
import { notFound } from "next/navigation";
import Link from "next/link";
import { AlertCircle, Receipt } from "lucide-react";
import { getOrgSettings } from "@/lib/api/settings";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { api } from "@/lib/api";
import { listClients } from "@/lib/api/clients";
import { getCurrentUserEmail } from "@/lib/auth";
import { Card, CardHeader, CardTitle, CardDescription, CardContent } from "@b2mash/ui/card";
import {
  fetchFirmPendingApprovals,
  fetchPendingApprovals,
  fetchTrustAccounts,
  fetchTrustTransactionTypes,
} from "@/app/(app)/org/[slug]/trust-accounting/actions";
import {
  fetchTransactions,
  type TransactionPage,
} from "@/app/(app)/org/[slug]/trust-accounting/transactions/actions";
import { EmptyState } from "@/components/empty-state";
import { AccountNotice } from "@/components/trust/AccountNotice";
import { NoBankingAccountEmptyState } from "@/components/trust/NoBankingAccountEmptyState";
import { TransactionActions } from "@/components/trust/transaction-actions";
import { TransactionFilters } from "@/components/trust/transaction-filters";
import { TransactionsDataTable } from "@/components/trust/transactions-data-table";
import { TrustPageHeader } from "@/components/trust/TrustPageHeader";
import { cn } from "@/lib/utils";
import { searchParamsToQuery } from "@/lib/search-params-query";
import { resolveTrustAccount, type AccountSearchParams } from "@/lib/trust/resolve-trust-account";
import { DEFAULT_PARAMS_TO_DROP, trustHref } from "@/lib/trust/trust-href";
import {
  offeredTransactionTypes,
  type OrgMember,
  type TrustAccount,
  type TrustTransactionStatus,
  type TrustTransactionTypeInfo,
} from "@/lib/types";

// ── Helpers ───────────────────────────────────────────────────────

const PILL_CLASS = "rounded-full px-3 py-1 text-sm transition-colors";
const PILL_ACTIVE = "bg-slate-900 text-white dark:bg-slate-100 dark:text-slate-900";
const PILL_IDLE =
  "bg-slate-100 text-slate-700 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-300 dark:hover:bg-slate-700";

const STATUS_OPTIONS: TrustTransactionStatus[] = [
  "RECORDED",
  "AWAITING_APPROVAL",
  "APPROVED",
  "REJECTED",
  "REVERSED",
];

/**
 * How many transactions await approval on accounts other than this one (680A, FD-9); whatever else
 * is filtered. Null when either read failed. Two snapshots, so never below zero.
 */
async function countPendingElsewhere(accountId: string): Promise<number | null> {
  const [firm, own] = await Promise.all([
    fetchFirmPendingApprovals({ size: 1 }),
    fetchPendingApprovals(accountId).catch(() => null),
  ]);
  if (firm.state !== "ok" || own === null) return null;
  return Math.max(0, firm.data.page.totalElements - own.length);
}

/** A switch also drops `highlight`: it names a transaction of the account left behind. */
const PARAMS_TO_DROP = [...DEFAULT_PARAMS_TO_DROP, "highlight"];

// ── Page ──────────────────────────────────────────────────────────

export default async function TransactionsPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<
    AccountSearchParams & {
      status?: string;
      type?: string;
      dateFrom?: string;
      dateTo?: string;
      customerId?: string;
      projectId?: string;
      page?: string;
    }
  >;
}) {
  const { slug } = await params;
  const search = await searchParams;

  // Module gating
  let settings;
  try {
    settings = await getOrgSettings();
  } catch {
    notFound();
  }

  const enabledModules = settings.enabledModules ?? [];
  if (!enabledModules.includes("trust_accounting")) {
    notFound();
  }

  // Capability check
  const capData = await fetchMyCapabilities();
  const hasViewTrust =
    capData.isAdmin || capData.isOwner || capData.capabilities.includes("VIEW_TRUST");
  if (!hasViewTrust) {
    notFound();
  }

  const hasManageTrust =
    capData.isAdmin || capData.isOwner || capData.capabilities.includes("MANAGE_TRUST");
  const hasApproveTrust =
    capData.isAdmin || capData.isOwner || capData.capabilities.includes("APPROVE_TRUST_PAYMENT");

  // The type registry (646E): filter pills and reversal rules. Static, so it is fetched
  // concurrently with the account and transaction fetches below. Non-fatal — without it the rows
  // still render (labels and direction arrive on each row), only the pills and Reverse go.
  const typesPromise: Promise<TrustTransactionTypeInfo[]> = (async () => {
    try {
      return await fetchTrustTransactionTypes();
    } catch {
      return [];
    }
  })();

  // The account in view (679B): a trust banking account, never an investment account (648A) —
  // placements are requested and approved on the account the money leaves
  let accounts: TrustAccount[] = [];
  let accountFetchError = false;
  try {
    accounts = await fetchTrustAccounts({ includeClosed: true });
  } catch {
    accountFetchError = true;
  }
  const resolved = resolveTrustAccount(accounts, search, { kind: "banking" });
  const { account, readOnly } = resolved;
  // 650D: the account's latest locked list period end — the posting dialogs warn on or before it
  const lockedThrough = accounts.find((a) => a.id === account?.id)?.lockedThrough ?? null;
  // Nothing is posted, approved or reversed on a closed account, or without one in view
  const canManage = hasManageTrust && account !== null && !readOnly;
  const canApprove = hasApproveTrust && account !== null && !readOnly;

  // Fetch transactions
  let transactionPage: TransactionPage | null = null;
  let pendingElsewhere: number | null = null;

  if (account) {
    [transactionPage, pendingElsewhere] = await Promise.all([
      fetchTransactions(account.id, {
        dateFrom: search.dateFrom,
        dateTo: search.dateTo,
        type: search.type,
        status: search.status,
        customerId: search.customerId,
        projectId: search.projectId,
        page: search.page ? parseInt(search.page, 10) : 0,
        size: 20,
      }).catch(() => null),
      search.status === "AWAITING_APPROVAL" ? countPendingElsewhere(account.id) : null,
    ]);
  }
  const fetchError = account !== null && transactionPage === null;

  const types = await typesPromise;

  // Fetch the customer roster for the picker dialogs (Deposit/Payment/
  // Refund). Trimmed to {id, name, email} so the prop crosses the
  // server→client boundary cheaply.
  let pickerCustomers: Array<{ id: string; name: string; email: string }> = [];
  if (canManage) {
    try {
      const customers = await listClients({ status: "ACTIVE" });
      pickerCustomers = customers.map((c) => ({
        id: c.id,
        name: c.name,
        email: c.email ?? "",
      }));
    } catch {
      // Non-fatal — pickers will render with an empty list and the dialog
      // surface its own "No clients found." empty state.
      pickerCustomers = [];
    }
  }

  // LZKC-016: resolve the viewer's member id so the Approve button can be
  // disabled for the member who already gave the first dual-mode approval.
  // Non-fatal — without it the backend still rejects duplicate approvers.
  let currentMemberId = "";
  if (canApprove) {
    try {
      const [email, orgMembers] = await Promise.all([
        getCurrentUserEmail(),
        api.get<OrgMember[]>("/api/members"),
      ]);
      if (email) {
        const match = orgMembers.find((m) => m.email?.toLowerCase() === email.toLowerCase());
        if (match) currentMemberId = match.id;
      }
    } catch {
      // Non-fatal — approval progress still renders; server enforces approver rules.
    }
  }

  const currency = settings.defaultCurrency ?? "ZAR";
  const basePath = `/org/${slug}/trust-accounting/transactions`;
  // Every string param, in the URL's order, the account in view and the closed toggle as resolved
  // (the URL may repeat them): the pager keeps them all and sets `page` (DA-8).
  const query = {
    ...searchParamsToQuery(search),
    account: account?.id ?? "",
    ...(resolved.showClosed && { closed: "1" }),
  };

  // Build filter URL helper (filter links drop `page`)
  function filterUrl(overrides: Record<string, string | undefined>): string {
    const newParams = new URLSearchParams();
    const merged = { ...query, ...overrides };
    for (const [key, value] of Object.entries(merged)) {
      if (value && key !== "page") newParams.set(key, value);
    }
    const qs = newParams.toString();
    return `${basePath}${qs ? `?${qs}` : ""}`;
  }

  // Status pills, type pills and the date / client / matter filters: the table's toolbar, or on
  // their own above the error when the read failed (a bad filter must stay fixable).
  const filters = (
    <div className="w-full space-y-3">
      <div className="flex flex-wrap items-center gap-3" data-testid="status-filters">
        <span className="text-muted-foreground text-sm font-medium">Status:</span>
        <Link
          href={filterUrl({ status: undefined })}
          className={cn(PILL_CLASS, !search.status ? PILL_ACTIVE : PILL_IDLE)}
        >
          All
        </Link>
        {STATUS_OPTIONS.map((status) => (
          <Link
            key={status}
            href={filterUrl({ status })}
            className={cn(PILL_CLASS, search.status === status ? PILL_ACTIVE : PILL_IDLE)}
          >
            {status === "AWAITING_APPROVAL"
              ? "Awaiting Approval"
              : status.charAt(0) + status.slice(1).toLowerCase()}
          </Link>
        ))}
      </div>

      <div className="flex flex-wrap items-center gap-3" data-testid="type-filters">
        <span className="text-muted-foreground text-sm font-medium">Type:</span>
        <Link
          href={filterUrl({ type: undefined })}
          className={cn(PILL_CLASS, !search.type ? PILL_ACTIVE : PILL_IDLE)}
        >
          All
        </Link>
        {/* 657A: take-on-only types are never offered; `types` stays whole for reversal rules */}
        {offeredTransactionTypes(types).map((t) => (
          <Link
            key={t.code}
            href={filterUrl({ type: t.code })}
            className={cn(PILL_CLASS, search.type === t.code ? PILL_ACTIVE : PILL_IDLE)}
          >
            {t.label}
          </Link>
        ))}
      </div>

      {/* Date Range, Client & Matter Filters */}
      <TransactionFilters slug={slug} search={query} />
    </div>
  );

  return (
    <div className="space-y-8">
      <TrustPageHeader
        resolved={resolved}
        title="Transactions"
        description="Trust account transaction history"
        paramsToDrop={PARAMS_TO_DROP}
        actions={
          account && canManage ? (
            // Keyed: another account in view closes a dialog opened on the one before
            <TransactionActions
              key={account.id}
              account={account}
              slug={slug}
              customers={pickerCustomers}
              lockedThrough={lockedThrough}
            />
          ) : undefined
        }
      />

      <AccountNotice notice={resolved.notice} account={account} />

      {/* Account Fetch Error State */}
      {accountFetchError && (
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Unable to load trust accounts. Please try again later."
              description={null}
            />
          </CardContent>
        </Card>
      )}

      {/* No Account State */}
      {!accountFetchError && resolved.scope === "none" && (
        <NoBankingAccountEmptyState slug={slug} />
      )}

      {/* Keyed: nothing open or typed on one account stays under another */}
      {account && (
        <Fragment key={account.id}>
          {pendingElsewhere !== null && pendingElsewhere > 0 && (
            <p className="text-muted-foreground text-sm" data-testid="other-accounts-approvals">
              {pendingElsewhere} more awaiting approval on other accounts ·{" "}
              <Link
                href={trustHref(slug, "approvals", null)}
                className="text-foreground underline underline-offset-2"
              >
                View all
              </Link>
            </p>
          )}

          {/* Error State: the filters stay usable */}
          {fetchError && (
            <>
              {filters}
              <Card>
                <CardContent>
                  <EmptyState
                    variant="compact"
                    icon={AlertCircle}
                    title="Unable to load transactions. Please try again later."
                    description={null}
                  />
                </CardContent>
              </Card>
            </>
          )}

          {/* Transactions Table */}
          {transactionPage && (
            <Card>
              <CardHeader>
                <CardTitle>Transaction History</CardTitle>
                <CardDescription>
                  {transactionPage.totalElements} transaction
                  {transactionPage.totalElements !== 1 ? "s" : ""} found
                </CardDescription>
              </CardHeader>
              <CardContent>
                <TransactionsDataTable
                  rows={transactionPage.content}
                  currency={currency}
                  pageIndex={transactionPage.pageNumber}
                  pageCount={transactionPage.totalPages}
                  basePath={basePath}
                  query={query}
                  types={types}
                  canApproveTrust={canApprove}
                  canManageTrust={canManage}
                  currentMemberId={currentMemberId}
                  toolbar={{ filters }}
                  empty={
                    <EmptyState
                      variant="inline"
                      icon={Receipt}
                      title="No transactions match the current filters"
                      description={null}
                    />
                  }
                />
              </CardContent>
            </Card>
          )}
        </Fragment>
      )}
    </div>
  );
}
