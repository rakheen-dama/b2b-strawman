import { describe, expect, it } from "vitest";
import {
  lastDayOfMonth,
  lastMonthEnd,
  latestMonthEnd,
  monthEndOrNull,
} from "@/lib/trust/month-end";

// Phase 95 683A: the month ends of "Trust creditors, all accounts".

describe("month ends (683A)", () => {
  it.each([
    ["2026-01", "2026-01-31"],
    ["2026-02", "2026-02-28"],
    ["2028-02", "2028-02-29"],
    ["2026-04", "2026-04-30"],
    ["2026-12", "2026-12-31"],
  ])("the last day of %s is %s", (month, day) => {
    expect(lastDayOfMonth(month)).toBe(day);
  });

  it.each([
    ["2026-12-02", "2026-11-30"],
    ["2026-01-15", "2025-12-31"],
    ["2026-03-31", "2026-02-28"],
  ])("the month end before %s is %s", (today, end) => {
    expect(lastMonthEnd(today)).toBe(end);
  });

  it.each([
    ["2026-03-31", "2026-03-31"],
    ["2026-11-30", "2026-11-30"],
    ["2026-12-31", null], // after today
    ["2026-03-15", null], // not a month end
    ["2026-02-30", null], // not a date
    ["2026-00-31", null], // no month 00
    ["2025-13-31", null], // no month 13
    ["31/03/2026", null],
    ["nonsense", null],
    ["", null],
    [undefined, null],
  ])("monthEndOrNull(%s) on 2026-12-02 is %s", (value, expected) => {
    expect(monthEndOrNull(value, "2026-12-02")).toBe(expected);
  });

  it("today's own month end is allowed on that day", () => {
    expect(monthEndOrNull("2026-11-30", "2026-11-30")).toBe("2026-11-30");
  });

  it.each([
    ["2026-11-30", "2026-11-30"], // a month end: today's own
    ["2026-12-31", "2026-12-31"],
    ["2028-02-29", "2028-02-29"],
    ["2026-11-29", "2026-10-31"], // otherwise the month end before
    ["2026-12-02", "2026-11-30"],
    ["2026-01-15", "2025-12-31"],
  ])("the latest month end on %s is %s", (today, end) => {
    expect(latestMonthEnd(today)).toBe(end);
  });
});
