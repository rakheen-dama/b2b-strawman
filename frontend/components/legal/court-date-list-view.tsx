"use client";

import { useState } from "react";
import { ArrowUpDown, MoreHorizontal } from "lucide-react";
import { Badge } from "@b2mash/ui/badge";
import { Button } from "@b2mash/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { cn } from "@/lib/utils";
import { CourtDateStatusBadge } from "@/components/legal/court-date-status-badge";
import type { CourtDate, CourtDateStatus } from "@/lib/types";

interface CourtDateListViewProps {
  courtDates: CourtDate[];
  onEdit: (courtDate: CourtDate) => void;
  onPostpone: (courtDate: CourtDate) => void;
  onCancel: (courtDate: CourtDate) => void;
  onRecordOutcome: (courtDate: CourtDate) => void;
  /** D-132: correct the outcome of a HEARD court date. */
  onEditOutcome: (courtDate: CourtDate) => void;
  /** D-132: undo the outcome of a HEARD court date whose prior status is known. */
  onReopen: (courtDate: CourtDate) => void;
  onSelect: (courtDate: CourtDate) => void;
  /** D-135(b): the matter is closed or archived — list only, no row actions. */
  readOnly?: boolean;
}

type SortField = "scheduledDate" | "courtName" | "status";
type SortDir = "asc" | "desc";

function dateTypeLabel(type: string): string {
  return type
    .split("_")
    .map((word) => word.charAt(0).toUpperCase() + word.slice(1).toLowerCase())
    .join("-");
}

const COLUMN_COUNT = 8;

/**
 * What was recorded on a court date, labelled for its status, or null when nothing was. The
 * backend keeps all three in `outcome`: the hearing's outcome (HEARD), "Postponed: <reason>"
 * (POSTPONED; the prefix is dropped so the label does not repeat it) and the bare cancel reason
 * (CANCELLED) — CourtCalendarService.recordOutcome / postponeCourtDate / cancelCourtDate.
 */
function recordedOutcome(cd: CourtDate): { label: string; text: string } | null {
  const outcome = cd.outcome?.trim();
  if (!outcome) return null;
  switch (cd.status) {
    case "POSTPONED": {
      const reason = outcome.replace(/^Postponed:\s*/, "");
      return reason ? { label: "Postponement reason", text: reason } : null;
    }
    case "CANCELLED":
      return { label: "Cancellation reason", text: outcome };
    default:
      return { label: "Outcome", text: outcome };
  }
}

interface RowActions {
  canEdit: boolean;
  canPostpone: boolean;
  canCancel: boolean;
  canOutcome: boolean;
  canEditOutcome: boolean;
  canReopen: boolean;
}

const NO_ACTIONS: RowActions = {
  canEdit: false,
  canPostpone: false,
  canCancel: false,
  canOutcome: false,
  canEditOutcome: false,
  canReopen: false,
};

/**
 * Mirrors the backend: SCHEDULED → edit / postpone / cancel / record outcome; POSTPONED → the same
 * minus postpone; HEARD → edit outcome, and reopen when the status before the outcome is known
 * (D-132); CANCELLED → none.
 */
function canTransition(
  status: CourtDateStatus,
  statusBeforeOutcome: CourtDate["statusBeforeOutcome"]
): RowActions {
  switch (status) {
    case "SCHEDULED":
      return { ...NO_ACTIONS, canEdit: true, canPostpone: true, canCancel: true, canOutcome: true };
    case "POSTPONED":
      return { ...NO_ACTIONS, canEdit: true, canCancel: true, canOutcome: true };
    case "HEARD":
      return { ...NO_ACTIONS, canEditOutcome: true, canReopen: statusBeforeOutcome != null };
    default:
      return NO_ACTIONS;
  }
}

