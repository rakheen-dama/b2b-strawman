import { notFound, redirect } from "next/navigation";
import { AlertCircle, PiggyBank } from "lucide-react";
import { getOrgSettings } from "@/lib/api/settings";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { Card, CardHeader, CardTitle, CardDescription, CardContent } from "@b2mash/ui/card";
import { fetchTrustAccounts } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import {
  fetchFirmInvestments,
  fetchInvestments,
  type InvestmentPage,
} from "@/app/(app)/org/[slug]/trust-accounting/investments/actions";
import { EmptyState } from "@/components/empty-state";
import { AccountNotice } from "@/components/trust/AccountNotice";
import { InvestmentsDataTable } from "@/components/trust/investments-data-table";
import { NoBankingAccountEmptyState } from "@/components/trust/NoBankingAccountEmptyState";
import { TrustPageHeader } from "@/components/trust/TrustPageHeader";
import { buildPageHref } from "@/lib/page-href";
import { searchParamsToQuery } from "@/lib/search-params-query";
import {
  isBankingAccount,
  resolveTrustAccount,
  type AccountSearchParams,
  type PostingAccount,
} from "@/lib/trust/resolve-trust-account";
import type { InvestmentBasis, TrustAccount } from "@/lib/types/trust";
import { InvestmentPageClient } from "./InvestmentPageClient";
import { InvestmentBasisFilter } from "./InvestmentBasisFilter";
import { todayInSA } from "@b2mash/shared/date";

// -- Page -----------------------------------------------------------------

export default async function InvestmentsPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<AccountSearchParams & { investmentBasis?: string; page?: string }>;
}) {
  const { slug } = await params;
  const search = await searchParams;
  const rawBasis = search.investmentBasis;
  const page = Math.max(0, Number.parseInt(search.page ?? "0", 10) || 0);

  const VALID_BASES: InvestmentBasis[] = ["FIRM_DISCRETION", "CLIENT_INSTRUCTION"];
  const basisFilter =
    rawBasis && VALID_BASES.includes(rawBasis as InvestmentBasis)
      ? (rawBasis as InvestmentBasis)
      : undefined;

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

  // The funding account in view (679A): one banking account, or all of them
  let accounts: TrustAccount[] = [];
  let accountFetchError = false;
  try {
    accounts = await fetchTrustAccounts({ includeClosed: true });
  } catch {
    accountFetchError = true;
  }
  const resolved = resolveTrustAccount(accounts, search, { kind: "investment-funding" });
  const { account, scope } = resolved;
  const allAccounts = scope === "all";

  // The firm's investment accounts, for the Place Investment picker (648A)
  const investmentAccounts = accounts.filter(
    (a) => a.accountType === "INVESTMENT" && a.status === "ACTIVE"
  );
  // Nothing is placed from a closed account
  const openFundingAccounts = resolved.eligible.filter((a) => a.status === "ACTIVE");
  const canPlace =
    hasManageTrust &&
    !resolved.readOnly &&
    (allAccounts ? openFundingAccounts.length > 0 : account !== null);
  // Names the funding account of each row; a closed one's withdrawn investments are listed too.
  // Field by field: they cross to the client, the account number must not
  const fundingAccounts = Object.fromEntries(
    accounts
      .filter(isBankingAccount)
      .map(({ id, accountName, accountNumberLast4 }): [string, PostingAccount] => [
        id,
        { id, accountName, accountNumberLast4 },
      ])
  );

  // Fetch investments
  let investments: InvestmentPage | null = null;
  let fetchError = false;

  if (!accountFetchError) {
    try {
      if (allAccounts) {
        investments = await fetchFirmInvestments({ basis: basisFilter, page });
      } else if (account) {
        investments = await fetchInvestments(account.id, { basis: basisFilter, page });
      }
    } catch {
      fetchError = true;
    }
  }

  // The pager keeps the account in view, also when the URL repeats `account` or has none
  const basePath = `/org/${slug}/trust-accounting/investments`;
  const query = {
    ...searchParamsToQuery(search),
    account: allAccounts ? "all" : (account?.id ?? ""),
  };

  // Past the end (a hand-typed page, or rows gone since): the last page
  if (investments && investments.page.totalElements > 0 && page >= investments.page.totalPages) {
    redirect(buildPageHref(basePath, query, investments.page.totalPages - 1));
  }

  const currency = settings.defaultCurrency ?? "ZAR";

  return (
    <div className="space-y-8" data-testid="investments-page">
      <TrustPageHeader
        resolved={resolved}
        allOption
        title="Investments"
        description="Trust investment register and maturity tracking"
        actions={
          canPlace ? (
            // Keyed: another account in view closes a dialog opened on the one before
            <InvestmentPageClient
              key={account?.id ?? "all"}
              account={account}
              variant="place"
              investmentAccounts={investmentAccounts}
              fundingAccounts={allAccounts ? openFundingAccounts : undefined}
              currency={currency}
            />
          ) : undefined
        }
      />

      <AccountNotice notice={resolved.notice} account={account} />

      {/* Error State */}
      {(fetchError || accountFetchError) && (
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Unable to load investment data. Please try again later."
              description={null}
            />
          </CardContent>
        </Card>
      )}

      {!accountFetchError && scope === "none" && <NoBankingAccountEmptyState slug={slug} />}

      {/* Investments Table */}
      {investments && (
        <Card>
          <CardHeader>
            <CardTitle>Investment Register</CardTitle>
            <CardDescription>
              {investments.page.totalElements} investment
              {investments.page.totalElements !== 1 ? "s" : ""} found
            </CardDescription>
          </CardHeader>
          <CardContent>
            <InvestmentsDataTable
              rows={investments.content}
              currency={currency}
              pageIndex={page}
              pageCount={investments.page.totalPages}
              basePath={basePath}
              query={query}
              fundingAccounts={fundingAccounts}
              showFundingAccount={allAccounts}
              canManageTrust={hasManageTrust && !resolved.readOnly}
              todayIso={todayInSA()}
              toolbar={{ filters: <InvestmentBasisFilter currentValue={basisFilter} /> }}
              empty={
                <div data-testid="empty-investments">
                  <EmptyState
                    variant="inline"
                    icon={PiggyBank}
                    title={
                      canPlace
                        ? "No investments yet. Place one to get started."
                        : "No investments found."
                    }
                    description={null}
                  />
                </div>
              }
            />
          </CardContent>
        </Card>
      )}
    </div>
  );
}
