import { Fragment } from "react";
import { notFound } from "next/navigation";
import Link from "next/link";
import { AlertCircle, History, ListChecks, Plus } from "lucide-react";
import { getOrgSettings } from "@/lib/api/settings";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { Card, CardHeader, CardTitle, CardDescription, CardContent } from "@b2mash/ui/card";
import { Button } from "@b2mash/ui/button";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import {
  fetchBankStatements,
  fetchFinalReconciliation,
  fetchReconciliations,
  type ReconciliationPage,
} from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions";
import { EmptyState } from "@/components/empty-state";
import { AccountNotice } from "@/components/trust/AccountNotice";
import { FinalReconciliationNotice } from "@/components/trust/FinalReconciliationNotice";
import { NoBankingAccountEmptyState } from "@/components/trust/NoBankingAccountEmptyState";
import {
  OpenStatementsDataTable,
  ReconciliationsDataTable,
  type OpenStatementRow,
} from "@/components/trust/reconciliations-data-table";
import { TrustPageHeader } from "@/components/trust/TrustPageHeader";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { resolveTrustAccount, type AccountSearchParams } from "@/lib/trust/resolve-trust-account";
import { trustHref } from "@/lib/trust/trust-href";
import type { TrustAccount } from "@/lib/types";

// ── Page ────────────────────────────��─────────────────────────────

export default async function ReconciliationListPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<AccountSearchParams & { page?: string }>;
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

  const canManageTrust =
    capData.isAdmin || capData.isOwner || capData.capabilities.includes("MANAGE_TRUST");

  // The account in view (679B)
  let accountFetchError = false;
  let accounts: TrustAccount[] = [];
  try {
    accounts = await fetchTrustAccounts({ includeClosed: true });
  } catch {
    accountFetchError = true;
  }
  const resolved = resolveTrustAccount(accounts, search, { kind: "any" });
  const { account, readOnly } = resolved;

  // Fetch reconciliations
  let reconciliationPage: ReconciliationPage | null = null;
  let fetchError = false;

  if (account) {
    try {
      const requestedPage = search.page && /^\d+$/.test(search.page) ? Number(search.page) : 0;
      reconciliationPage = await fetchReconciliations(account.id, {
        page: requestedPage,
        size: 20,
      });
    } catch {
      fetchError = true;
    }
  }

  // RG-a: a closed account's final reconciliation — its months up to the one it closed in whose list
  // is not locked yet. Unreadable: the read-only notice stays (the server decides every write).
  let finalMonths: string[] = [];
  if (account && readOnly) {
    try {
      finalMonths = (await fetchFinalReconciliation(account.id)).months;
    } catch {
      finalMonths = [];
    }
  }
  const finalReconciliation = finalMonths.length > 0;

  // FU-6b: the imported statements not yet reconciled (replaced and discarded statements are
  // retired and not listed). One left behind by a refused wizard can be discarded here. Every open
  // trust account, whichever is in view; a closed account's are its history, not to be discarded.
  let openStatements: OpenStatementRow[] | null = null;
  let statementsFetchError = false;
  const openAccounts = accounts.filter((a) => a.status === "ACTIVE");
  if (openAccounts.length > 0) {
    try {
      const perAccount = await Promise.all(
        openAccounts.map(async (a) =>
          (await fetchBankStatements(a.id))
            .filter((s) => s.status !== "RECONCILED")
            .map((statement) => ({ statement, accountLabel: trustAccountLabel(a) }))
        )
      );
      openStatements = perAccount.flat();
    } catch {
      statementsFetchError = true;
    }
  }

  const currency = settings.defaultCurrency ?? "ZAR";
  const basePath = `/org/${slug}/trust-accounting/reconciliation`;
  const query: Record<string, string> = { account: account?.id ?? "" };
  if (resolved.showClosed) query.closed = "1";

  return (
    <div className="space-y-8">
      <TrustPageHeader
        resolved={resolved}
        title="Reconciliation"
        description="Trust account bank reconciliation history"
        actions={
          <div className="flex flex-wrap items-center gap-2">
            {/* 683A: the firm-wide list, for every VIEW_TRUST viewer, whichever account is in view */}
            <Button asChild variant="outline">
              <Link
                href={`/org/${slug}/trust-accounting/reconciliation/all-accounts`}
                data-testid="firm-creditor-list-link"
              >
                <ListChecks className="mr-2 size-4" />
                Trust creditors, all accounts
              </Link>
            </Button>
            {canManageTrust && account && !readOnly && (
              <Button asChild>
                <Link
                  href={trustHref(slug, "reconciliation/new", account.id)}
                  data-testid="new-reconciliation-btn"
                >
                  <Plus className="mr-2 size-4" />
                  New Reconciliation
                </Link>
              </Button>
            )}
            {canManageTrust && account && finalReconciliation && (
              <Button asChild>
                <Link
                  href={trustHref(slug, "reconciliation/new", account.id)}
                  data-testid="final-reconciliation-btn"
                >
                  <Plus className="mr-2 size-4" />
                  Final reconciliation
                </Link>
              </Button>
            )}
          </div>
        }
      />

      {account && finalReconciliation ? (
        <FinalReconciliationNotice account={account} months={finalMonths} />
      ) : (
        <AccountNotice notice={resolved.notice} account={account} />
      )}

      {/* Error states */}
      {accountFetchError && (
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Failed to load trust accounts. Please try again."
              description={null}
            />
          </CardContent>
        </Card>
      )}

      {!accountFetchError && resolved.scope === "none" && (
        <NoBankingAccountEmptyState slug={slug} />
      )}

      {/* Keyed: nothing of one account's history stays under another */}
      <Fragment key={account?.id}>
        {fetchError && (
          <Card>
            <CardContent>
              <EmptyState
                variant="compact"
                icon={AlertCircle}
                title="Failed to load reconciliations. Please try again."
                description={null}
              />
            </CardContent>
          </Card>
        )}

        {/* Reconciliation Table */}
        {account && reconciliationPage && (
          <Card>
            <CardHeader>
              <CardTitle>Reconciliation History</CardTitle>
              <CardDescription>
                {reconciliationPage.totalElements} reconciliation
                {reconciliationPage.totalElements !== 1 ? "s" : ""} found
              </CardDescription>
            </CardHeader>
            <CardContent>
              <ReconciliationsDataTable
                rows={reconciliationPage.content}
                currency={currency}
                pageIndex={reconciliationPage.pageNumber}
                pageCount={reconciliationPage.totalPages}
                slug={slug}
                accountId={account.id}
                basePath={basePath}
                query={query}
                empty={
                  <EmptyState
                    variant="inline"
                    icon={History}
                    title={
                      readOnly
                        ? "No reconciliations yet."
                        : "No reconciliations yet. Start a new reconciliation to begin."
                    }
                    description={null}
                  />
                }
              />
            </CardContent>
          </Card>
        )}
      </Fragment>

      {/* FU-6b: imported statements not yet reconciled, with Discard (of every open account) */}
      {statementsFetchError && (
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Failed to load bank statements. Please try again."
              description={null}
            />
          </CardContent>
        </Card>
      )}

      {openStatements && openStatements.length > 0 && (
        <Card data-testid="open-statements">
          <CardHeader>
            <CardTitle>Statements Not Yet Reconciled</CardTitle>
            <CardDescription>
              Imported bank statements no reconciliation has completed. Discard one uploaded in
              error; to correct one, upload its replacement in a new reconciliation.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <OpenStatementsDataTable rows={openStatements} canManageTrust={canManageTrust} />
          </CardContent>
        </Card>
      )}
    </div>
  );
}
