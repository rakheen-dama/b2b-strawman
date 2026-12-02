import Link from "next/link";
import { notFound, redirect } from "next/navigation";
import { AlertCircle, ArrowLeft, Inbox } from "lucide-react";
import { todayInSA } from "@b2mash/shared/date";
import { Button } from "@b2mash/ui/button";
import { Card, CardContent, CardDescription, CardHeader, CardTitle } from "@b2mash/ui/card";
import { PageHeader } from "@b2mash/ui/page-header";
import { fetchFirmCreditorList } from "@/app/(app)/org/[slug]/trust-accounting/reconciliation/actions";
import { EmptyState } from "@/components/empty-state";
import { FirmCreditorListAfterLockTable } from "@/components/trust/FirmCreditorListAfterLockTable";
import { FirmCreditorListComparison } from "@/components/trust/FirmCreditorListComparison";
import { FirmCreditorListMonthPicker } from "@/components/trust/FirmCreditorListMonthPicker";
import { FirmCreditorListStatusStrip } from "@/components/trust/FirmCreditorListStatusStrip";
import { FirmCreditorListTable } from "@/components/trust/FirmCreditorListTable";
import { getOrgSettings } from "@/lib/api/settings";
import { formatLocalDate } from "@/lib/format";
import { buildPageHref } from "@/lib/page-href";
import { searchParamsToQuery } from "@/lib/search-params-query";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { latestMonthEnd, monthEndOrNull } from "@/lib/trust/month-end";
import { trustHref } from "@/lib/trust/trust-href";

const PAGE_SIZE = 50;
const TITLE = "Trust creditors, all accounts";

const first = (value: string | string[] | undefined) => (Array.isArray(value) ? value[0] : value);

/**
 * "Trust creditors, all accounts" (Phase 95 683A, §20.3.9.2, ADR-408): the firm-wide Rule 54.15
 * list for a month end — each account's status, the comparison, the creditor rows (server-paged)
 * and the entries made after a lock. Read-only and firm-wide, so no account switcher (ADR-406). The
 * reconciliation layout gates the trust module and VIEW_TRUST.
 */
export default async function FirmCreditorListPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ periodEnd?: string | string[]; page?: string | string[] }>;
}) {
  const { slug } = await params;
  const search = await searchParams;
  const today = todayInSA();
  // An invalid or future month end in the URL falls back to the server's default (D-row)
  const periodEnd = monthEndOrNull(first(search.periodEnd), today);
  const page = Math.max(0, Number.parseInt(first(search.page) ?? "0", 10) || 0);

  let settings;
  try {
    settings = await getOrgSettings();
  } catch {
    notFound();
  }
  const currency = settings.defaultCurrency ?? "ZAR";

  const result = await fetchFirmCreditorList({ periodEnd, page, size: PAGE_SIZE });
  if (result.state === "absent") {
    notFound();
  }

  const basePath = `/org/${slug}/trust-accounting/reconciliation/all-accounts`;
  const back = (
    <Button asChild variant="outline" size="sm">
      <Link href={trustHref(slug, "reconciliation", null)}>
        <ArrowLeft className="mr-1 size-4" />
        Reconciliation
      </Link>
    </Button>
  );

  if (result.state === "error") {
    return (
      <div className="space-y-8" data-testid="firm-creditor-list-page">
        <PageHeader title={TITLE} actions={back} />
        <Card>
          <CardContent>
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Unable to load the trust creditors. Please try again later."
              description={null}
            />
          </CardContent>
        </Card>
      </div>
    );
  }

  const list = result.data;
  // The month end the list is for (also when the server chose it): every page stays on it
  const query = searchParamsToQuery({ periodEnd: list.periodEnd });
  // Past the end: the last page
  if (list.rows.page.totalElements > 0 && page >= list.rows.page.totalPages) {
    redirect(buildPageHref(basePath, query, list.rows.page.totalPages - 1));
  }

  const asAt = formatLocalDate(list.periodEnd);
  const accountLabels: Record<string, string> = Object.fromEntries(
    list.accounts.map((a) => [a.trustAccountId, trustAccountLabel(a)])
  );

  return (
    <div className="space-y-8" data-testid="firm-creditor-list-page">
      <PageHeader
        title={TITLE}
        description={`As at ${asAt} · Rule 54.15`}
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <FirmCreditorListMonthPicker
              value={list.periodEnd.slice(0, 7)}
              max={latestMonthEnd(today).slice(0, 7)}
            />
            {back}
          </div>
        }
      />

      <Card>
        <CardHeader>
          <CardTitle>Accounts</CardTitle>
        </CardHeader>
        <CardContent>
          <FirmCreditorListStatusStrip slug={slug} accounts={list.accounts} />
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Comparison</CardTitle>
        </CardHeader>
        <CardContent>
          <FirmCreditorListComparison
            comparison={list.comparison}
            interAccountNote={list.interAccountNote}
            currency={currency}
          />
        </CardContent>
      </Card>

      <Card>
        <CardHeader>
          <CardTitle>Trust creditors as at {asAt}</CardTitle>
        </CardHeader>
        <CardContent>
          <FirmCreditorListTable
            rows={list.rows.content}
            currency={currency}
            accountLabels={accountLabels}
            caption={`Trust creditors as at ${asAt}`}
            pager={{
              pageIndex: list.rows.page.number,
              pageCount: list.rows.page.totalPages,
              basePath,
              query,
            }}
            empty={
              <EmptyState
                variant="inline"
                icon={Inbox}
                title="No trust creditors for this month."
                description={null}
              />
            }
          />
        </CardContent>
      </Card>

      {list.afterLock.length > 0 && (
        <Card data-testid="firm-creditor-after-lock-card">
          <CardHeader>
            <CardTitle>Entered after a list was locked</CardTitle>
            <CardDescription>
              Entries dated on or before {asAt} and recorded after the account&apos;s list was
              locked. They are part of the books, not of the list.
            </CardDescription>
          </CardHeader>
          <CardContent>
            <FirmCreditorListAfterLockTable
              entries={list.afterLock}
              currency={currency}
              accountLabels={accountLabels}
            />
          </CardContent>
        </Card>
      )}
    </div>
  );
}
