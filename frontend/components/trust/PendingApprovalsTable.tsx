"use client";

import { useMemo, type ReactNode } from "react";
import Link from "next/link";
import { Badge } from "@b2mash/ui/badge";
import { DateCell, EmptyCell } from "@/components/data-table/cells";
import { DataTable } from "@/components/data-table/data-table";
import { defineColumns, type DataTableColumn } from "@/components/data-table/define-columns";
import { ApprovalBadge, SECOND_APPROVER_REASON } from "@/components/trust/approval-badge";
import {
  REGISTER_TYPE_META,
  RegisterType,
  STICKY_ACTIONS_CLASS,
  TrustAmount,
  TrustReference,
  referenceMeta,
} from "@/components/trust/trust-cells";
import { buildPageHref } from "@/lib/page-href";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { trustHref } from "@/lib/trust/trust-href";
import { cn } from "@/lib/utils";
import type { PendingApproval } from "@/lib/types/trust";

interface PendingApprovalsTableProps {
  rows: PendingApproval[];
  currency: string;
  slug: string;
  /** APPROVE_TRUST_PAYMENT: without it there is no Actions column (the server re-checks). */
  canApprove: boolean;
  /** The viewer's member id; "" when unresolved, and then only the server refuses. */
  currentMemberId: string;
  /** Pre-rendered, shown instead of the table. */
  empty: ReactNode;
  /** Server paging (the page). Absent → every row, no pager (the dashboard's panel). */
  pager?: { pageIndex: number; pageCount: number; basePath: string; query: Record<string, string> };
}

/**
 * Prose wraps (the kit cell is nowrap), over a floor that keeps it readable. The floors are low, so
 * that the ten columns fit the 918 px frame of a 1280 window: Amount must never end up under the
 * sticky Actions column, where R 250 000,00 read "R 2" beside Approve (680A OBS F-1).
 */
const PROSE = { cellClassName: "whitespace-normal wrap-anywhere", minWidth: "5rem" };

/** Below a 62rem frame (1280 and narrower) the cells stand closer (F-1). */
const COMPACT_CLASS = "@max-[62rem]:[&_td]:px-1 @max-[62rem]:[&_th]:px-1";

/**
 * Sticky, except on the frames where the column would lie over a part of Amount at rest (F-1). On
 * narrower ones Amount is past the edge; on wider ones it is clear of the column.
 */
const ACTIONS_CLASS = cn(STICKY_ACTIONS_CLASS, "@min-[36rem]:@max-[49rem]:static");

/** The buttons stack and "Approved by you" wraps, so the column stays narrow (F-1). */
const ACTION_BUTTONS_CLASS =
  "max-w-52 [&>div]:flex-wrap [&_button]:h-auto [&_button]:min-h-8 [&_button]:shrink [&_button]:py-1 [&_button]:whitespace-normal @max-[62rem]:[&_button]:gap-0 @max-[62rem]:[&_button]:px-2 @max-[62rem]:[&_button]:text-xs";

const getRowId = (row: PendingApproval) => row.transaction.id;
const rowTestId = (row: PendingApproval) => `pending-approval-row-${row.transaction.id}`;

/** A first approval counts in dual mode only: the account may have left it since (A-3). */
function firstApproverOf(row: PendingApproval): string | null {
  return row.approvalMode === "DUAL" ? row.firstApprovedBy : null;
}

/** Why the viewer may not approve the row; the server enforces the same rules. Never for Reject. */
function approveDisabledReason(row: PendingApproval, me: string): string | undefined {
  if (row.account.status === "CLOSED") return "Trust account is closed";
  if (!me) return undefined;
  if (firstApproverOf(row) === me) return SECOND_APPROVER_REASON;
  if (row.approvalMode === "SINGLE" && row.transaction.recordedBy === me) {
    return "A different member must approve this transaction.";
  }
  return undefined;
}

/**
 * What awaits approval on any trust account (Phase 95 680A, §20.4.3, ADR-406): the approvals page
 * and the dashboard's panel. Approve and Reject are `ApprovalBadge`'s, on the row's own account.
 */
