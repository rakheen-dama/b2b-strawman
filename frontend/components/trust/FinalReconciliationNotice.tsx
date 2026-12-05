import { Info } from "lucide-react";
import { Alert, AlertDescription } from "@/components/ui/alert";
import { formatLocalDate } from "@/lib/format";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { hasEnded, monthList, monthYear } from "@/lib/trust/final-reconciliation";
import type { TrustAccountOption } from "@/lib/trust/resolve-trust-account";

interface FinalReconciliationNoticeProps {
  /** The closed account in view. */
  account: Pick<TrustAccountOption, "accountName" | "accountNumberLast4">;
  /** Its months still to reconcile (month ends, oldest first; at least one). */
  months: readonly string[];
}

/**
 * RG-a: in place of the read-only notice on a closed account's reconciliation screens while it has
 * a month left to reconcile, up to the month it closed in. Everything else stays read-only.
 */
export function FinalReconciliationNotice({ account, months }: FinalReconciliationNoticeProps) {
  const last = months[months.length - 1];
  return (
    <Alert role="status" data-testid="final-reconciliation-notice">
      <Info aria-hidden="true" />
      <AlertDescription>
        {`${trustAccountLabel(account)} is closed. Its history is read-only, apart from its final reconciliation: ${monthList(months)} ${months.length === 1 ? "is" : "are"} not locked yet.`}
        {last && !hasEnded(last)
          ? ` ${monthYear(last)} can be reconciled from ${formatLocalDate(last)}.`
          : ""}
      </AlertDescription>
    </Alert>
  );
}
