"use client";

import { useMemo } from "react";
import { DataTable } from "@/components/data-table/data-table";
import { DateCell, EmptyCell, MoneyCell } from "@/components/data-table/cells";
import { defineColumns } from "@/components/data-table/define-columns";
import { formatDateTime } from "@/lib/format";
import type { FirmCreditorAfterLockEntry } from "@/lib/types";

interface FirmCreditorListAfterLockTableProps {
  /** `afterLock`, passed through untouched; the page shows the table only when there are rows. */
  entries: FirmCreditorAfterLockEntry[];
  currency: string;
  /** Account id → `trustAccountLabel`; plain data across the server/client boundary. */
  accountLabels: Record<string, string>;
}

const getEntryRowId = (entry: FirmCreditorAfterLockEntry) => entry.transactionId;
const entryRowTestId = (entry: FirmCreditorAfterLockEntry) =>
  `firm-after-lock-entry-${entry.transactionId}`;

/**
 * "Trust creditors, all accounts" (683A): the entries dated on or before the month end and made
 * after an account's list was locked — the monthly list's after-lock table (650A) with the account.
 * `DataTable`, client mode, no pager.
 */
export function FirmCreditorListAfterLockTable({
  entries,
  currency,
  accountLabels,
}: FirmCreditorListAfterLockTableProps) {
  const columns = useMemo(
    () =>
      defineColumns<FirmCreditorAfterLockEntry>([
        {
          id: "account",
          meta: { label: "Account", cellClassName: "whitespace-normal" },
          cell: ({ row }) => accountLabels[row.original.trustAccountId] ?? <EmptyCell />,
        },
        {
          id: "transactionDate",
          meta: { label: "Date" },
          cell: ({ row }) => <DateCell value={row.original.transactionDate} kind="local" />,
        },
        {
          id: "postedAt",
          meta: { label: "Entered" },
          cell: ({ row }) => <span>{formatDateTime(row.original.postedAt)}</span>,
        },
        {
          id: "type",
          meta: { label: "Type", cellClassName: "text-foreground whitespace-normal" },
          cell: ({ row }) => row.original.typeLabel,
        },
        {
          id: "client",
          meta: { label: "Client", cellClassName: "whitespace-normal" },
          cell: ({ row }) => row.original.clientName ?? <EmptyCell />,
        },
        {
          id: "reference",
          meta: { label: "Reference", cellClassName: "whitespace-normal [overflow-wrap:anywhere]" },
          cell: ({ row }) => row.original.reference ?? <EmptyCell />,
        },
        {
          id: "cashbookEffect",
          meta: { label: "Cashbook", align: "end" },
          cell: ({ row }) => <MoneyCell amount={row.original.cashbookEffect} currency={currency} />,
        },
      ]),
    [accountLabels, currency]
  );

  return (
    <DataTable
      columns={columns}
      data={entries}
      getRowId={getEntryRowId}
      rowTestId={entryRowTestId}
      pageSize={null}
      columnVisibility={false}
      stickyHeader={false}
      frame={false}
      empty={null}
      caption="Entered after a list was locked"
      tableTestId="firm-creditor-after-lock"
    />
  );
}
