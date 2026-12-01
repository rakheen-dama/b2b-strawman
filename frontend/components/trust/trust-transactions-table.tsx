"use client";

import { useMemo, type ReactNode } from "react";
import { Badge } from "@b2mash/ui/badge";
import { DataTable, type DataTableToolbarSlots } from "@/components/data-table/data-table";
import { DateCell } from "@/components/data-table/cells";
import {
  defineColumns,
  type DataTableColumn,
  type DataTableLinkPagination,
} from "@/components/data-table/define-columns";
import {
  REGISTER_TYPE_META,
  RegisterType,
  STICKY_ACTIONS_CLASS,
  TrustAmount,
  TrustReference,
  TrustStatusBadge,
  referenceMeta,
} from "@/components/trust/trust-cells";
import { cn } from "@/lib/utils";
import type { TrustTransaction } from "@/lib/types";

interface TrustTransactionsTableProps {
  /** The rows the server page sent, passed through untouched (data identity = navigation). */
  rows: TrustTransaction[];
  currency: string;
  /** Pre-rendered by the server page (the dashboard: "No transactions recorded yet"). */
  empty: ReactNode;
  // ── Phase 91 667A, additive. Function-valued props come only from a "use client" wrapper
  //    (`TransactionsDataTable`); the dashboard passes none of them and renders as before. ──
  /** Appends the "Actions" column (last, sticky right). Absent → no column (the dashboard). */
  actions?: (row: TrustTransaction) => ReactNode;
  /** Server paging (ADR-395). Absent → every row, no pager (the dashboard). */
  pagination?: DataTableLinkPagination;
  /** Per-row `<tr>` testid (e.g. `transaction-row-<id>`). Absent → none (the dashboard). */
  rowTestId?: (row: TrustTransaction) => string;
  /** Pre-rendered toolbar slots (the transactions page's filters). */
  toolbar?: DataTableToolbarSlots;
  /** Visually hidden caption; default "Recent trust transactions" (the dashboard). */
  caption?: string;
  /**
   * `"register"` = the Trust › Transactions layout: the Type badge wraps (`rounded-md`,
   * `transaction-type-<id>`) over a 10rem column floor with the "where the money goes" line for
   * `DESCRIBED_TYPES`; Status adds "1 of 2 approvals"; Reference gets a 6rem floor (K-10, K-90,
   * F-667A-A4).
   * Default `"recent"` = the dashboard, unchanged.
   */
  variant?: "recent" | "register";
}

const getTransactionRowId = (row: TrustTransaction) => row.id;

/**
 * Trust transactions on `DataTable`: the dashboard's "Recent Transactions" (Phase 90 643A) and,
 * through `TransactionsDataTable` with `variant="register"`, the Trust › Transactions list (Phase
 * 91 667A). Column order Date, Reference, Type, Amount, Status (+ Actions) is unchanged. Type and
 * direction arrive on the row (Phase 92 646E): money in = success token + down-left arrow, money
 * out (REFUND included, G88-F23) = foreground + up-right arrow, NEUTRAL = foreground, no arrow;
 * `data-direction` states it for tests.
 */
export function TrustTransactionsTable({
  rows,
  currency,
  empty,
  actions,
  pagination,
  rowTestId,
  toolbar,
  caption = "Recent trust transactions",
  variant = "recent",
}: TrustTransactionsTableProps) {
  const register = variant === "register";

  // Memoised: flexRender renders each cell function as a component, so a new column array would
  // remount every cell on each re-render.
  const columns = useMemo(() => {
    const base: DataTableColumn<TrustTransaction>[] = defineColumns<TrustTransaction>([
      {
        id: "transactionDate",
        meta: { label: "Date" },
        cell: ({ row }) => <DateCell value={row.original.transactionDate} kind="local" />,
      },
      {
        id: "reference",
        meta: referenceMeta(register),
        cell: ({ row }) => <TrustReference reference={row.original.reference} />,
      },
      {
        id: "type",
        meta: register ? REGISTER_TYPE_META : { label: "Type" },
        cell: ({ row }) =>
          register ? (
            <RegisterType transaction={row.original} />
          ) : (
            <Badge variant="neutral">{row.original.typeLabel}</Badge>
          ),
      },
      {
        id: "amount",
        meta: { label: "Amount", align: "end" },
        cell: ({ row }) => (
          <TrustAmount
            amount={row.original.amount}
            direction={row.original.direction}
            currency={currency}
          />
        ),
      },
      {
        id: "status",
        meta: { label: "Status" },
        cell: ({ row }) => {
          const badge = <TrustStatusBadge status={row.original.status} />;
          if (!register) return badge;
          return (
            <>
              {badge}
              {/* LZKC-016: a dual-mode first approval keeps status AWAITING_APPROVAL — surface
                  the progress. */}
              {row.original.status === "AWAITING_APPROVAL" && row.original.approvedBy && (
                <span
                  className="text-muted-foreground mt-1 block text-xs"
                  data-testid={`approval-progress-${row.original.id}`}
                >
                  1 of 2 approvals
                </span>
              )}
            </>
          );
        },
      },
    ]);
    if (!actions) return base;
    return [
      ...base,
      {
        id: "actions",
        enableHiding: false,
        meta: {
          label: "Actions",
          headerClassName: STICKY_ACTIONS_CLASS,
          cellClassName: cn(STICKY_ACTIONS_CLASS, "whitespace-normal"),
        },
        cell: ({ row }) => actions(row.original),
      },
    ] satisfies DataTableColumn<TrustTransaction>[];
  }, [currency, register, actions]);

  const shared = {
    columns,
    data: rows,
    getRowId: getTransactionRowId,
    rowTestId,
    toolbar,
    columnVisibility: false,
    stickyHeader: false,
    frame: false,
    empty,
    caption,
    tableTestId: "transactions-table",
  };

  return pagination ? (
    <DataTable {...shared} pagination={pagination} />
  ) : (
    <DataTable {...shared} pageSize={null} />
  );
}
