"use client";

import { useState } from "react";
import useSWR from "swr";
import { Lock } from "lucide-react";
import { CourtDateListView } from "@/components/legal/court-date-list-view";
import { EditCourtDateDialog } from "@/components/legal/edit-court-date-dialog";
import { PostponeDialog } from "@/components/legal/postpone-dialog";
import { CancelCourtDateDialog } from "@/components/legal/cancel-court-date-dialog";
import { OutcomeDialog } from "@/components/legal/outcome-dialog";
import { ReopenCourtDateDialog } from "@/components/legal/reopen-court-date-dialog";
import { CreateCourtDateDialog } from "@/components/legal/create-court-date-dialog";
import { PrescriptionTrackerList } from "@/components/legal/prescription-tracker-list";
import { fetchCourtDates, fetchPrescriptionTrackers } from "@/lib/actions/court-dates";
import type { CourtDate, MatterStatus } from "@/lib/types";

/**
 * D-135(b): a CLOSED or ARCHIVED matter's court dates cannot be changed (the backend refuses every
 * write); the tab lists them without write actions and says how to unlock them.
 */
const LOCKED_MATTER_NOTE: Partial<Record<MatterStatus, string>> = {
  CLOSED: "This matter is closed. Reopen it to change court dates.",
  ARCHIVED: "This matter is archived. Restore it to change court dates.",
};

interface ProjectCourtDatesTabProps {
  projectId: string;
  slug: string;
  /**
   * MANAGE_LEGAL (or admin / owner) — gates the prescription-tracker writes (fail closed). The
   * court-date writes on this tab keep their pre-613D (ungated) behaviour.
   */
  canManageLegal?: boolean;
  /** The matter's status; CLOSED or ARCHIVED hides the court-date write actions (D-135(b)). */
  projectStatus?: MatterStatus;
}

export function ProjectCourtDatesTab({
  projectId,
  slug,
  canManageLegal = false,
  projectStatus,
}: ProjectCourtDatesTabProps) {
  const lockedNote = projectStatus ? LOCKED_MATTER_NOTE[projectStatus] : undefined;
  const [editTarget, setEditTarget] = useState<CourtDate | null>(null);
  const [postponeTarget, setPostponeTarget] = useState<CourtDate | null>(null);
  const [cancelTarget, setCancelTarget] = useState<CourtDate | null>(null);
  const [outcomeTarget, setOutcomeTarget] = useState<CourtDate | null>(null);
  const [editOutcomeTarget, setEditOutcomeTarget] = useState<CourtDate | null>(null);
  const [reopenTarget, setReopenTarget] = useState<CourtDate | null>(null);

  const { data, isLoading, mutate } = useSWR(
    `project-court-dates-${projectId}`,
    () => fetchCourtDates({ matterId: projectId }),
    { dedupingInterval: 2000 }
  );

  const courtDates = data?.content ?? [];

  // Phase 87 613D (Open Question #17): the matter's prescription trackers live here now that the
  // court-calendar page is gone; Diary PRESCRIPTION rows deep-link to ?tab=court-dates.
  const {
    data: trackerData,
    isLoading: trackersLoading,
    mutate: mutateTrackers,
  } = useSWR(
    `project-prescription-trackers-${projectId}`,
    () => fetchPrescriptionTrackers({ matterId: projectId }),
    { dedupingInterval: 2000 }
  );
  const trackers = trackerData?.content ?? [];

  return (
    <div data-testid="project-court-dates-tab" className="space-y-4">
      <div className="flex items-center justify-between">
        <h3 className="text-sm font-medium text-slate-700 dark:text-slate-300">Court Dates</h3>
        {!lockedNote && <CreateCourtDateDialog slug={slug} onSuccess={() => mutate()} />}
      </div>

      {lockedNote && (
        <div
          data-testid="court-dates-matter-closed-note"
          className="flex items-center gap-2 rounded-lg border border-slate-300 bg-slate-100 px-4 py-3 dark:border-slate-700 dark:bg-slate-900"
        >
          <Lock className="size-4 shrink-0 text-slate-500 dark:text-slate-400" aria-hidden />
          <p className="text-sm font-medium text-slate-700 dark:text-slate-300">{lockedNote}</p>
        </div>
      )}

      {isLoading ? (
        <p className="text-xs text-slate-500 italic">Loading court dates&hellip;</p>
      ) : (
        <CourtDateListView
          courtDates={courtDates}
          onEdit={setEditTarget}
          onPostpone={setPostponeTarget}
          onCancel={setCancelTarget}
          onRecordOutcome={setOutcomeTarget}
          onEditOutcome={setEditOutcomeTarget}
          onReopen={setReopenTarget}
          onSelect={() => {}}
          readOnly={!!lockedNote}
        />
      )}

      <div className="pt-4">
        {trackersLoading ? (
          <p className="text-xs text-slate-500 italic">Loading prescription trackers&hellip;</p>
        ) : (
          <PrescriptionTrackerList
            trackers={trackers}
            slug={slug}
            matterId={projectId}
            // A CLOSED / ARCHIVED matter's trackers are locked too (founder ruling 2026-11-29):
            // no New prescription tracker and no Interrupt.
            canManageLegal={canManageLegal && !lockedNote}
            onRefresh={() => mutateTrackers()}
          />
        )}
      </div>

      {editTarget && (
        <EditCourtDateDialog
          slug={slug}
          courtDate={editTarget}
          open={!!editTarget}
          onOpenChange={(open) => !open && setEditTarget(null)}
          onSuccess={() => {
            setEditTarget(null);
            mutate();
          }}
        />
      )}

      {postponeTarget && (
        <PostponeDialog
          slug={slug}
          courtDateId={postponeTarget.id}
          open={!!postponeTarget}
          onOpenChange={(open) => !open && setPostponeTarget(null)}
          onSuccess={() => {
            setPostponeTarget(null);
            mutate();
          }}
        />
      )}

      {cancelTarget && (
        <CancelCourtDateDialog
          slug={slug}
          courtDateId={cancelTarget.id}
          open={!!cancelTarget}
          onOpenChange={(open) => !open && setCancelTarget(null)}
          onSuccess={() => {
            setCancelTarget(null);
            mutate();
          }}
        />
      )}

      {outcomeTarget && (
        <OutcomeDialog
          slug={slug}
          courtDateId={outcomeTarget.id}
          open={!!outcomeTarget}
          onOpenChange={(open) => !open && setOutcomeTarget(null)}
          onSuccess={() => {
            setOutcomeTarget(null);
            mutate();
          }}
        />
      )}

      {editOutcomeTarget && (
        <OutcomeDialog
          slug={slug}
          courtDateId={editOutcomeTarget.id}
          mode="edit"
          currentOutcome={editOutcomeTarget.outcome}
          open={!!editOutcomeTarget}
          onOpenChange={(open) => !open && setEditOutcomeTarget(null)}
          onSuccess={() => {
            setEditOutcomeTarget(null);
            mutate();
          }}
        />
      )}

      {reopenTarget?.statusBeforeOutcome && (
        <ReopenCourtDateDialog
          slug={slug}
          courtDateId={reopenTarget.id}
          reopensTo={reopenTarget.statusBeforeOutcome}
          open={!!reopenTarget}
          onOpenChange={(open) => !open && setReopenTarget(null)}
          onSuccess={() => {
            setReopenTarget(null);
            mutate();
          }}
        />
      )}
    </div>
  );
}
