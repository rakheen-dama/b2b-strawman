"use client";

import { useState } from "react";
import { Badge } from "@b2mash/ui/badge";
import { formatDate } from "@b2mash/shared/format";
import { Label } from "@b2mash/ui/label";
import { Switch } from "@/components/ui/switch";
import { trustAccountLabel } from "@/lib/trust/account-label";
import {
  INVESTMENT_BASIS_ACCOUNT_LABELS,
  TRUST_ACCOUNT_SECTION_LABELS,
  type TrustAccount,
} from "@/lib/types/trust";
import { CloseTrustAccountDialog } from "./CloseTrustAccountDialog";
import { EditTrustAccountDialog } from "./EditTrustAccountDialog";
import { MakePrimaryDialog } from "./MakePrimaryDialog";

// The destructive ghost button needs the dark-variant overrides too: the kit ghost's dark text and
// hover classes would otherwise win (as in tax-rate-table).
const DESTRUCTIVE_GHOST =
  "text-destructive hover:bg-destructive/10 hover:text-destructive dark:text-destructive dark:hover:bg-destructive/10 dark:hover:text-destructive";

interface TrustAccountsListProps {
  /** Every account of the firm, closed ones included, in the server's order. */
  accounts: TrustAccount[];
  /** MANAGE_TRUST: edit, make primary and close. */
  canManage: boolean;
}

/**
 * Settings › Fees & Trust › Trust accounting: the firm's accounts (678A). Closed accounts are hidden
 * until "Show closed accounts"; they carry the date they closed and no actions.
 */
export function TrustAccountsList({ accounts, canManage }: TrustAccountsListProps) {
  const [showClosed, setShowClosed] = useState(false);
  const active = accounts.filter((a) => a.status === "ACTIVE");
  const hasClosed = active.length < accounts.length;
  const shown = showClosed ? accounts : active;
  const currentPrimary = accounts.find((a) => a.isPrimary) ?? null;

  return (
    <div className="space-y-4">
      {active.length === 0 && (
        <p className="text-muted-foreground text-sm">
          No trust accounts configured. Add a trust account to start tracking client funds.
        </p>
      )}

      {hasClosed && (
        <div className="flex items-center gap-3">
          <Switch
            id="show-closed-trust-accounts"
            checked={showClosed}
            onCheckedChange={setShowClosed}
            data-testid="show-closed-accounts"
          />
          <Label htmlFor="show-closed-trust-accounts">Show closed accounts</Label>
        </div>
      )}

      {shown.length > 0 && (
        <ul className="divide-border divide-y" data-testid="trust-accounts-list">
          {shown.map((account) => (
            <li
              key={account.id}
              className="flex flex-wrap items-start justify-between gap-4 py-3 first:pt-0 last:pb-0"
              data-testid={`trust-account-row-${account.id}`}
            >
              <div className="min-w-0">
                <div className="flex flex-wrap items-center gap-2">
                  <p className="text-foreground font-medium">{trustAccountLabel(account)}</p>
                  {account.isPrimary && <Badge variant="success">Primary</Badge>}
                  {/* K-124 (founder-approved copy): the account status in words */}
                  <Badge variant={account.status === "ACTIVE" ? "success" : "neutral"}>
                    {account.status === "ACTIVE" ? "Active" : "Closed"}
                  </Badge>
                </div>
                {/* FU-95-7 (D-43): the label above carries the last four; never the full number */}
                <p className="text-muted-foreground text-sm">
                  {account.bankName} &middot; {account.branchCode}
                </p>
                {account.status === "CLOSED" && account.closedDate && (
                  <p className="text-muted-foreground text-sm">
                    Closed on {formatDate(account.closedDate)}
                  </p>
                )}
              </div>
              <div className="ml-auto text-right">
                {/* ADR-379: the section in the Act's words, and an investment account's basis */}
                <div data-testid="trust-account-section">
                  <p className="text-muted-foreground text-sm">
                    {TRUST_ACCOUNT_SECTION_LABELS[account.section]}
                  </p>
                  {account.investmentBasis && (
                    <p className="text-muted-foreground text-xs" data-testid="trust-account-basis">
                      {INVESTMENT_BASIS_ACCOUNT_LABELS[account.investmentBasis]}
                    </p>
                  )}
                </div>
                {canManage && account.status === "ACTIVE" && (
                  <div className="mt-1 flex flex-wrap justify-end gap-1">
                    <EditTrustAccountDialog account={account} accounts={accounts} />
                    {account.accountType !== "INVESTMENT" && !account.isPrimary && (
                      <MakePrimaryDialog account={account} currentPrimary={currentPrimary} />
                    )}
                    <CloseTrustAccountDialog
                      account={account}
                      triggerClassName={DESTRUCTIVE_GHOST}
                    />
                  </div>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
