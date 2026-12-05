import { ArrowLeft } from "lucide-react";
import Link from "next/link";
import { BreadcrumbLabel } from "@/components/breadcrumb-label-provider";
import { PermissionDenied } from "@/components/permission-denied";
import { fetchMyCapabilities, type MyCapabilitiesResponse } from "@/lib/api/capabilities";
import { getReportDefinition } from "@/lib/api/reports";
import { ApiError, handleApiError, isSubscriptionError } from "@/lib/api";
import { ReportRunner } from "@/components/reports/report-runner";
import type { ReportDefinitionDetail } from "@/lib/api/reports";

export default async function ReportDetailPage({
  params,
}: {
  params: Promise<{ slug: string; reportSlug: string }>;
}) {
  const { slug, reportSlug } = await params;
  // K-64: the definition read needs FINANCIAL_VISIBILITY (a member's deep link 403'd into the crash
  // panel), so gate exactly as the /reports index does — before any read. A failing capability
  // read goes through handleApiError like the definition read (401 → re-login, not a crash).
  let caps: MyCapabilitiesResponse;
  try {
    caps = await fetchMyCapabilities();
  } catch (error) {
    handleApiError(error);
  }
  if (!caps.isAdmin && !caps.isOwner && !caps.capabilities.includes("FINANCIAL_VISIBILITY")) {
    return <PermissionDenied featureName="Reports" dashboardHref={`/org/${slug}/dashboard`} />;
  }

  // FU-95-14: some reports need a capability beyond FINANCIAL_VISIBILITY (e.g. VIEW_TRUST; MANAGE_TRUST
  // too for the Section 35 pack). The backend owns that map and refuses the definition read with a
  // 403, which is the access-denied page — not the crash panel. A subscription 403 and every other
  // failure still go through handleApiError.
  let definition: ReportDefinitionDetail;
  try {
    definition = await getReportDefinition(reportSlug);
  } catch (error) {
    if (error instanceof ApiError && error.status === 403 && !isSubscriptionError(error)) {
      return <PermissionDenied featureName="Reports" dashboardHref={`/org/${slug}/dashboard`} />;
    }
    handleApiError(error);
  }

  return (
    <div className="space-y-8">
      {/* Last crumb = the report name, never the URL slug. */}
      <BreadcrumbLabel href={`/org/${slug}/reports/${reportSlug}`} label={definition!.name} />
      <div>
        <Link
          href={`/org/${slug}/reports`}
          className="inline-flex items-center text-sm text-slate-600 transition-colors hover:text-slate-900 dark:text-slate-400 dark:hover:text-slate-100"
        >
          <ArrowLeft className="mr-1.5 size-4" />
          Back to Reports
        </Link>
      </div>

      <div>
        <h1 className="font-display text-3xl text-slate-950 dark:text-slate-50">
          {definition!.name}
        </h1>
        {definition!.description && (
          <p className="mt-1 text-sm text-slate-600 dark:text-slate-400">
            {definition!.description}
          </p>
        )}
      </div>

      <ReportRunner definition={definition!} />
    </div>
  );
}
