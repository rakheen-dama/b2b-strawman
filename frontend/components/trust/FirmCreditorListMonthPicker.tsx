"use client";

import { usePathname, useRouter } from "next/navigation";
import { Input } from "@b2mash/ui/input";
import { lastDayOfMonth } from "@/lib/trust/month-end";

/**
 * "Trust creditors, all accounts" (683A): the month end in view (`YYYY-MM`), up to `max` (the last
 * month end's month). Choosing a month opens the list as at its last day, from the first page.
 */
export function FirmCreditorListMonthPicker({ value, max }: { value: string; max: string }) {
  const router = useRouter();
  const pathname = usePathname();
  return (
    <Input
      type="month"
      aria-label="Month end"
      className="w-44"
      value={value}
      max={max}
      data-testid="firm-creditor-month-picker"
      onChange={(event) => {
        const month = event.target.value;
        if (!/^\d{4}-\d{2}$/.test(month) || month > max) return;
        router.replace(`${pathname}?periodEnd=${lastDayOfMonth(month)}`);
      }}
    />
  );
}
