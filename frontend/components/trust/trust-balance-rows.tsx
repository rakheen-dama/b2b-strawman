import Link from "next/link";
import { Badge } from "@b2mash/ui/badge";
import { formatCurrency } from "@/lib/format";
import { trustAccountLabel } from "@/lib/trust/account-label";
import { trustHref } from "@/lib/trust/trust-href";

export interface TrustBalanceRow {
  trustAccountId: string;
  accountName: string;
  accountNumberLast4: string | null;
  clientId: string;
  generalBalance: number;
  investedBalance: number;
  totalHeld: number;
  /** Shown when the rows are of more than one client. */
  clientName?: string;
  closed?: boolean;
  /** An investment account has no client ledger page. */
  hasLedger?: boolean;
}

interface TrustBalanceRowsProps {
  rows: TrustBalanceRow[];
  slug: string;
  currency: string;
  /** One row per account and client (a matter), not per account (a client). */
  perClient?: boolean;
}

/** The trust accounts a balance is held on (Phase 95 681A, §20.5.2). */
export function TrustBalanceRows({ rows, slug, currency, perClient }: TrustBalanceRowsProps) {
  return (
    <ul
      className="divide-y divide-slate-200 rounded-lg border border-slate-200 dark:divide-slate-800 dark:border-slate-800"
      data-testid="trust-account-rows"
    >
      {rows.map((row) => {
        const id = perClient ? `${row.trustAccountId}-${row.clientId}` : row.trustAccountId;
        const label = trustAccountLabel(row);
        const lines = [
          { term: "General balance", amount: row.generalBalance },
          ...(row.investedBalance !== 0
            ? [{ term: "Invested (section 86(4))", amount: row.investedBalance }]
            : []),
          { term: "Total held in trust", amount: row.totalHeld },
        ];
        return (
          <li key={id} className="space-y-2 p-3 text-sm" data-testid={`trust-account-row-${id}`}>
            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
              <span className="text-foreground min-w-0 font-medium wrap-anywhere">{label}</span>
              {row.closed && <Badge variant="neutral">Closed</Badge>}
              {row.hasLedger && (
                <Link
                  href={trustHref(
                    slug,
                    `client-ledgers/${encodeURIComponent(row.clientId)}`,
                    row.trustAccountId
                  )}
                  aria-label={["View ledger", row.clientName, label].filter(Boolean).join(", ")}
                  className="ml-auto text-teal-700 underline-offset-2 hover:underline dark:text-teal-300"
                >
                  View ledger
                </Link>
              )}
            </div>
            {row.clientName && (
              <p className="text-muted-foreground wrap-anywhere">{row.clientName}</p>
            )}
            <dl className="space-y-1">
              {lines.map(({ term, amount }) => (
                <div key={term} className="flex items-baseline justify-between gap-4">
                  <dt className="text-muted-foreground">{term}</dt>
                  <dd className="text-foreground font-mono tabular-nums">
                    {formatCurrency(amount, currency)}
                  </dd>
                </div>
              ))}
            </dl>
          </li>
        );
      })}
    </ul>
  );
}