export function CourtDateListView({
  courtDates,
  onEdit,
  onPostpone,
  onCancel,
  onRecordOutcome,
  onEditOutcome,
  onReopen,
  onSelect,
  readOnly = false,
}: CourtDateListViewProps) {
  const [sortField, setSortField] = useState<SortField>("scheduledDate");
  const [sortDir, setSortDir] = useState<SortDir>("asc");

  function toggleSort(field: SortField) {
    if (sortField === field) {
      setSortDir((d) => (d === "asc" ? "desc" : "asc"));
    } else {
      setSortField(field);
      setSortDir("asc");
    }
  }

  const sorted = [...courtDates].sort((a, b) => {
    let cmp = 0;
    if (sortField === "scheduledDate") {
      cmp = a.scheduledDate.localeCompare(b.scheduledDate);
    } else if (sortField === "courtName") {
      cmp = a.courtName.localeCompare(b.courtName);
    } else if (sortField === "status") {
      cmp = a.status.localeCompare(b.status);
    }
    return sortDir === "asc" ? cmp : -cmp;
  });

  // D-135(b): a read-only list (closed / archived matter) has no Actions column.
  const columnCount = readOnly ? COLUMN_COUNT - 1 : COLUMN_COUNT;

  if (courtDates.length === 0) {
    return (
      <div className="rounded-lg border border-slate-200 p-8 text-center dark:border-slate-800">
        <p className="text-sm text-slate-500 dark:text-slate-400">
          No court dates found for this period.
        </p>
      </div>
    );
  }

  return (
    <div className="overflow-x-auto" data-testid="court-date-list">
      <table className="w-full">
        <thead>
          <tr className="border-b border-slate-200 dark:border-slate-800">
            <th className="px-4 py-3 text-left">
              <Button
                variant="ghost"
                size="sm"
                onClick={() => toggleSort("scheduledDate")}
                className="h-auto p-0 text-xs font-medium tracking-wide text-slate-600 uppercase hover:text-slate-900 dark:text-slate-400"
              >
                Date <ArrowUpDown className="ml-1 size-3" />
              </Button>
            </th>
            <th className="px-4 py-3 text-left text-xs font-medium tracking-wide text-slate-600 uppercase dark:text-slate-400">
              Time
            </th>
            <th className="px-4 py-3 text-left text-xs font-medium tracking-wide text-slate-600 uppercase dark:text-slate-400">
              Type
            </th>
            <th className="px-4 py-3 text-left">
              <Button
                variant="ghost"
                size="sm"
                onClick={() => toggleSort("courtName")}
                className="h-auto p-0 text-xs font-medium tracking-wide text-slate-600 uppercase hover:text-slate-900 dark:text-slate-400"
              >
                Court <ArrowUpDown className="ml-1 size-3" />
              </Button>
            </th>
            <th className="px-4 py-3 text-left text-xs font-medium tracking-wide text-slate-600 uppercase dark:text-slate-400">
              Matter
            </th>
            <th className="px-4 py-3 text-left text-xs font-medium tracking-wide text-slate-600 uppercase dark:text-slate-400">
              Client
            </th>
            <th className="px-2 py-3 text-left">
              <Button
                variant="ghost"
                size="sm"
                onClick={() => toggleSort("status")}
                className="h-auto p-0 text-xs font-medium tracking-wide text-slate-600 uppercase hover:text-slate-900 dark:text-slate-400"
              >
                Status <ArrowUpDown className="ml-1 size-3" />
              </Button>
            </th>
            {!readOnly && (
              <th className="px-4 py-3 text-right text-xs font-medium tracking-wide text-slate-600 uppercase dark:text-slate-400">
                Actions
              </th>
            )}
          </tr>
        </thead>
        {sorted.map((cd) => {
          const actions = canTransition(cd.status, cd.statusBeforeOutcome);
          const hasActions = Object.values(actions).some(Boolean);
          const recorded = recordedOutcome(cd);

          // One <tbody> per court date: the row and its outcome line share one border and hover.
          return (
            <tbody
              key={cd.id}
              className={cn(
                "group cursor-pointer border-b border-slate-100 transition-colors last:border-0 hover:bg-slate-50 dark:border-slate-800/50 dark:hover:bg-slate-900/50"
              )}
              onClick={() => onSelect(cd)}
            >
              <tr>
                <td className="px-4 py-3 font-mono text-sm text-slate-600 dark:text-slate-400">
                  {cd.scheduledDate}
                </td>
                <td className="px-4 py-3 text-sm text-slate-600 dark:text-slate-400">
                  {cd.scheduledTime ?? "\u2014"}
                </td>
                <td className="px-4 py-3">
                  <Badge variant="outline">{dateTypeLabel(cd.dateType)}</Badge>
                </td>
                <td className="px-4 py-3 text-sm text-slate-700 dark:text-slate-300">
                  {cd.courtName}
                </td>
                <td className="px-4 py-3 text-sm font-medium text-slate-950 dark:text-slate-50">
                  {cd.matterName}
                </td>
                <td className="px-4 py-3 text-sm text-slate-700 dark:text-slate-300">
                  {cd.clientName}
                </td>
                <td className="px-2 py-3">
                  <CourtDateStatusBadge status={cd.status} />
                </td>
                {!readOnly && (
                  <td className="px-4 py-3 text-right">
                    {hasActions && (
                      <DropdownMenu>
                        <DropdownMenuTrigger asChild>
                          <Button
                            variant="ghost"
                            size="sm"
                            className="size-8 p-0"
                            onClick={(e) => e.stopPropagation()}
                          >
                            <MoreHorizontal className="size-4" />
                            <span className="sr-only">Actions</span>
                          </Button>
                        </DropdownMenuTrigger>
                        <DropdownMenuContent align="end">
                          {actions.canEdit && (
                            <DropdownMenuItem
                              onClick={(e) => {
                                e.stopPropagation();
                                onEdit(cd);
                              }}
                            >
                              Edit
                            </DropdownMenuItem>
                          )}
                          {actions.canPostpone && (
                            <DropdownMenuItem
                              onClick={(e) => {
                                e.stopPropagation();
                                onPostpone(cd);
                              }}
                            >
                              Postpone
                            </DropdownMenuItem>
                          )}
                          {actions.canCancel && (
                            <DropdownMenuItem
                              onClick={(e) => {
                                e.stopPropagation();
                                onCancel(cd);
                              }}
                            >
                              Cancel
                            </DropdownMenuItem>
                          )}
                          {actions.canOutcome && (
                            <DropdownMenuItem
                              onClick={(e) => {
                                e.stopPropagation();
                                onRecordOutcome(cd);
                              }}
                            >
                              Record Outcome
                            </DropdownMenuItem>
                          )}
                          {actions.canEditOutcome && (
                            <DropdownMenuItem
                              onClick={(e) => {
                                e.stopPropagation();
                                onEditOutcome(cd);
                              }}
                            >
                              Edit Outcome
                            </DropdownMenuItem>
                          )}
                          {actions.canReopen && (
                            <DropdownMenuItem
                              onClick={(e) => {
                                e.stopPropagation();
                                onReopen(cd);
                              }}
                            >
                              Reopen
                            </DropdownMenuItem>
                          )}
                        </DropdownMenuContent>
                      </DropdownMenu>
                    )}
                  </td>
                )}
              </tr>
              {recorded && (
                <tr>
                  <td colSpan={columnCount} className="px-4 pt-0 pb-3">
                    <p
                      data-testid={`court-date-outcome-${cd.id}`}
                      className="max-w-prose text-sm wrap-anywhere whitespace-pre-line text-slate-600 dark:text-slate-400"
                    >
                      <span className="font-medium text-slate-700 dark:text-slate-300">
                        {recorded.label}:
                      </span>{" "}
                      {recorded.text}
                    </p>
                  </td>
                </tr>
              )}
            </tbody>
          );
        })}
      </table>
    </div>
  );
}
