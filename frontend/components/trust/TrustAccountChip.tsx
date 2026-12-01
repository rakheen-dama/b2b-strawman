import { Badge } from "@b2mash/ui/badge";
import { ALL_BANKING_ACCOUNTS, trustAccountLabel } from "@/lib/trust/account-label";
import type { TrustAccountOption } from "@/lib/trust/resolve-trust-account";

interface TrustAccountChipProps {
  /** null = "All banking accounts" (Investments). */
  account: Pick<TrustAccountOption, "accountName" | "accountNumberLast4"> | null;
  /** The account is closed. */
  readOnly?: boolean;
}

/** Names the trust account a screen is about, whether or not a switcher shows (679A). */
export function TrustAccountChip({ account, readOnly = false }: TrustAccountChipProps) {
  return (
    <span
      className="inline-flex min-w-0 flex-wrap items-center gap-1.5"
      data-testid="trust-account-chip"
    >
      <Badge variant="outline" className="min-w-0 shrink wrap-anywhere whitespace-normal">
        {account ? trustAccountLabel(account) : ALL_BANKING_ACCOUNTS}
      </Badge>
      {readOnly && <Badge variant="neutral">Closed</Badge>}
    </span>
  );
}
