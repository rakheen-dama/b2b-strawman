/**
 * Month ends for "Trust creditors, all accounts" (683A): the list is as at a month end, never in
 * the future. Dates are ISO `yyyy-MM-dd` strings (SA calendar dates), compared as text.
 */

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** The last day of the month `yyyy-MM` as `yyyy-MM-dd`. */
export function lastDayOfMonth(month: string): string {
  const [year, monthNumber] = month.split("-").map(Number);
  // Day 0 of the next month is the last day of this one (UTC: no time zone shift)
  const day = new Date(Date.UTC(year, monthNumber, 0)).getUTCDate();
  return `${month}-${String(day).padStart(2, "0")}`;
}

/** The month end before `today` (`yyyy-MM-dd`): the server's default period end. */
export function lastMonthEnd(today: string): string {
  const [year, monthNumber] = today.split("-").map(Number);
  const previous =
    monthNumber === 1 ? `${year - 1}-12` : `${year}-${String(monthNumber - 1).padStart(2, "0")}`;
  return lastDayOfMonth(previous);
}

/**
 * `value` when it is an ISO date, the last day of its month and not after `today`; otherwise null
 * (the page then asks for the server's default rather than send a value it would refuse).
 */
export function monthEndOrNull(value: string | null | undefined, today: string): string | null {
  if (!value || !ISO_DATE.test(value)) return null;
  if (lastDayOfMonth(value.slice(0, 7)) !== value) return null;
  return value <= today ? value : null;
}
