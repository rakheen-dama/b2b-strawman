import { AlertTriangle, Info } from "lucide-react";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { formatCurrency } from "@/lib/format";
import type { FirmMonthlyListLatePosition } from "@/lib/types";

/**
 * RG-b (founder 2026-12-05, P-1 reversed): a stored firm-wide list with late entries — the
 * position with them counted (the same four lines as the comparison, X3's words) and the API's
 * sentence beside it: the timing sentence, or, when that position is a deficit, a plain warning
 * that it may be a shortfall to report (rule 54.14.10). Server component.
 */
export function FirmCreditorListLatePosition({
  position,
  currency,
}: {
  position: FirmMonthlyListLatePosition;
  currency: string;
}) {
  const { comparison } = position;
  const rows: [string, number][] = [
    ["Trust creditors", comparison.creditorTotal],
    ["Trust banking accounts", comparison.bankTotal],
    ["Investment accounts", comparison.investmentAccountTotal],
    ["Difference", comparison.difference],
  ];
  return (
    <div className="space-y-3" data-testid="firm-list-late-position">
      <h3 className="text-foreground text-sm font-medium">With the late entries counted</h3>
      <dl className="divide-border divide-y text-sm">
        {rows.map(([label, amount]) => (
          <div key={label} className="flex items-center justify-between gap-4 py-2">
            <dt
              className={
                label === "Difference" ? "text-foreground font-medium" : "text-muted-foreground"
              }
            >
              {label}
            </dt>
            <dd className="text-foreground font-mono tabular-nums">
              {formatCurrency(amount, currency)}
            </dd>
          </div>
        ))}
      </dl>
      {position.possibleShortfall ? (
        <Alert variant="warning" data-testid="firm-list-late-note">
          <AlertTriangle />
          <AlertDescription>{position.note}</AlertDescription>
        </Alert>
      ) : (
        <p
          className="text-muted-foreground flex items-start gap-1.5 text-sm"
          data-testid="firm-list-late-note"
        >
          <Info className="mt-0.5 size-3.5 shrink-0" aria-hidden="true" />
          {position.note}
        </p>
      )}
    </div>
  );
}