export function PendingApprovalsTable({
  rows,
  currency,
  slug,
  canApprove,
  currentMemberId,
  empty,
  pager,
}: PendingApprovalsTableProps) {
  // Memoised: a new column array would remount every cell and close an open reject dialog
  const columns = useMemo(() => {
    const base: DataTableColumn<PendingApproval>[] = defineColumns<PendingApproval>([
      {
        id: "transactionDate",
        meta: { label: "Date", cellClassName: "whitespace-normal", minWidth: "3.75rem" },
        cell: ({ row }) => (
          <DateCell value={row.original.transaction.transactionDate} kind="local" />
        ),
      },
      {
        id: "account",
        meta: { label: "Account", ...PROSE, minWidth: "6rem" },
        cell: ({ row }) => (
          <span className="inline-flex flex-wrap items-center gap-1.5">
            <span className="min-w-0">{trustAccountLabel(row.original.account)}</span>
            {row.original.account.status === "CLOSED" && <Badge variant="neutral">Closed</Badge>}
          </span>
        ),
      },
      {
        id: "type",
        meta: { ...REGISTER_TYPE_META, minWidth: "6rem" },
        cell: ({ row }) => <RegisterType transaction={row.original.transaction} />,
      },
      {
        id: "client",
        meta: { label: "Client", ...PROSE },
        cell: ({ row }) => row.original.clientName ?? <EmptyCell />,
      },
      {
        id: "matter",
        meta: { label: "Matter", ...PROSE },
        cell: ({ row }) => row.original.matterName ?? <EmptyCell />,
      },
      {
        id: "reference",
        meta: { ...referenceMeta(true), minWidth: "5rem" },
        cell: ({ row }) => (
          <Link
            href={trustHref(slug, "transactions", row.original.account.id, {
              status: "AWAITING_APPROVAL",
            })}
            className="focus-visible:ring-ring rounded-sm underline-offset-2 outline-none hover:underline focus-visible:ring-2"
          >
            <TrustReference reference={row.original.transaction.reference} />
          </Link>
        ),
      },
      {
        id: "amount",
        meta: { label: "Amount", align: "end" },
        cell: ({ row }) => (
          <TrustAmount
            amount={row.original.transaction.amount}
            direction={row.original.transaction.direction}
            currency={currency}
          />
        ),
      },
      {
        id: "recordedBy",
        meta: { label: "Recorded by", ...PROSE, headerClassName: "whitespace-normal" },
        cell: ({ row }) => row.original.recordedByName || <EmptyCell />,
      },
      {
        id: "approval",
        meta: { label: "Approval", cellClassName: "whitespace-normal", minWidth: "5rem" },
        cell: ({ row }) => (
          <Badge variant="warning" className="shrink rounded-md whitespace-normal">
            {firstApproverOf(row.original) ? "Needs a second approval" : "Needs approval"}
          </Badge>
        ),
      },
    ]);
    if (!canApprove) return base;
    return [
      ...base,
      {
        id: "actions",
        enableHiding: false,
        meta: {
          label: "Actions",
          headerClassName: ACTIONS_CLASS,
          cellClassName: cn(ACTIONS_CLASS, "whitespace-normal"),
        },
        cell: ({ row }) => (
          <div
            className={ACTION_BUTTONS_CLASS}
            data-testid={`approval-actions-${row.original.transaction.id}`}
          >
            <ApprovalBadge
              transactionId={row.original.transaction.id}
              status={row.original.transaction.status}
              firstApprovedBy={firstApproverOf(row.original)}
              currentMemberId={currentMemberId}
              approveDisabledReason={approveDisabledReason(row.original, currentMemberId)}
              refusals="toast"
            />
          </div>
        ),
      },
    ] satisfies DataTableColumn<PendingApproval>[];
  }, [canApprove, currency, currentMemberId, slug]);

  const shared = {
    columns,
    data: rows,
    getRowId,
    rowTestId,
    columnVisibility: false,
    stickyHeader: false,
    frame: false,
    empty,
    caption: "Awaiting approval",
    tableTestId: "pending-approvals-table",
  };

  return (
    <div className={COMPACT_CLASS}>
      {pager ? (
        <DataTable
          {...shared}
          pagination={{
            pageIndex: pager.pageIndex,
            pageCount: pager.pageCount,
            hrefFor: (index) => buildPageHref(pager.basePath, pager.query, index),
          }}
        />
      ) : (
        <DataTable {...shared} pageSize={null} />
      )}
    </div>
  );
}
