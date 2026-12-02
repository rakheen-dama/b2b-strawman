import Link from "next/link";
import { Lock } from "lucide-react";
import { Badge } from "@b2mash/ui/badge";
import { formatLocalDate } from "@/lib/format";
import { trustAccountLabel, trustAccountTypeLabel } from "@/lib/trust/account-label";
import { trustHref } from "@/lib/trust/trust-href";
import type { FirmCreditorAccount } from "@/lib/types";

/**
 * "Trust creditors, all accounts" (683A, ADR-408): one item per in-scope account, in the order the
 * API sends (the product account order) — its label, whether its list for the month end is locked
 * ("Reconciled and locked {date}") or not (the API's sentence, as sent), and a link to the account's
 * reconciliation history; with no account in scope for the month, a sentence saying so. Server
 * component; plain data only.
 */
export function FirmCreditorListStatusStrip({
  slug,
  accounts,
}: {
  slug: string;
  accounts: FirmCreditorAccount[];
}) {
  if (accounts.length === 0) {
    return (
      <p className="text-muted-foreground text-sm" data-testid="firm-creditor-status-strip-empty">
        No trust account was open in this month.
      </p>
    );
  }
  return (
    <ul className="divide-border divide-y" data-testid="firm-creditor-status-strip">
      {accounts.map((account) => (
        <li
          key={account.trustAccountId}
          className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 py-3"
          data-testid={`firm-creditor-account-${account.trustAccountId}`}
        >
          <span className="inline-flex flex-wrap items-center gap-2">
            <Link
              href={trustHref(slug, "reconciliation", account.trustAccountId)}
              className="text-foreground focus-visible:ring-ring rounded-sm font-medium underline-offset-2 outline-none hover:underline focus-visible:ring-2"
            >
              {trustAccountLabel(account)}
            </Link>
            <Badge variant="neutral">{trustAccountTypeLabel(account)}</Badge>
            {account.status === "CLOSED" && <Badge variant="neutral">Closed</Badge>}
          </span>
          {account.source === "LOCKED" && account.lockedOn ? (
            <span
              className="inline-flex items-center gap-1.5 text-sm text-teal-700 dark:text-teal-300"
              title={account.note}
            >
              <Lock className="size-3.5" aria-hidden="true" />
              Reconciled and locked {formatLocalDate(account.lockedOn)}
            </span>
          ) : (
            <span className="text-muted-foreground text-sm">{account.note}</span>
          )}
        </li>
      ))}
    </ul>
  );
}
