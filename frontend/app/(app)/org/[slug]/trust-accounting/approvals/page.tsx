import { notFound, redirect } from "next/navigation";
import { AlertCircle, CheckCircle2 } from "lucide-react";
import { Card, CardContent } from "@b2mash/ui/card";
import { PageHeader } from "@b2mash/ui/page-header";
import { fetchFirmPendingApprovals } from "@/app/(app)/org/[slug]/trust-accounting/actions";
import { EmptyState } from "@/components/empty-state";
import { PendingApprovalsTable } from "@/components/trust/PendingApprovalsTable";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { getOrgSettings } from "@/lib/api/settings";
import { buildPageHref } from "@/lib/page-href";
import { searchParamsToQuery } from "@/lib/search-params-query";

const PAGE_SIZE = 20;

/** What awaits approval on any trust account (Phase 95 680A, FD-9): firm-wide, so no switcher. */
export default async function ApprovalsPage({
  params,
  searchParams,
}: {
  params: Promise<{ slug: string }>;
  searchParams: Promise<{ page?: string | string[] }>;
}) {
  const { slug } = await params;
  const search = await searchParams;
  const rawPage = Array.isArray(search.page) ? search.page[0] : search.page;
  const page = Math.max(0, Number.parseInt(rawPage ?? "0", 10) || 0);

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

  // Capability check: seeing is not approving (X1)
  const capData = await fetchMyCapabilities();
  const holds = (capability: string) =>
    capData.isAdmin || capData.isOwner || capData.capabilities.includes(capability);
  if (!holds("VIEW_TRUST")) {
    notFound();
  }

  const result = await fetchFirmPendingApprovals({ page, size: PAGE_SIZE });
  if (result.state === "absent") {
    notFound();
  }
  const pending = result.state === "ok" ? result.data : null;

  const basePath = `/org/${slug}/trust-accounting/approvals`;
  const query = searchParamsToQuery({ ...search });

  // Past the end (the last row of the last page was approved): the last page
  if (pending && pending.page.totalElements > 0 && page >= pending.page.totalPages) {
    redirect(buildPageHref(basePath, query, pending.page.totalPages - 1));
  }

  return (
    <div className="space-y-8" data-testid="approvals-page">
      <PageHeader title="Awaiting approval" />

      <Card>
        <CardContent>
          {pending ? (
            <PendingApprovalsTable
              rows={pending.content}
              currency={settings.defaultCurrency ?? "ZAR"}
              slug={slug}
              canApprove={holds("APPROVE_TRUST_PAYMENT")}
              currentMemberId={capData.memberId ?? ""}
              pager={{
                pageIndex: pending.page.number,
                pageCount: pending.page.totalPages,
                basePath,
                query,
              }}
              empty={
                <EmptyState
                  variant="compact"
                  icon={CheckCircle2}
                  title="Nothing is awaiting approval."
                  description={null}
                />
              }
            />
          ) : (
            <EmptyState
              variant="compact"
              icon={AlertCircle}
              title="Unable to load what is awaiting approval. Please try again later."
              description={null}
            />
          )}
        </CardContent>
      </Card>
    </div>
  );
}
