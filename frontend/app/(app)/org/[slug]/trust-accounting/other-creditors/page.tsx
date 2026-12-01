import { Fragment } from "react";
import Link from "next/link";
import { notFound } from "next/navigation";
import { todayInSA } from "@b2mash/shared/date";
import { ChevronLeft, ChevronRight, Inbox, Landmark } from "lucide-react";
import { getOrgSettings } from "@/lib/api/settings";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { listClients } from "@/lib/api/clients";
import { Button } from "@b2mash/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@b2mash/ui/card";
import { StatCard } from "@b2mash/ui/stat-card";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import {
  fetchCreditorAccounts,
  fetchCreditorLedgerRows,
  fetchInterestMemos,
  fetchLockedMonths,
  fetchUnidentifiedDeposits,
} from "@/app/(app)/org/[slug]/trust-accounting/other-creditors/actions";
import { AccountNotice } from "@/components/trust/AccountNotice";
import { FundLedgerTable } from "@/components/trust/FundLedgerTable";
import { InterestMemoDialog } from "@/components/trust/InterestMemoDialog";
import { InterestMemosTable } from "@/components/trust/InterestMemosTable";
import { NoBankingAccountEmptyState } from "@/components/trust/NoBankingAccountEmptyState";
import { TrustPageHeader } from "@/components/trust/TrustPageHeader";
import { UnidentifiedDepositsTable } from "@/components/trust/UnidentifiedDepositsTable";
import type { TrustPickerCustomer } from "@/components/trust/TrustEntityPickers";
import { formatCurrency } from "@/lib/format";
import {
  isBankingAccount,
  resolveTrustAccount,
  type AccountSearchParams,
} from "@/lib/trust/resolve-trust-account";
import { DEFAULT_PARAMS_TO_DROP, trustHref } from "@/lib/trust/trust-href";
import type {
  CreditorLedgerPage,
  InterestMemo,
  TrustAccount,
  TrustCreditorAccount,
  UnidentifiedDepositPage,
} from "@/lib/types";

const FUND_LEDGER_PAGE_SIZE = 25;
const UNIDENTIFIED_PAGE_SIZE = 25;

/** A switch drops both lists' pages and keeps the memos' year. */
const PARAMS_TO_DROP = [...DEFAULT_PARAMS_TO_DROP, "itemsPage"];

// ── Page ──────────────────────────────────────────────────────────

/**
 * "Other trust creditors" (Phase 92 646B, ADR-376): the trust account's non-client creditor
 * ledgers — the Legal Practitioners' Fidelity Fund's interest and charges, and deposits whose owner
 * is not yet known — with their balances as at today. Under the balances, the Fund ledger's rows
 * with their running balances (647C), paged by `?page=`, and the unidentified deposits as items,
 * oldest first with their age and status (647B), paged by `?itemsPage=`. Each list has its own
 * fetch and error state, so one failing never hides the balances or the other list. With
 * MANAGE_TRUST a held item can be allocated to a client or paid to the Fund (647D; approval on the
 * transactions page), so the page also fetches the active client roster for the picker. From 650B
 * (ADR-384) the page also shows the at-source memo records of a year (`?memoYear=`, default the
 * current year in South Africa): the Rule 54.28 gross interest and charges the bank swept at source,
 * which change no balance; MANAGE_TRUST records and corrects them. A month whose Rule 54.15 list is
 * locked is marked (a memo is not part of the list and may still be saved). 679B: on the account in
 * view, an investment account's too (FD-15); a closed one is read-only.
 */
