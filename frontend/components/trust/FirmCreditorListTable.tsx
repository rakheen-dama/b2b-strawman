"use client";

import { useMemo, type ReactNode } from "react";
import { EmptyCell, MoneyCell } from "@/components/data-table/cells";
import { DataTable } from "@/components/data-table/data-table";
import { defineColumns } from "@/components/data-table/define-columns";
import { formatLocalDate } from "@/lib/format";
import { buildPageHref } from "@/lib/page-href";
import { CREDITOR_LINE_KIND_LABELS, type FirmCreditorRow } from "@/lib/types";

interface FirmCreditorListTableProps {
  /** One page of `rows.content`, passed through untouched. */
  rows: FirmCreditorRow[];
  currency: string;
  /** Account id → `trustAccountLabel`; plain data across the server/client boundary. */
  accountLabels: Record<string, string>;
  /** Pre-rendered, shown instead of the table. */
  empty: ReactNode;
  /** Server paging (ADR-395). */
  pager: { pageIndex: number; pageCount: number; basePath: string; query: Record<string, string> };
  caption: string;
}

const PROSE = { cellClassName: "whitespace-normal wrap-anywhere", minWidth: "6rem" };

/** A row with its key: a person by client; any other line by its place on the page. */
interface KeyedRow {
  key: string;
  row: FirmCreditorRow;
}

const getRowId = (keyed: KeyedRow) => keyed.key;
const rowTestId = (keyed: KeyedRow) => `firm-creditor-row-${keyed.key}`;

/** As the monthly list names a creditor (650A): an unidentified deposit by its bank description. */
function creditorName(row: FirmCreditorRow): string {
  if (row.kind === "UNIDENTIFIED") {
    return `${row.bankDescription ?? "Unidentified deposit"}${
      row.receivedDate ? ` · received ${formatLocalDate(row.receivedDate)}` : ""
    }`;
  }
  return row.name ?? CREDITOR_LINE_KIND_LABELS[row.kind];
}

/**
 * "Trust creditors, all accounts" (Phase 95 683A, ADR-408): one page of the firm-wide Rule 54.15
 * rows on `DataTable` (server paging). A person is one row over every account: a person on several
 * accounts names their number instead of one account.
 */
export function FirmCreditorListTable({
  rows,
  currency,
  accountLabels,
  empty,
  pager,
  caption,
}: FirmCreditorListTableProps) {
  const columns = useMemo(
    () =>
      defineColumns<KeyedRow>([
        {
          id: "name",
          meta: { label: "Trust creditor", ...PROSE },
          cell: ({ row }) => (
            <span className="text-foreground font-medium">{creditorName(row.original.row)}</span>
          ),
        },
        {
          id: "kind",
          meta: { label: "Kind", cellClassName: "whitespace-normal" },
          cell: ({ row }) => CREDITOR_LINE_KIND_LABELS[row.original.row.kind],
        },
        {
          id: "account",
          meta: { label: "Account", ...PROSE },
          cell: ({ row }) => {
            const { trustAccountId, accountCount } = row.original.row;
            if (trustAccountId) return accountLabels[trustAccountId] ?? <EmptyCell />;
            return accountCount > 1 ? `${accountCount} accounts` : <EmptyCell />;
          },
        },
        {
          id: "generalBalance",
          meta: { label: "General balance", align: "end" },
          cell: ({ row }) =>
            row.original.row.kind === "CLIENT" ? (
              <MoneyCell amount={row.original.row.generalBalance} currency={currency} />
            ) : (
              <EmptyCell />
            ),
        },
        {
          id: "investedBalance",
          meta: { label: "Invested (section 86(4))", align: "end" },
          cell: ({ row }) =>
            row.original.row.kind === "CLIENT" ? (
              <MoneyCell amount={row.original.row.investedBalance} currency={currency} />
            ) : (
              <EmptyCell />
            ),
        },
        {
          id: "total",
          meta: { label: "Total held in trust", align: "end" },
          cell: ({ row }) => <MoneyCell amount={row.original.row.total} currency={currency} />,
        },
      ]),
    [accountLabels, currency]
  );
  const data = useMemo(
    () =>
      rows.map((row, index) => ({
        key: row.clientId ?? `${row.kind}-${row.trustAccountId ?? "firm"}-${index}`,
        row,
      })),
    [rows]
  );

  return (
    <DataTable
      columns={columns}
      data={data}
      getRowId={getRowId}
      rowTestId={rowTestId}
      columnVisibility={false}
      stickyHeader={false}
      frame={false}
      empty={empty}
      caption={caption}
      tableTestId="firm-creditor-rows"
      pagination={{
        pageIndex: pager.pageIndex,
        pageCount: pager.pageCount,
        hrefFor: (index) => buildPageHref(pager.basePath, pager.query, index),
      }}
    />
  );
}
