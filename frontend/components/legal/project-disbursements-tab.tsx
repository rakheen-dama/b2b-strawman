"use client";

import { useState } from "react";
import useSWR from "swr";
import { ModuleGate } from "@/components/module-gate";
import { CreateDisbursementDialog } from "@/components/legal/create-disbursement-dialog";
import { EditDisbursementDialog } from "@/components/legal/edit-disbursement-dialog";
import { DisbursementListView } from "@/components/legal/disbursement-list-view";
import { useDisbursementWriteOff } from "@/components/legal/use-disbursement-write-off";
import {
  UnbilledDisbursementsSummary,
  useUnbilledDisbursementsSummaryCache,
} from "@/components/legal/unbilled-disbursements-summary";
import { fetchDisbursements } from "@/app/(app)/org/[slug]/legal/disbursements/actions";
import type { DisbursementResponse } from "@/lib/api/legal-disbursements";

interface ProjectDisbursementsTabProps {
  projectId: string;
  slug: string;
  canManage?: boolean;
  /**
   * The matter is CLOSED or ARCHIVED: new disbursements and edits are locked until it is reopened
   * (founder ruling 2026-11-29). The list, write-off and restore stay.
   */
  readOnly?: boolean;
}

const PAGE_SIZE = 100;

export function ProjectDisbursementsTab({
  projectId,
  slug,
  canManage: _canManage,
  readOnly = false,
}: ProjectDisbursementsTabProps) {
  const [editTarget, setEditTarget] = useState<DisbursementResponse | null>(null);

  const { data, isLoading, mutate } = useSWR(
    `project-disbursements-${projectId}`,
    () => fetchDisbursements({ matterId: projectId, size: PAGE_SIZE }),
    { dedupingInterval: 2000 }
  );

  const disbursements = data?.content ?? [];
  const totalElements = data?.page.totalElements ?? disbursements.length;
  const hasMore = totalElements > disbursements.length;

  const unbilledSummary = useUnbilledDisbursementsSummaryCache();
  // The list and the unbilled strip move together: write-off / undo / edit / create refresh both.
  function refresh() {
    void mutate();
    unbilledSummary.refresh(projectId);
  }

  const writeOff = useDisbursementWriteOff({ slug, onChanged: refresh });

  return (
    <ModuleGate module="disbursements">
      <div data-testid="project-disbursements-tab" className="space-y-4">
        <div className="flex items-center justify-between">
          <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300">Disbursements</h3>
          {!readOnly && (
            <CreateDisbursementDialog
              slug={slug}
              defaultProjectId={projectId}
              onSuccess={refresh}
            />
          )}
        </div>

        <UnbilledDisbursementsSummary matterId={projectId} />

        {hasMore && (
          <div
            data-testid="project-disbursements-pagination-banner"
            className="rounded-md border border-amber-300 bg-amber-50 px-3 py-2 text-xs text-amber-800 dark:border-amber-800 dark:bg-amber-950 dark:text-amber-200"
          >
            Showing first {PAGE_SIZE} of {totalElements} disbursements.{" "}
            <a
              href={`/org/${slug}/legal/disbursements?projectId=${projectId}`}
              className="font-medium underline"
            >
              Open the full disbursements page
            </a>{" "}
            to see all.
          </div>
        )}

        {isLoading ? (
          <p className="text-xs text-slate-500 italic">Loading disbursements&hellip;</p>
        ) : (
          <DisbursementListView
            disbursements={disbursements}
            rowHref={(d) => `/org/${slug}/legal/disbursements/${d.id}`}
            // Locked matter: list only, no write actions (the backend refuses them too).
            onEdit={readOnly ? undefined : setEditTarget}
            onWriteOff={readOnly ? undefined : writeOff.onWriteOff}
            onRestore={readOnly ? undefined : writeOff.onRestore}
          />
        )}

        {editTarget && (
          <EditDisbursementDialog
            slug={slug}
            disbursement={editTarget}
            open={!!editTarget}
            onOpenChange={(open) => !open && setEditTarget(null)}
            onSuccess={() => {
              setEditTarget(null);
              refresh();
            }}
          />
        )}

        {writeOff.dialog}
      </div>
    </ModuleGate>
  );
}