export default async function OtherTrustCreditorsPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<
    AccountSearchParams & { page?: string; itemsPage?: string; memoYear?: string }
  >;
}) {
  const { slug } = await params;
  const search = await searchParams;
  const pageNumber = Math.max(0, Number.parseInt(search.page ?? "0", 10) || 0);
  const itemsPageNumber = Math.max(0, Number.parseInt(search.itemsPage ?? "0", 10) || 0);
  const currentYear = Number(todayInSA().slice(0, 4));
  const memoYear = Math.min(
    currentYear,
    Math.max(1900, Number.parseInt(search.memoYear ?? "", 10) || currentYear)
  );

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

  // The account in view (679B)
  let accounts: TrustAccount[] = [];
  let accountFetchError = false;
  try {
    accounts = await fetchTrustAccounts({ includeClosed: true });
  } catch {
    accountFetchError = true;
  }
  const resolved = resolveTrustAccount(accounts, search, { kind: "any" });
  const { account, readOnly } = resolved;
  // Nothing is recorded, allocated or paid on a closed account
  const canManage = hasManageTrust && !readOnly;
  // The server refuses an unidentified deposit on an investment account
  const takesUnidentified = account !== null && !readOnly && isBankingAccount(account);

  // Fetch the non-client creditor ledgers
  let creditorAccounts: TrustCreditorAccount[] | null = null;
  let fetchError = false;
  if (account) {
    try {
      creditorAccounts = await fetchCreditorAccounts(account.id);
    } catch {
      fetchError = true;
    }
  }

  // The Fund ledger's rows: a failure here must not hide the balance cards (its own flag).
  const fund = creditorAccounts?.find((a) => a.accountType === "FUND_INTEREST_AND_CHARGES");
  let fundRows: CreditorLedgerPage | null = null;
  let fundRowsError = false;
  if (fund) {
    try {
      fundRows = await fetchCreditorLedgerRows(fund.id, {
        page: pageNumber,
        size: FUND_LEDGER_PAGE_SIZE,
      });
    } catch {
      fundRowsError = true;
    }
  }

  // The unidentified deposits (647B): their own flag, like the Fund ledger's rows.
  let items: UnidentifiedDepositPage | null = null;
  let itemsError = false;
  if (account && creditorAccounts) {
    try {
      items = await fetchUnidentifiedDeposits(account.id, {
        page: itemsPageNumber,
        size: UNIDENTIFIED_PAGE_SIZE,
      });
    } catch {
      itemsError = true;
    }
  }

  // The at-source memos of the year (650B): their own flag, like the other lists.
  let memos: InterestMemo[] | null = null;
  let memosError = false;
  if (account && creditorAccounts) {
    try {
      memos = await fetchInterestMemos(account.id, memoYear);
    } catch {
      memosError = true;
    }
  }

  // The months whose Rule 54.15 list is locked (650A), only for the memo table's marker.
  // Non-fatal: no markers on a failure.
  let lockedMonths: string[] = [];
  if (account && memos) {
    try {
      lockedMonths = await fetchLockedMonths(account.id);
    } catch {
      lockedMonths = [];
    }
  }

  // The client roster for the allocation picker (647D): only for MANAGE_TRUST, trimmed to
  // {id, name, email} for the server → client boundary. Non-fatal: the picker shows its own empty
  // state.
  let pickerCustomers: TrustPickerCustomer[] = [];
  if (canManage && items && items.content.some((item) => item.status === "HELD")) {
    try {
      const customers = await listClients({ status: "ACTIVE" });
      pickerCustomers = customers.map((c) => ({ id: c.id, name: c.name, email: c.email ?? "" }));
    } catch {
      pickerCustomers = [];
    }
  }

  const currency = settings.defaultCurrency ?? "ZAR";
  // Each list pages on its own parameter (`?page=` the Fund ledger, `?itemsPage=` the items,
  // `?memoYear=` the memos) and keeps the others' place and the account in view.
  const closed = resolved.showClosed ? "1" : undefined;
  const listUrl = (page: number, itemsPage: number, year: number) =>
    trustHref(slug, "other-creditors", account?.id ?? null, {
      page: String(page),
      itemsPage: itemsPage > 0 ? String(itemsPage) : undefined,
      memoYear: year !== currentYear ? String(year) : undefined,
      closed,
    });
  const pageUrl = (page: number) => listUrl(page, itemsPageNumber, memoYear);
  const itemsPageUrl = (itemsPage: number) => listUrl(pageNumber, itemsPage, memoYear);
  const memoYearUrl = (year: number) => listUrl(pageNumber, itemsPageNumber, year);
  // The same list state as a plain object for the tables' pagers (`buildPageHref`), in `listUrl`'s
  // form: `page` always, `itemsPage` only past the first page, `memoYear` only when not this year.
  const basePath = `/org/${slug}/trust-accounting/other-creditors`;
  const listQuery: Record<string, string> = {
    account: account?.id ?? "",
    page: String(pageNumber),
  };
  if (itemsPageNumber > 0) listQuery.itemsPage = String(itemsPageNumber);
  if (memoYear !== currentYear) listQuery.memoYear = String(memoYear);
  if (closed) listQuery.closed = closed;

  return (
    <div className="space-y-8" data-testid="other-creditors-page">
      <TrustPageHeader
        resolved={resolved}
        paramsToDrop={PARAMS_TO_DROP}
        title="Other trust creditors"
        description="Trust money held for creditors who are not clients: the Legal Practitioners' Fidelity Fund's interest and charges, and deposits not yet identified"
      />

      <AccountNotice notice={resolved.notice} account={account} />

      {/* No Account State */}
      {!accountFetchError && resolved.scope === "none" && (
        <NoBankingAccountEmptyState slug={slug} />
      )}

      {/* Error State */}
      {(fetchError || accountFetchError) && (
        <Card>
          <CardContent className="py-10 text-center">
            <p className="text-sm text-slate-500 dark:text-slate-400" data-testid="error-state">
              Unable to load other trust creditors. Please try again later.
            </p>
          </CardContent>
        </Card>
      )}

      {/* Keyed: nothing open or typed on one account stays under another */}
      <Fragment key={account?.id}>
        {/* Creditor ledgers */}
        {creditorAccounts && (
          <div className="@container">
            <div
              className="grid grid-cols-1 gap-4 @xl:grid-cols-2"
              data-testid="creditor-account-cards"
            >
              {creditorAccounts.map((ledger) => (
                <StatCard
                  key={ledger.id}
                  label={ledger.name}
                  icon={
                    ledger.accountType === "FUND_INTEREST_AND_CHARGES" ? <Landmark /> : <Inbox />
                  }
                  value={formatCurrency(ledger.balance, currency)}
                  hint={<CreditorHint account={ledger} currency={currency} />}
                  data-testid={`creditor-${ledger.accountType}`}
                />
              ))}
            </div>
          </div>
        )}

        {/* The Fund ledger's rows (647C) */}
        {fund && (
          <Card data-testid="fund-ledger-section">
            <CardHeader>
              <CardTitle>{fund.name}</CardTitle>
              <CardDescription>
                Interest received, transfers to the Fund, bank charges and refunds, newest first,
                with the running balance
              </CardDescription>
            </CardHeader>
            <CardContent>
              {fundRowsError && (
                <p
                  role="alert"
                  className="text-sm text-slate-500 dark:text-slate-400"
                  data-testid="fund-ledger-error"
                >
                  Unable to load the Fund ledger&apos;s entries. Please try again later.
                </p>
              )}
              {fundRows && (
                <FundLedgerTable
                  rows={fundRows.content}
                  currency={currency}
                  pagination={{
                    pageIndex: fundRows.page.number,
                    pageCount: fundRows.page.totalPages,
                  }}
                  basePath={basePath}
                  query={listQuery}
                  empty={
                    // A `?page=` past the last page is not an empty ledger: say so and link back.
                    pageNumber > 0 ? (
                      <p
                        className="py-6 text-center text-sm text-slate-500 dark:text-slate-400"
                        data-testid="fund-ledger-page-out-of-range"
                      >
                        No entries on this page.{" "}
                        <Link
                          href={pageUrl(0)}
                          className="text-foreground font-medium underline underline-offset-4"
                        >
                          Go to the first page
                        </Link>
                      </p>
                    ) : (
                      <p
                        className="py-6 text-center text-sm text-slate-500 dark:text-slate-400"
                        data-testid="fund-ledger-empty"
                      >
                        No entries on the Fund ledger yet.
                        {!readOnly &&
                          " Record interest, transfers and bank charges from the bank statement when you reconcile."}
                      </p>
                    )
                  }
                />
              )}
            </CardContent>
          </Card>
        )}

        {/* The at-source memo records of a year (650B) */}
        {account && creditorAccounts && (
          <Card data-testid="interest-memos-section">
            <CardHeader>
              <div className="flex flex-wrap items-start justify-between gap-4">
                <div className="space-y-1.5">
                  <CardTitle>Interest and charges at source</CardTitle>
                  <CardDescription>
                    Gross interest and charges for {memoYear} that the bank swept to the Fund or
                    showed only net. They are not in the cashbook, change no balance and are
                    reported on the Rule 54.28 schedule.
                  </CardDescription>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <Button asChild variant="outline" size="sm">
                    <Link
                      href={memoYearUrl(memoYear - 1)}
                      data-testid="interest-memos-previous-year"
                    >
                      <ChevronLeft className="mr-1 size-4" />
                      Previous year
                    </Link>
                  </Button>
                  {memoYear < currentYear ? (
                    <Button asChild variant="outline" size="sm">
                      <Link href={memoYearUrl(memoYear + 1)} data-testid="interest-memos-next-year">
                        Next year
                        <ChevronRight className="ml-1 size-4" />
                      </Link>
                    </Button>
                  ) : (
                    <Button
                      variant="outline"
                      size="sm"
                      disabled
                      data-testid="interest-memos-next-year"
                    >
                      Next year
                      <ChevronRight className="ml-1 size-4" />
                    </Button>
                  )}
                  {canManage && memos && (
                    <InterestMemoDialog
                      trustAccountId={account.id}
                      existing={memos}
                      existingYear={memoYear}
                      lockedMonths={lockedMonths}
                      triggerLabel="Record memo"
                      triggerVariant="default"
                      triggerTestId="record-interest-memo-btn"
                    />
                  )}
                </div>
              </div>
            </CardHeader>
            <CardContent>
              {memosError && (
                <p
                  role="alert"
                  className="text-sm text-slate-500 dark:text-slate-400"
                  data-testid="interest-memos-error"
                >
                  Unable to load the memos. Please try again later.
                </p>
              )}
              {memos && (
                <InterestMemosTable
                  memos={memos}
                  currency={currency}
                  canManage={canManage}
                  trustAccountId={account.id}
                  lockedMonths={lockedMonths}
                  empty={
                    <p
                      className="py-6 text-center text-sm text-slate-500 dark:text-slate-400"
                      data-testid="interest-memos-empty"
                    >
                      No memos for {memoYear}.
                      {!readOnly &&
                        " Record one when the bank swept interest or charges at source."}
                    </p>
                  }
                />
              )}
            </CardContent>
          </Card>
        )}

        {/* The unidentified deposits, as items (647B) */}
        {creditorAccounts && (
          <Card data-testid="unidentified-deposits-section">
            <CardHeader>
              <CardTitle>Unidentified deposits</CardTitle>
              <CardDescription>
                Bank credits whose owner is not yet known, oldest first, with their age
              </CardDescription>
            </CardHeader>
            <CardContent>
              {itemsError && (
                <p
                  role="alert"
                  className="text-sm text-slate-500 dark:text-slate-400"
                  data-testid="unidentified-deposits-error"
                >
                  Unable to load the unidentified deposits. Please try again later.
                </p>
              )}
              {account && items && (
                <UnidentifiedDepositsTable
                  account={account}
                  items={items.content}
                  currency={currency}
                  canManage={canManage}
                  customers={pickerCustomers}
                  pagination={{ pageIndex: items.page.number, pageCount: items.page.totalPages }}
                  basePath={basePath}
                  query={listQuery}
                  empty={
                    itemsPageNumber > 0 ? (
                      <p
                        className="py-6 text-center text-sm text-slate-500 dark:text-slate-400"
                        data-testid="unidentified-deposits-page-out-of-range"
                      >
                        No unidentified deposits on this page.{" "}
                        <Link
                          href={itemsPageUrl(0)}
                          className="text-foreground font-medium underline underline-offset-4"
                        >
                          Go to the first page
                        </Link>
                      </p>
                    ) : (
                      <p
                        className="py-6 text-center text-sm text-slate-500 dark:text-slate-400"
                        data-testid="unidentified-deposits-empty"
                      >
                        No unidentified deposits.
                        {takesUnidentified &&
                          " Record an unknown credit from the bank statement when you reconcile."}
                      </p>
                    )
                  }
                />
              )}
            </CardContent>
          </Card>
        )}
      </Fragment>
    </div>
  );
}

// ── Hint ──────────────────────────────────────────────────────────

function CreditorHint({ account, currency }: { account: TrustCreditorAccount; currency: string }) {
  if (account.accountType === "FUND_INTEREST_AND_CHARGES") {
    if (account.inDebit) {
      return (
        <span role="status" className="text-warning-foreground" data-testid="fund-ledger-in-debit">
          The Fund interest and charges ledger is{" "}
          {formatCurrency(Math.abs(account.balance), currency)} in debit.
        </span>
      );
    }
    return <>Interest received for the Fund, less bank charges</>;
  }
  return <>Deposits whose owner is not yet known</>;
}
