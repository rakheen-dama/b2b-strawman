"use client";

import { useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@b2mash/ui/button";
import { PlaceInvestmentDialog } from "@/components/trust/PlaceInvestmentDialog";
import { InvestmentInterestEntriesDialog } from "@/components/trust/InvestmentInterestEntriesDialog";
import { RecordInvestmentInterestDialog } from "@/components/trust/RecordInvestmentInterestDialog";
import { WithdrawInvestmentDialog } from "@/components/trust/WithdrawInvestmentDialog";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { trustAccountLabel } from "@/lib/trust/account-label";
import type { PostingAccount, TrustAccountOption } from "@/lib/trust/resolve-trust-account";
import type { TrustAccount } from "@/lib/types/trust";

interface InvestmentPageClientProps {
  /**
   * The funding trust banking account; null = the register shows all of them (`place`), or it is
   * closed and nothing is withdrawn to it (`actions`).
   */
  account: PostingAccount | null;
  variant: "place" | "actions";
  /** The firm's investment accounts, for the Place Investment picker (648A). */
  investmentAccounts?: TrustAccount[];
  /** `place` without an `account`: the open banking accounts to choose one from first. */
  fundingAccounts?: TrustAccountOption[];
  investmentId?: string;
  /** What a withdrawal would return now (648A). */
  investmentBalance?: number;
  /** The investment's deposit date: a withdrawal cannot be dated earlier. */
  investmentDepositDate?: string;
  /** The investment account that holds it (its statement lines can carry the interest, 648B). */
  investmentAccountId?: string;
  /**
   * Interest is recorded on an ACTIVE section 86(4) investment only (648B: a section 86(3)
   * investment's interest is the Fund's; a MATURED one can still be withdrawn).
   */
  canRecordInterest?: boolean;
  /**
   * The investment is a held (ACTIVE or MATURED) section 86(4) investment: its interest entries
   * can be listed and a bank-advice entry reversed (648B F-1). The server refuses once withdrawn.
   */
  showInterestEntries?: boolean;
  currency?: string;
}

export function InvestmentPageClient({
  account,
  variant,
  investmentAccounts,
  fundingAccounts,
  investmentId,
  investmentBalance,
  investmentDepositDate,
  investmentAccountId,
  canRecordInterest = false,
  showInterestEntries = false,
  currency,
}: InvestmentPageClientProps) {
  const router = useRouter();
  // The account the Place dialog was opened on: it stays bound to it whatever the URL does next
  const [place, setPlace] = useState<{ account: PostingAccount; open: boolean } | null>(null);
  const [interestOpen, setInterestOpen] = useState(false);
  const [entriesOpen, setEntriesOpen] = useState(false);
  const [withdrawOpen, setWithdrawOpen] = useState(false);

  function handleSuccess() {
    router.refresh();
  }

  function openPlace(fundingAccount: PostingAccount) {
    setPlace({ account: fundingAccount, open: true });
  }

  /** Only the dialog that asks: a late answer for one account never closes another's dialog. */
  function setPlaceOpen(fundingAccountId: string, open: boolean) {
    setPlace((current) =>
      current?.account.id === fundingAccountId ? { ...current, open } : current
    );
  }

  if (variant === "place") {
    return (
      <>
        {account ? (
          <Button onClick={() => openPlace(account)}>Place Investment</Button>
        ) : (
          <DropdownMenu>
            <DropdownMenuTrigger asChild>
              <Button data-testid="place-investment-menu">Place Investment</Button>
            </DropdownMenuTrigger>
            <DropdownMenuContent
              align="end"
              className="max-w-(--radix-dropdown-menu-content-available-width)"
            >
              <DropdownMenuLabel>Trust account</DropdownMenuLabel>
              {(fundingAccounts ?? []).map((a) => (
                <DropdownMenuItem key={a.id} className="wrap-anywhere" onClick={() => openPlace(a)}>
                  {trustAccountLabel(a)}
                </DropdownMenuItem>
              ))}
            </DropdownMenuContent>
          </DropdownMenu>
        )}
        {place && (
          <PlaceInvestmentDialog
            key={place.account.id}
            account={place.account}
            investmentAccounts={investmentAccounts ?? []}
            open={place.open}
            onOpenChange={(open) => setPlaceOpen(place.account.id, open)}
            onSuccess={handleSuccess}
          />
        )}
      </>
    );
  }

  const showInterest = canRecordInterest && investmentAccountId !== undefined;

  return (
    <div className="flex flex-wrap gap-2">
      {showInterest && (
        <Button variant="outline" size="sm" onClick={() => setInterestOpen(true)}>
          Record interest
        </Button>
      )}
      {showInterestEntries && (
        <Button variant="outline" size="sm" onClick={() => setEntriesOpen(true)}>
          Interest entries
        </Button>
      )}
      {account && (
        <Button variant="outline" size="sm" onClick={() => setWithdrawOpen(true)}>
          Withdraw
        </Button>
      )}
      {investmentId && (
        <>
          {showInterest && (
            <RecordInvestmentInterestDialog
              investmentId={investmentId}
              investmentAccountId={investmentAccountId!}
              depositDate={investmentDepositDate ?? ""}
              currency={currency ?? "ZAR"}
              open={interestOpen}
              onOpenChange={setInterestOpen}
              onSuccess={handleSuccess}
            />
          )}
          {showInterestEntries && (
            <InvestmentInterestEntriesDialog
              investmentId={investmentId}
              currency={currency ?? "ZAR"}
              open={entriesOpen}
              onOpenChange={setEntriesOpen}
              onReversed={handleSuccess}
            />
          )}
          {account && (
            <WithdrawInvestmentDialog
              account={account}
              investmentId={investmentId}
              balance={investmentBalance ?? 0}
              depositDate={investmentDepositDate ?? ""}
              currency={currency ?? "ZAR"}
              open={withdrawOpen}
              onOpenChange={setWithdrawOpen}
              onSuccess={handleSuccess}
            />
          )}
        </>
      )}
    </div>
  );
}
