import Link from "next/link";
import { ArrowLeft, FileSpreadsheet } from "lucide-react";
import { PageHeader } from "@b2mash/ui/page-header";
import { api, ApiError } from "@/lib/api";
import { fetchMyCapabilities } from "@/lib/api/capabilities";
import { hasCapability } from "@/lib/dashboard-home";
import { EmptyState } from "@/components/empty-state";
import { SettingsSection } from "@/components/settings/settings-section";
import { BatchHistoryTable } from "@/components/take-on/batch-history-table";
import { DatasetPicker } from "@/components/take-on/dataset-picker";
import { GoLiveChecklistCard } from "@/components/take-on/go-live-checklist-card";
import { TakeOnWizard } from "@/components/take-on/take-on-wizard";
import { getSettingsFamily, settingsHref } from "@/lib/settings-nav";
import type { SettingsTabProps } from "@/components/settings/settings-family-page";
import type {
  TakeOnBatch,
  TakeOnBatchSummary,
  TakeOnDatasetCatalogue,
  TakeOnGoLiveItem,
  TakeOnPage,
} from "@/lib/types";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

const TAB = getSettingsFamily("matters").tabs.find((t) => t.id === "take-on");

function Notice({ children, testId }: { children: React.ReactNode; testId: string }) {
  return (
    <p
      role="status"
      data-testid={testId}
      className="border-border bg-muted text-muted-foreground rounded-lg border px-4 py-3 text-sm"
    >
      {children}
    </p>
  );
}

/**
 * FU-95-7c: the trust take-on report prints the full trust and investment account numbers, so it
 * needs MANAGE_TRUST as well as VIEW_TRUST. A take-on reader without MANAGE_TRUST (MANAGE_TAKE_ON +
 * VIEW_TRUST) is told so on the Results step instead of being refused by a request. Unknown
 * capabilities leave the decision to the backend.
 */
async function canReadTakeOnReport(): Promise<boolean> {
  try {
    const caps = await fetchMyCapabilities();
    return hasCapability(caps, "VIEW_TRUST") && hasCapability(caps, "MANAGE_TRUST");
  } catch {
    return true;
  }
}

async function loadBatch(batchId: string): Promise<TakeOnBatch | null> {
  try {
    return await api.get<TakeOnBatch>(`/api/take-on/batches/${batchId}`);
  } catch (error) {
    if (error instanceof ApiError && (error.status === 404 || error.status === 403)) {
      return null;
    }
    throw error;
  }
}

/**
 * Matters › Take-on (Phase 93 653A, architecture §17.8.2). The family page has already gated
 * MANAGE_TAKE_ON; each dataset's own capability is checked by the backend. `?batch={id}` renders
 * the wizard inside the tab, so the settings route count stays 17 (ADR-341). The go-live checklist
 * (656A) sits beside the dataset picker; it needs MANAGE_TAKE_ON only, like the tab.
 */
export async function renderTakeOnTab({ slug, searchParams }: SettingsTabProps) {
  const rawBatch = searchParams.batch;
  const batchId = Array.isArray(rawBatch) ? rawBatch[0] : rawBatch;

  let datasets: TakeOnDatasetCatalogue[] = [];
  let history: TakeOnBatchSummary[] = [];
  let goLive: TakeOnGoLiveItem[] = [];
  let loadNotice: string | null = null;
  try {
    const [catalogue, page, checklist] = await Promise.all([
      api.get<TakeOnDatasetCatalogue[]>("/api/take-on/datasets"),
      api.get<TakeOnPage<TakeOnBatchSummary>>("/api/take-on/batches?page=0&size=20"),
      api.get<TakeOnGoLiveItem[]>("/api/take-on/go-live-checklist"),
    ]);
    datasets = catalogue;
    history = page.content;
    goLive = checklist;
  } catch (error) {
    if (!(error instanceof ApiError)) throw error;
    loadNotice =
      error.status === 403
        ? "You don't have access to take-on."
        : "Take-on could not be loaded. Try again.";
  }

  let batchNotice: string | null = null;
  if (batchId !== undefined && !loadNotice) {
    const batch = UUID.test(batchId) ? await loadBatch(batchId) : null;
    const dataset = batch ? datasets.find((d) => d.dataset === batch.dataset) : undefined;
    if (batch && dataset) {
      // Only a trust take-on has a report; the commit can complete one while the page is open
      const canReadReport = batch.dataset === "TRUST_POSITION" ? await canReadTakeOnReport() : true;
      return (
        <div className="space-y-6">
          <Link
            href={settingsHref(slug, "matters", "take-on")}
            className="text-muted-foreground hover:text-foreground inline-flex items-center gap-1.5 text-sm"
            data-testid="take-on-back"
          >
            <ArrowLeft className="size-4" />
            Back to take-on
          </Link>
          <TakeOnWizard
            key={batch.id}
            batch={batch}
            dataset={dataset}
            canReadReport={canReadReport}
          />
        </div>
      );
    }
    batchNotice = "That take-on batch is not available.";
  }

  return (
    <div className="space-y-8" data-testid="take-on-tab">
      <PageHeader title="Take-on" description={TAB?.description} data-testid="take-on-header" />
      {loadNotice && <Notice testId="take-on-load-notice">{loadNotice}</Notice>}
      {batchNotice && <Notice testId="take-on-batch-notice">{batchNotice}</Notice>}
      {!loadNotice && (
        <>
          <div className="grid items-start gap-6 xl:grid-cols-[minmax(0,1fr)_22rem]">
            <DatasetPicker slug={slug} datasets={datasets} />
            <GoLiveChecklistCard items={goLive} />
          </div>
          <SettingsSection title="Take-on history">
            <BatchHistoryTable
              slug={slug}
              batches={history}
              empty={
                <EmptyState
                  icon={FileSpreadsheet}
                  variant="compact"
                  title="No take-on batches yet"
                  description="Start with clients: download the template, fill it from your previous system and upload it."
                />
              }
            />
          </SettingsSection>
        </>
      )}
    </div>
  );
}
