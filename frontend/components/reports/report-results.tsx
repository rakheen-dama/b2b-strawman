"use client";

import { cn } from "@/lib/utils";
import { Card, CardContent } from "@b2mash/ui/card";
import {
  Table,
  TableHeader,
  TableBody,
  TableHead,
  TableRow,
  TableCell,
} from "@/components/ui/table";
import { Button } from "@b2mash/ui/button";
import { Skeleton } from "@b2mash/ui/skeleton";
import { ChevronLeft, ChevronRight } from "lucide-react";
import { formatCurrency, formatLocalDate } from "@/lib/format";
import type { ReportExecutionResponse, ColumnDefinition } from "@/lib/api/reports";

interface ReportResultsProps {
  response: ReportExecutionResponse | null;
  isLoading: boolean;
  onPageChange: (page: number) => void;
}

function formatLabel(key: string): string {
  return key.replace(/([a-z])([A-Z])/g, "$1 $2").replace(/^./, (c) => c.toUpperCase());
}

function formatCellValue(value: unknown, column: ColumnDefinition): string {
  if (value == null) {
    return "\u2014";
  }

  switch (column.type) {
    case "currency":
      return formatCurrency(Number(value));
    case "decimal":
      return Number(value).toFixed(2);
    case "integer":
      return String(value);
    case "date":
      return String(value);
    default:
      return String(value);
  }
}

// Summary values carry no column type, so money is recognised by its key (G89-F18): balances,
// totals, receipts, shares… and the trust position's ledgers (cashbook, client ledgers, the
// creditor and deposit lines, the difference — 650C) — but never counts, hours, days or rates.
// A key ending in "Net" (afterLockNet) is a net amount too (F-650C-OBS-5). The take-on's
// brought-forward figure (broughtForward, 657D) is money.
const MONEY_SUMMARY_KEY =
  /(amount|balance|total|receipts|payments|movement|principal|interest|share|fees|revenue|cost|billed|outstanding|owing|cashbook|ledger|creditor|deposit|interaccount|nonclient|difference|forward$|net$)/i;

// 657D (§17.3.15): the Receipts & Payments footnote under a report that carries the take-on's
// brought-forward line — printed under the table, never a stat card.
const FOOTNOTE_SUMMARY_KEY = "broughtForwardNote";
// A whole value that is an ISO date ("2026-09-30": period ends, as-at dates) reads as a date
// (F-650C-OBS-4); a sentence that merely contains one is left alone.
const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;
// "count" but not the "count" inside "account" (interAccount, investmentAccountTotal are money;
// accountCount still ends in a count)
const NON_MONEY_SUMMARY_KEY = /((?<!ac)count|hours|days|minutes|rate|percent)/i;

function formatSummaryValue(key: string, value: unknown): string {
  if (value == null) {
    return "—";
  }
  // A check result (balanced, identityHolds…) reads as a word, never "true" / "false"
  if (typeof value === "boolean") {
    return value ? "Yes" : "No";
  }
  if (
    typeof value === "number" &&
    MONEY_SUMMARY_KEY.test(key) &&
    !NON_MONEY_SUMMARY_KEY.test(key)
  ) {
    return formatCurrency(value);
  }
  if (typeof value === "string" && ISO_DATE.test(value)) {
    return formatLocalDate(value) || value;
  }
  return String(value);
}

// FU-95-7b: the backend's wording (ReportRenderingService.CONFIDENTIAL_NOTICE) on the PDF and CSV
const CONFIDENTIAL_NOTICE =
  "CONFIDENTIAL — contains full trust bank and investment account numbers. Share only with the firm's trust auditor.";

function isNumericType(type: string): boolean {
  return type === "decimal" || type === "currency" || type === "integer";
}

