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
 *
 * RG-d (founder 2026-12-05, #1948): a charge refund or a payment to the Fund that lands after the
 * last month is locked cannot be recorded, so the notice says to record them before that lock.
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
        {last
          ? ` Record the refund of any bank charge, and any payment to the Fund, before you lock ${monthYear(last)}. Once it is locked they cannot be recorded on this account; explain any balance left on it to your auditor.`
          : ""}
      </AlertDescription>
    </Alert>
  );
}
