import Link from "next/link";
import { AlertTriangle, CheckCircle2 } from "lucide-react";
import { formatCurrency, formatLocalDate } from "@/lib/format";
import { draftReconciliationText } from "@/lib/trust-reconciliation-copy";
import { isBankingAccount } from "@/lib/trust/resolve-trust-account";
import { trustHref } from "@/lib/trust/trust-href";
import { TrustAccountChip } from "@/components/trust/TrustAccountChip";
import type { TrustPositionResponse } from "@/lib/dashboard-types";
import {
  StatusBadge,
  WIDGET_LINK_CLASS,
  WidgetCard,
  WidgetErrorLine,
  WidgetHeadline,
} from "@/components/dashboard/widget-parts";

interface TrustPositionWidgetProps {
  slug: string;
  /** `null` = the read failed. (No account / module off / no VIEW_TRUST = widget absent.) */
  data: TrustPositionResponse | null;
  /** What awaits approval on every trust account (680A); `null` = not read. */
  approvals: number | null;
}

/** Half a cent either way is a rounding artefact, not a difference. */
function isBalanced(difference: number): boolean {
  return Math.abs(difference) < 0.005;
}

function lastReconciliationText(data: TrustPositionResponse): string {
  if (!data.lastReconciliationPeriodEnd) return "Never reconciled";
  if (data.lastReconciliationStatus === "DRAFT") {
    return draftReconciliationText(data.lastReconciliationPeriodEnd);
  }
  const period = `Period to ${formatLocalDate(data.lastReconciliationPeriodEnd)}`;
  return data.lastReconciliationBalanced === false ? `${period}, not balanced` : period;
}

/**
 * Trust position (614B, arch §12.3.3): the headline is the difference between the bank cashbook
 * and every trust creditor (client ledgers, investment creditors, Fund interest and charges,
 * unidentified deposits) — EQ-2, §16.3.2 (646D). The firm's default account, named, with no switcher
 * (679A, FD-8): with more than one open banking account it links to the trust dashboard's. What
 * awaits approval is every account's (680A).
 */
export function TrustPositionWidget({ slug, data, approvals }: TrustPositionWidgetProps) {
  const balanced = data ? isBalanced(data.difference) : false;
  // The default account is always open, so its ref (name and last four) is in the list
  const accountRef = data?.accounts.find((a) => a.id === data.trustAccountId);
  // What the trust dashboard can switch between: the open banking accounts
  const bankingCount = data?.accounts.filter(isBankingAccount).length ?? 0;
  return (
    <WidgetCard
      data-testid="trust-position-widget"
      title="Trust position"
      action={
        <Link
          href={trustHref(slug, "reconciliation", data?.trustAccountId ?? null)}
          className={WIDGET_LINK_CLASS}
        >
          Open reconciliation
        </Link>
      }
      contentProps={{ className: "space-y-3" }}
    >
      {data === null ? (
        <WidgetErrorLine subject="The trust position" />
      ) : (
        <>
          <div className="flex flex-wrap items-center gap-2">
            <WidgetHeadline testId="trust-position-headline">
              {formatCurrency(balanced ? 0 : data.difference)}
            </WidgetHeadline>
            {balanced ? (
              <StatusBadge tone="success" icon={<CheckCircle2 />}>
                Balanced
              </StatusBadge>
            ) : (
              <StatusBadge tone="warning" icon={<AlertTriangle />}>
                Difference {formatCurrency(data.difference)}
              </StatusBadge>
            )}
          </div>
          <div className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1">
            <TrustAccountChip
              account={accountRef ?? { accountName: data.accountName, accountNumberLast4: null }}
            />
            {data.bankName && (
              <span className="text-muted-foreground min-w-0 truncate text-xs">
                {data.bankName}
              </span>
            )}
          </div>
          <dl className="grid grid-cols-[1fr_auto] gap-x-4 gap-y-1.5 text-xs">
            <dt className="text-muted-foreground">Bank cashbook</dt>
            <dd className="text-foreground text-right font-mono text-sm font-medium tabular-nums">
              {formatCurrency(data.cashbookBalance)}
            </dd>
            <dt className="text-muted-foreground">Trust creditors</dt>
            <dd
              className="text-foreground text-right font-mono text-sm font-medium tabular-nums"
              data-testid="trust-position-creditors"
            >
              {formatCurrency(data.creditorBreakdown.total)}
            </dd>
            <dt className="text-muted-foreground">Last reconciliation</dt>
            <dd className="text-foreground text-right">{lastReconciliationText(data)}</dd>
            <dt className="min-w-0">
              <Link href={trustHref(slug, "approvals", null)} className={WIDGET_LINK_CLASS}>
                Awaiting approval (all accounts)
              </Link>
            </dt>
            <dd className="text-foreground text-right font-mono tabular-nums">
              {approvals ?? "—"}
            </dd>
          </dl>
          {bankingCount > 1 && (
            <p className="text-muted-foreground text-xs">
              1 of {bankingCount} trust accounts ·{" "}
              <Link href={trustHref(slug, "", data.trustAccountId)} className={WIDGET_LINK_CLASS}>
                Open the trust dashboard to switch
              </Link>
            </p>
          )}
        </>
      )}
    </WidgetCard>
  );
}