export function ReportResults({ response, isLoading, onPageChange }: ReportResultsProps) {
  if (isLoading && !response) {
    return (
      <div className="space-y-4">
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {Array.from({ length: 4 }).map((_, i) => (
            <Card key={i}>
              <CardContent className="pt-6">
                <Skeleton className="mb-2 h-4 w-20" />
                <Skeleton className="h-8 w-24" />
              </CardContent>
            </Card>
          ))}
        </div>
        <Skeleton className="h-64 w-full" />
      </div>
    );
  }

  if (!response) {
    return null;
  }

  // Nested summary values (e.g. the Section 35 pack's `sections` list) are not stat cards: String()
  // would print "[object Object]" (G89-F18).
  const summaryEntries = Object.entries(response.summary).filter(
    ([key, value]) => key !== FOOTNOTE_SUMMARY_KEY && (value == null || typeof value !== "object")
  );
  const footnote = response.summary[FOOTNOTE_SUMMARY_KEY];
  const { pagination } = response;

  return (
    <div className="space-y-6">
      {/* FU-95-7b: the report prints full trust bank and investment account numbers */}
      {response.confidential === true && (
        <p
          role="note"
          className="rounded-md border border-red-200 bg-red-50 px-3 py-2 text-sm font-medium text-red-700 dark:border-red-900 dark:bg-red-950 dark:text-red-300"
          data-testid="report-confidential-notice"
        >
          {CONFIDENTIAL_NOTICE}
        </p>
      )}

      {/* Summary Cards */}
      {summaryEntries.length > 0 && (
        <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          {summaryEntries.map(([key, value]) => (
            <Card key={key}>
              <CardContent className="pt-6">
                <p className="text-sm text-slate-600 dark:text-slate-400">{formatLabel(key)}</p>
                <p className="mt-1 font-mono text-2xl text-slate-900 tabular-nums dark:text-slate-100">
                  {formatSummaryValue(key, value)}
                </p>
              </CardContent>
            </Card>
          ))}
        </div>
      )}

      {/* Data Table */}
      <Card>
        <CardContent className="pt-6">
          {response.rows.length === 0 ? (
            <p className="py-8 text-center text-sm text-slate-500">
              No data found for the selected parameters.
            </p>
          ) : (
            <>
              <Table>
                <TableHeader>
                  <TableRow>
                    {response.columns.map((col) => (
                      <TableHead
                        key={col.key}
                        className={cn(isNumericType(col.type) && "text-right")}
                      >
                        {col.label}
                      </TableHead>
                    ))}
                  </TableRow>
                </TableHeader>
                <TableBody>
                  {response.rows.map((row, rowIdx) => (
                    <TableRow
                      key={rowIdx}
                      // 657D: the take-on brought-forward line opens the report, not a receipt
                      className={cn(row.broughtForward === true && "font-medium")}
                      data-testid={
                        row.broughtForward === true ? "report-row-brought-forward" : undefined
                      }
                    >
                      {response.columns.map((col) => (
                        <TableCell
                          key={col.key}
                          className={cn(
                            isNumericType(col.type) && "text-right",
                            // G89-F47: long text (e.g. Section 35 "INT-CREDIT-<uuid>…" items)
                            // wraps inside a capped width instead of pushing Amount off-screen
                            col.type === "string" && "max-w-[28rem] wrap-anywhere whitespace-normal"
                          )}
                        >
                          {formatCellValue(row[col.key], col)}
                        </TableCell>
                      ))}
                    </TableRow>
                  ))}
                </TableBody>
              </Table>

              {typeof footnote === "string" && footnote.length > 0 && (
                <p
                  className="mt-3 text-sm text-slate-600 dark:text-slate-400"
                  data-testid="report-footnote-brought-forward"
                >
                  {footnote}
                </p>
              )}

              {/* Pagination */}
              {pagination.totalPages > 0 && (
                <div className="mt-4 flex items-center justify-between border-t border-slate-200 pt-4 dark:border-slate-800">
                  <p className="text-sm text-slate-600 dark:text-slate-400">
                    Page {pagination.page + 1} of {pagination.totalPages}
                  </p>
                  <div className="flex items-center gap-2">
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={pagination.page === 0}
                      onClick={() => onPageChange(pagination.page - 1)}
                    >
                      <ChevronLeft className="mr-1 size-4" />
                      Previous
                    </Button>
                    <Button
                      variant="outline"
                      size="sm"
                      disabled={pagination.page + 1 >= pagination.totalPages}
                      onClick={() => onPageChange(pagination.page + 1)}
                    >
                      Next
                      <ChevronRight className="ml-1 size-4" />
                    </Button>
                  </div>
                </div>
              )}
            </>
          )}
        </CardContent>
      </Card>
    </div>
  );
}
