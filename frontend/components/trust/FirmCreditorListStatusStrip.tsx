import Link from "next/link";
import { Lock } from "lucide-react";
import { Badge } from "@b2mash/ui/badge";
import { formatLocalDate } from "@/lib/format";
import { trustAccountLabel, trustAccountTypeLabel } from "@/lib/trust/account-label";
import { trustHref } from "@/lib/trust/trust-href";
import type { FirmCreditorAccount, FirmMonthlyListAccount } from "@/lib/types";

/** One strip item: the account's label and type, and what it says about the account's list. */
interface StripItem {
  trustAccountId: string;
  label: string;
  typeLabel: string;
  closed: boolean;
  /** ISO date: "Reconciled and locked {date}"; null: `note` as sent. */
  lockedOn: string | null;
  note: string | null;
}

const LINK_CLASS =
  "text-foreground focus-visible:ring-ring rounded-sm font-medium underline-offset-2 outline-none hover:underline focus-visible:ring-2";

/**
 * "Trust creditors, all accounts" (683A, ADR-408): one item per in-scope account, in the order the
 * API sends (the product account order) — its label, whether its list for the month end is locked
 * ("Reconciled and locked {date}") or not (the API's sentence, as sent), and a link to the account's
 * reconciliation history; with no account in scope for the month, a sentence saying so.
 *
 * 683B (§20.3.9.3): with the month's stored firm-wide list (`frozen`), the frozen accounts as
 * frozen — each locked on its frozen date — then every account in the month now but not in the
 * frozen set, noted "Not in the locked list". Server component; plain data only.
 */
export function FirmCreditorListStatusStrip({
  slug,
  accounts,
  frozen = null,
}: {
  slug: string;
  accounts: FirmCreditorAccount[];
  frozen?: FirmMonthlyListAccount[] | null;
}) {
  const live = new Map(accounts.map((a) => [a.trustAccountId, a]));
  const items: StripItem[] = frozen
    ? [
        ...frozen.map((a) => ({
          trustAccountId: a.trustAccountId,
          label: trustAccountLabel(a),
          typeLabel: trustAccountTypeLabel(a),
          closed: live.get(a.trustAccountId)?.status === "CLOSED",
          lockedOn: a.lockedOn,
          note: null,
        })),
        ...accounts
          .filter((a) => !frozen.some((f) => f.trustAccountId === a.trustAccountId))
          .map((a) => ({
            trustAccountId: a.trustAccountId,
            label: trustAccountLabel(a),
            typeLabel: trustAccountTypeLabel(a),
            closed: a.status === "CLOSED",
            lockedOn: null,
            note: "Not in the locked list",
          })),
      ]
    : accounts.map((a) => ({
        trustAccountId: a.trustAccountId,
        label: trustAccountLabel(a),
        typeLabel: trustAccountTypeLabel(a),
        closed: a.status === "CLOSED",
        lockedOn: a.source === "LOCKED" ? a.lockedOn : null,
        note: a.note,
      }));

  if (items.length === 0) {
    return (
      <p className="text-muted-foreground text-sm" data-testid="firm-creditor-status-strip-empty">
        No trust account was open in this month.
      </p>
    );
  }
  return (
    <ul className="divide-border divide-y" data-testid="firm-creditor-status-strip">
      {items.map((item) => (
        <li
          key={item.trustAccountId}
          className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1 py-3"
          data-testid={`firm-creditor-account-${item.trustAccountId}`}
        >
          <span className="inline-flex flex-wrap items-center gap-2">
            <Link
              href={trustHref(slug, "reconciliation", item.trustAccountId)}
              className={LINK_CLASS}
            >
              {item.label}
            </Link>
            <Badge variant="neutral">{item.typeLabel}</Badge>
            {item.closed && <Badge variant="neutral">Closed</Badge>}
          </span>
          {item.lockedOn ? (
            <span
              className="inline-flex items-center gap-1.5 text-sm text-teal-700 dark:text-teal-300"
              title={item.note ?? undefined}
            >
              <Lock className="size-3.5" aria-hidden="true" />
              Reconciled and locked {formatLocalDate(item.lockedOn)}
            </span>
          ) : (
            <span className="text-muted-foreground text-sm">{item.note}</span>
          )}
        </li>
      ))}
    </ul>
  );
}
