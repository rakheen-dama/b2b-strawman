import { formatCurrency } from "@/lib/format";
import type { FirmCreditorComparison } from "@/lib/types";

/**
 * "Trust creditors, all accounts" (683A, X3): the firm's trust creditors against its trust banking
 * accounts and investment accounts, and the difference; then the API's notes, as sent. Server
 * component.
 */
export function FirmCreditorListComparison({
  comparison,
  interAccountNote,
  currency,
}: {
  comparison: FirmCreditorComparison;
  interAccountNote: string | null;
  currency: string;
}) {
  const rows: [string, number][] = [
    ["Trust creditors", comparison.creditorTotal],
    ["Trust banking accounts", comparison.bankTotal],
    ["Investment accounts", comparison.investmentAccountTotal],
    ["Difference", comparison.difference],
  ];
  return (
    <div className="space-y-3" data-testid="firm-creditor-comparison">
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
      <p className="text-muted-foreground text-sm">{comparison.trustCashNote}</p>
      {interAccountNote && (
        <p className="text-muted-foreground text-sm" data-testid="firm-creditor-inter-account-note">
          {interAccountNote}
        </p>
      )}
    </div>
  );
}
