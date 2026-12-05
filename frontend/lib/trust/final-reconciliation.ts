import { todayInSA } from "@b2mash/shared/date";

/**
 * RG-a (founder 2026-12-05, Option 1; supersedes D-45 for reconciliation only): a closed trust
 * account may still reconcile its months up to the one it closed in whose list is not locked yet —
 * its final reconciliation. The months come from the server (`FinalReconciliation.months`, month
 * ends "YYYY-MM-DD", oldest first); a month that has not ended is offered from its last day.
 */

/** "2026-03-31" → "March 2026" (the month a list locks for). */
export function monthYear(yyyyMmDd: string): string {
  const [year, month] = yyyyMmDd.split("-").map(Number);
  if (!year || !month) return "";
  return new Date(year, month - 1, 1).toLocaleDateString("en-ZA", {
    month: "long",
    year: "numeric",
  });
}

/** "March 2026", "February 2026 and March 2026", "January 2026, February 2026 and March 2026". */
export function monthList(monthEnds: readonly string[]): string {
  const names = monthEnds.map(monthYear);
  if (names.length <= 1) return names.join("");
  return `${names.slice(0, -1).join(", ")} and ${names[names.length - 1]}`;
}

/** Whether the month ending on `monthEnd` can be reconciled today (it ends today or has ended). */
export function hasEnded(monthEnd: string, today: string = todayInSA()): boolean {
  return monthEnd <= today;
}
